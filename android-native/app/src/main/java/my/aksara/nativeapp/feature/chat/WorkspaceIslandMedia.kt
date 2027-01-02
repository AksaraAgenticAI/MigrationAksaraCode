package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.sara.SongBeat

/** What a player reports about itself through its media session. */
internal data class IslandMedia(val title:String,val artist:String="",val playing:Boolean=true,val durationMs:Long=0,
    private val positionMs:Long=0,private val updatedAtMs:Long=0,private val speed:Float=1f,
    val canPrevious:Boolean=false,val canNext:Boolean=false,val lyrics:List<LyricLine> = emptyList(),
    /** Reading aloud can also be ended from here; a player of its own app is only paused. */
    val canStop:Boolean=false,val canSeek:Boolean=false,
    /** Asked to play and still loading: nothing is heard yet and its time stands still. */
    val loading:Boolean=false,
    /** Its beat and feeling, once Mochy has read them. */
    val beat:SongBeat?=null) {
    /** Whether [other], read later, says nothing new: the same song, going on as this already does. */
    fun foretells(other:IslandMedia,now:Long)=moves&&kotlin.math.abs(position(now)-other.position(now))<150L&&copy(positionMs=other.positionMs,updatedAtMs=other.updatedAtMs)==other
    /** The same song, gone to [target]: shown at once, before the player has said so itself. */
    fun movedTo(target:Long,now:Long)=copy(positionMs=target,updatedAtMs=now)
    val moves:Boolean get()=playing&&!loading&&updatedAtMs>0
    /** Real time until the song reaches [target], or null when it does not get there by itself. */
    fun millisUntil(target:Long,now:Long):Long? = if(moves&&speed>0f)((target-position(now))/speed).toLong().coerceAtLeast(0L) else null
    /** A session reports its position when it changes; in between it moves at the reported speed. */
    fun position(now:Long):Long {
        val moved=if(moves)((now-updatedAtMs).coerceAtLeast(0L)*speed).toLong() else 0L
        return (positionMs+moved).coerceIn(0L,if(durationMs>0)durationMs else Long.MAX_VALUE)
    }
}
/** One line of a song and when it is sung. A line without words is a pause in the singing. [marks] are the times inside it, where the source knows them. */
internal data class LyricLine(val atMs:Long,val text:String,val marks:List<LyricMark> = emptyList())
/** The singing has come to [letter] of the line at [atMs]. */
internal data class LyricMark(val letter:Int,val atMs:Long)
/** How early a line lights up, the same as in Mochy's own player: the eye needs a moment before the voice. */
internal const val LYRIC_LEAD_MS=300L
private val lyricMark=Regex("""<(\d{1,3}):(\d{2})\.(\d{2})>""")
private val lyricLine=Regex("""\[(\d{1,3}):(\d{2})[.:](\d{2})](.*)""")
private fun lyricTime(minutes:String,seconds:String,hundredths:String)=minutes.toLong()*60_000+seconds.toLong()*1_000+hundredths.toLong()*10
internal fun parseLyricLines(lrc:String):List<LyricLine> = lrc.lineSequence().mapNotNull{lyricLine.matchEntire(it.trim())?.destructured?.let{(minutes,seconds,hundredths,raw)->
    val marks=ArrayList<LyricMark>();val words=StringBuilder();val sung=raw.trim();var from=0
    for(found in lyricMark.findAll(sung)){
        words.append(sung,from,found.range.first);from=found.range.last+1
        val at=found.destructured.let{(m,s,h)->lyricTime(m,s,h)}
        // Voices that overlap can name a time twice or out of order; the light only goes forward.
        marks+=LyricMark(words.length,maxOf(at,marks.lastOrNull()?.atMs?:0L))
    }
    LyricLine(lyricTime(minutes,seconds,hundredths),words.append(sung,from,sung.length).toString().trimEnd(),marks)}}.sortedBy{it.atMs}.toList()
/** The line being sung, or -1 before the first one. */
internal fun List<LyricLine>.lineAt(position:Long):Int = indexOfLast{it.atMs<=position}

/** Follows the song and wakes only when the line changes. */
@Composable internal fun rememberLyricLine(media:IslandMedia?):Int {
    var line by remember(media?.lyrics){mutableIntStateOf(media?.lyrics?.lineAt(media.position(AksaraMonotonicClock.nowMillis())+LYRIC_LEAD_MS)?:-1)}
    LaunchedEffect(media){
        val lyrics=media?.lyrics?.takeIf{it.isNotEmpty()}?:return@LaunchedEffect
        while(true){
            val now=AksaraMonotonicClock.nowMillis()
            line=lyrics.lineAt(media.position(now)+LYRIC_LEAD_MS)
            val next=lyrics.getOrNull(line+1)?:break
            delay((media.millisUntil(next.atMs-LYRIC_LEAD_MS,now)?:break).coerceAtLeast(16L))
        }
    }
    return line
}

/** The line before, the line being sung and the next one. The block keeps its height, so the controls below stay still. */
@Composable private fun IslandLyrics(media:IslandMedia,line:Int){
    val lyrics=media.lyrics
    Column(Modifier.fillMaxWidth().semantics{testTag="island-lyrics"},verticalArrangement=Arrangement.spacedBy(3.dp)){
        for(offset in -1..1){
            val sung=offset==0
            val text=lyrics.getOrNull(line+offset)?.text.orEmpty().ifEmpty{if(sung)"♪" else ""}
            if(sung)SungLine(media,line,text,aksaraResolvedTextStyle(15.5f,22f,650,uiExternalStatusTextColor(AksaraUnifiedGlass.primary)),2,Modifier.fillMaxWidth().heightIn(min=24.dp).aksaraMotionChange(line))
            else AksaraText(text,Modifier.fillMaxWidth().heightIn(min=19.dp).aksaraMotionChange(line),size=12f,line=18f,weight=500,
                maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
        }
    }
}
internal class IslandMediaControls(val artwork:Bitmap?,val playPause:()->Unit,val previous:()->Unit,val next:()->Unit,val seek:((Long)->Unit)?=null)

@Composable internal fun IslandArtwork(activity:WorkspaceActivity,size:Dp,radius:Dp){
    val artwork=NativeRuntimeBus.media[activity.label]?.artwork
    if(artwork!=null)Image(remember(artwork){artwork.asImageBitmap()},null,Modifier.size(size).clip(RoundedCornerShape(radius)),contentScale=ContentScale.Crop)
    else if(my.aksara.nativeapp.feature.dashboard.dashboardModule(activity.module)?.artwork!=null)WorkspaceModuleLogo(activity.module,size)
    else Box(Modifier.size(size),contentAlignment=Alignment.Center){AksaraIcon(activityIcon(activity.label),Modifier.size(size*.6f),AksaraUnifiedGlass.primary)}
}

/** How far one step moves a video. */
internal const val MEDIA_STEP_MS=10_000L
/** [distance] from where it is now, inside the recording. */
internal fun IslandMedia.stepped(distance:Long,now:Long):Long = (position(now)+distance).coerceIn(0L,if(durationMs>0)durationMs else Long.MAX_VALUE)
/** Swiping the closed island turns to the next or previous song, as a page turns; what has none moves with the finger, ten seconds. */
internal fun swipeMedia(media:IslandMedia,controls:IslandMediaControls,right:Boolean,now:Long){
    when{
        !right&&media.canNext->controls.next()
        right&&media.canPrevious->controls.previous()
        media.canSeek&&!media.canNext&&!media.canPrevious->controls.seek?.invoke(media.stepped(if(right)MEDIA_STEP_MS else -MEDIA_STEP_MS,now))
    }
}
/** Gives a little under the finger and comes back; [onSwipe] is told once, when a long enough swipe ends. */
@Composable internal fun Modifier.islandSwipe(enabled:Boolean,onSwipe:(right:Boolean)->Unit):Modifier {
    if(!enabled)return this
    val latest by rememberUpdatedState(onSwipe)
    val scope=rememberCoroutineScope()
    val shift=remember{Animatable(0f)}
    val motion=aksaraMotionAllowed()
    return graphicsLayer{translationX=shift.value}.pointerInput(motion){
        var travelled=0f
        fun rest(){if(motion)scope.launch{shift.animateTo(0f,spring(dampingRatio=.8f,stiffness=650f))}}
        detectHorizontalDragGestures(onDragStart={travelled=0f},onDragCancel={rest()},
            onDragEnd={rest();if(kotlin.math.abs(travelled)>=40.dp.toPx())latest(travelled>0f)}){change,amount->
            change.consume();travelled+=amount
            val limit=18.dp.toPx()
            if(motion)scope.launch{shift.snapTo((travelled*.3f).coerceIn(-limit,limit))}
        }
    }
}

/** The player's time line: tap or drag to go there. The player moves when the finger lets go; the time shows where it will. */
@Composable private fun IslandTimeline(media:IslandMedia,position:Long,seek:((Long)->Unit)?){
    var dragged by remember{mutableStateOf<Float?>(null)}
    val latestSeek by rememberUpdatedState(seek)
    val length by rememberUpdatedState(media.durationMs)
    val fraction=dragged?:(position.toFloat()/media.durationMs)
    val shown=(fraction*media.durationMs).toLong()
    val label=uiLabel("Position","Kedudukan")
    val move=if(seek==null)Modifier else Modifier
        .semantics{contentDescription=label;testTag="island-timeline"
            progressBarRangeInfo=ProgressBarRangeInfo(fraction.coerceIn(0f,1f),0f..1f)
            setProgress{latestSeek?.invoke((it.coerceIn(0f,1f)*length).toLong());true}}
        .pointerInput(Unit){detectTapGestures{latestSeek?.invoke(((it.x/size.width).coerceIn(0f,1f)*length).toLong())}}
        .pointerInput(Unit){
            detectHorizontalDragGestures(onDragStart={dragged=(it.x/size.width).coerceIn(0f,1f)},onDragCancel={dragged=null},
                onDragEnd={dragged?.let{latestSeek?.invoke((it*length).toLong())};dragged=null}){change,_->
                change.consume();dragged=(change.position.x/size.width).coerceIn(0f,1f)
            }
        }
    Column(Modifier.fillMaxWidth()){
        // The line stays thin; the finger has the room around it.
        Box(Modifier.fillMaxWidth().then(move).height(if(seek!=null)28.dp else 4.dp),contentAlignment=Alignment.Center){
            IslandProgressBar(fraction,null,height=if(dragged!=null)8.dp else 4.dp)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            for(value in listOf(shown,media.durationMs))AksaraText(workspaceElapsedText(1L,value+1L).orEmpty(),size=11f,maxLines=1,tabularNums=true,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
        }
    }
}

@Composable private fun IslandStep(text:String,label:String,onClick:()->Unit){
    Box(Modifier.size(44.dp).aksaraBouncyClick(onClick=onClick).semantics{contentDescription=label},contentAlignment=Alignment.Center){
        AksaraText(text,Modifier.clearAndSetSemantics{},size=14f,weight=600,maxLines=1,tabularNums=true,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
    }
}

/** The controls act on the player that is already running; nothing is played from here. */
@Composable internal fun IslandMediaPanel(activity:WorkspaceActivity,reported:IslandMedia,onOpen:()->Unit){
    val controls=NativeRuntimeBus.media[activity.label]
    // Where it was sent is shown at once; the player's own next report replaces it.
    var media by remember(reported){mutableStateOf(reported)}
    var now by remember{mutableLongStateOf(AksaraMonotonicClock.nowMillis())}
    LaunchedEffect(media){while(true){now=AksaraMonotonicClock.nowMillis();if(!media.playing)break;delay(500L)}}
    val seek:((Long)->Unit)?=controls?.seek?.takeIf{media.canSeek}?.let{go->{target->
        go(target);now=AksaraMonotonicClock.nowMillis();media=media.movedTo(target,now)}}
    Column(Modifier.fillMaxWidth().semantics{testTag="island-media"},verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onOpen),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            IslandArtwork(activity,52.dp,12.dp)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                val marquee=aksaraMotionAllowed() && media.playing
                AksaraText(media.title.ifBlank{activity.label},
                    if(marquee) Modifier.basicMarquee(iterations=2,initialDelayMillis=1200) else Modifier,
                    size=14.5f,weight=600,maxLines=if(marquee)1 else 2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
                AksaraText(media.artist.ifBlank{activity.label},size=12f,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
            }
        }
        if(media.lyrics.isNotEmpty())IslandLyrics(media,rememberLyricLine(media))
        if(media.durationMs>0)IslandTimeline(media,media.position(now),seek)
        if(controls!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(if(seek!=null&&activity.module=="streaming")10.dp else 20.dp,Alignment.CenterHorizontally)){
            // A song is turned over; a video is also gone through.
            val steps=seek?.takeIf{activity.module=="streaming"}
            if(media.canPrevious)WorkspaceHeaderIcon("media-previous",uiLabel("Previous","Sebelumnya"),controls.previous)
            if(steps!=null)IslandStep("−10",uiLabel("Back 10 seconds","Undur 10 saat")){steps(media.stepped(-MEDIA_STEP_MS,AksaraMonotonicClock.nowMillis()))}
            WorkspaceHeaderIcon(if(media.playing)"pause" else "play",if(media.playing)uiLabel("Pause","Jeda") else uiLabel("Play","Main"),controls.playPause)
            if(steps!=null)IslandStep("+10",uiLabel("Forward 10 seconds","Maju 10 saat")){steps(media.stepped(MEDIA_STEP_MS,AksaraMonotonicClock.nowMillis()))}
            if(media.canNext)WorkspaceHeaderIcon("media-next",uiLabel("Next","Seterusnya"),controls.next)
            val cancellations=LocalWorkspaceCancellation.current?:NativeRuntimeBus.cancellations
            if(media.canStop&&cancellations.available(activity.label))WorkspaceStopControl{cancellations.stop(activity.label)}
        }
    }
}

@Composable internal fun IslandProgressBar(fraction:Float,description:String?,modifier:Modifier=Modifier,height:Dp=4.dp,
    ink:androidx.compose.ui.graphics.Color=AksaraUnifiedGlass.primary){
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(AksaraUnifiedGlass.primary.copy(alpha=.24f))
        .then(if(description!=null)Modifier.semantics{contentDescription=description} else Modifier)){
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f,1f)).fillMaxHeight().clip(CircleShape).background(ink))
    }
}

/** The second job, beside the island: its own logo inside a ring of its real progress. */
@Composable internal fun IslandSecondActivity(activity:WorkspaceActivity,onClick:()->Unit){
    val description=workspaceActivityTitle(activity)+", "+uiStatusLabel(workspaceActivityStatus(activity.status))
    val ink=AksaraUnifiedGlass.primary
    val track=AksaraUnifiedGlass.secondary.copy(alpha=.25f)
    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onClick).semantics{contentDescription=description;testTag="dynamic-island-second"}){
        AksaraGlassSurface(Modifier.fillMaxSize(),radius=999.dp,shape=CircleShape,role=LiquidGlassRole.Floating,border=androidx.compose.ui.graphics.Color.Transparent,physics=false){
            activity.progress?.let{progress->
                Canvas(Modifier.fillMaxSize().padding(3.dp)){
                    val stroke=Stroke(2.dp.toPx(),cap=StrokeCap.Round)
                    val inset=stroke.width/2f;val box=Size(size.width-stroke.width,size.height-stroke.width)
                    drawArc(track,0f,360f,false,Offset(inset,inset),box,style=stroke)
                    drawArc(ink,-90f,3.6f*progress.percent,false,Offset(inset,inset),box,style=stroke)
                }
            }
            Box(Modifier.align(Alignment.Center)){WorkspaceActivityMark(activity,20.dp)}
        }
    }
}
