package my.aksara.nativeapp.feature.chat

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import my.aksara.nativeapp.core.design.*

/** What a player reports about itself through its media session. */
internal data class IslandMedia(val title:String,val artist:String="",val playing:Boolean=true,val durationMs:Long=0,
    private val positionMs:Long=0,private val updatedAtMs:Long=0,private val speed:Float=1f,
    val canPrevious:Boolean=false,val canNext:Boolean=false,val lyrics:List<LyricLine> = emptyList(),
    /** Reading aloud can also be ended from here; a player of its own app is only paused. */
    val canStop:Boolean=false,val canSeek:Boolean=false) {
    /** The same song, gone to [target]: shown at once, before the player has said so itself. */
    fun movedTo(target:Long,now:Long)=copy(positionMs=target,updatedAtMs=now)
    val moves:Boolean get()=playing&&updatedAtMs>0
    /** Real time until the song reaches [target], or null when it does not get there by itself. */
    fun millisUntil(target:Long,now:Long):Long? = if(moves&&speed>0f)((target-position(now))/speed).toLong().coerceAtLeast(0L) else null
    /** A session reports its position when it changes; in between it moves at the reported speed. */
    fun position(now:Long):Long {
        val moved=if(playing&&updatedAtMs>0)((now-updatedAtMs).coerceAtLeast(0L)*speed).toLong() else 0L
        return (positionMs+moved).coerceIn(0L,if(durationMs>0)durationMs else Long.MAX_VALUE)
    }
}
/** One line of a song and when it is sung. A line without words is a pause in the singing. */
internal data class LyricLine(val atMs:Long,val text:String)
private val lyricLine=Regex("""\[(\d{1,3}):(\d{2})[.:](\d{2})](.*)""")
internal fun parseLyricLines(lrc:String):List<LyricLine> = lrc.lineSequence().mapNotNull{lyricLine.matchEntire(it.trim())?.destructured?.let{(minutes,seconds,hundredths,text)->
    LyricLine(minutes.toLong()*60_000+seconds.toLong()*1_000+hundredths.toLong()*10,text.trim())}}.sortedBy{it.atMs}.toList()
/** The line being sung, or -1 before the first one. */
internal fun List<LyricLine>.lineAt(position:Long):Int = indexOfLast{it.atMs<=position}

/** Follows the song and wakes only when the line changes. */
@Composable internal fun rememberLyricLine(media:IslandMedia?):Int {
    var line by remember(media?.lyrics){mutableIntStateOf(media?.lyrics?.lineAt(media.position(AksaraMonotonicClock.nowMillis()))?:-1)}
    LaunchedEffect(media){
        val lyrics=media?.lyrics?.takeIf{it.isNotEmpty()}?:return@LaunchedEffect
        while(true){
            val now=AksaraMonotonicClock.nowMillis()
            line=lyrics.lineAt(media.position(now))
            val next=lyrics.getOrNull(line+1)?:break
            delay((media.millisUntil(next.atMs,now)?:break).coerceAtLeast(16L))
        }
    }
    return line
}

/** The line before, the line being sung and the next one. The block keeps its height, so the controls below stay still. */
@Composable private fun IslandLyrics(lyrics:List<LyricLine>,line:Int){
    Column(Modifier.fillMaxWidth().semantics{testTag="island-lyrics"},verticalArrangement=Arrangement.spacedBy(3.dp)){
        for(offset in -1..1){
            val sung=offset==0
            val text=lyrics.getOrNull(line+offset)?.text.orEmpty().ifEmpty{if(sung)"♪" else ""}
            AksaraText(text,Modifier.fillMaxWidth().heightIn(min=if(sung)24.dp else 19.dp).aksaraMotionChange(line),size=if(sung)15.5f else 12f,line=if(sung)22f else 18f,weight=if(sung)650 else 500,
                maxLines=if(sung)2 else 1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color=uiExternalStatusTextColor(if(sung)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary))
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

/** Previous, play or pause, and next act on the player that is already running; nothing is played from here. */
@Composable internal fun IslandMediaPanel(activity:WorkspaceActivity,media:IslandMedia,onOpen:()->Unit){
    val controls=NativeRuntimeBus.media[activity.label]
    var now by remember{mutableLongStateOf(AksaraMonotonicClock.nowMillis())}
    LaunchedEffect(media){while(true){now=AksaraMonotonicClock.nowMillis();if(!media.playing)break;delay(500L)}}
    Column(Modifier.fillMaxWidth().semantics{testTag="island-media"},verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onOpen),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            IslandArtwork(activity,52.dp,12.dp)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                AksaraText(media.title.ifBlank{activity.label},size=14.5f,weight=600,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
                AksaraText(media.artist.ifBlank{activity.label},size=12f,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
            }
        }
        if(media.lyrics.isNotEmpty())IslandLyrics(media.lyrics,rememberLyricLine(media))
        if(media.durationMs>0){
            val position=media.position(now)
            IslandProgressBar(position.toFloat()/media.durationMs,null)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                for(value in listOf(position,media.durationMs))AksaraText(workspaceElapsedText(1L,value+1L).orEmpty(),size=11f,maxLines=1,tabularNums=true,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
            }
        }
        if(controls!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(20.dp,Alignment.CenterHorizontally)){
            if(media.canPrevious)WorkspaceHeaderIcon("media-previous",uiLabel("Previous","Sebelumnya"),controls.previous)
            WorkspaceHeaderIcon(if(media.playing)"pause" else "play",if(media.playing)uiLabel("Pause","Jeda") else uiLabel("Play","Main"),controls.playPause)
            if(media.canNext)WorkspaceHeaderIcon("media-next",uiLabel("Next","Seterusnya"),controls.next)
            val cancellations=LocalWorkspaceCancellation.current?:NativeRuntimeBus.cancellations
            if(media.canStop&&cancellations.available(activity.label))WorkspaceStopControl{cancellations.stop(activity.label)}
        }
    }
}

@Composable internal fun IslandProgressBar(fraction:Float,description:String?,modifier:Modifier=Modifier,height:Dp=4.dp){
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(if(AksaraThemeState.isDefault)androidx.compose.ui.graphics.Color.Black.copy(alpha=.20f) else AksaraUnifiedGlass.secondary.copy(alpha=.22f))
        .then(if(description!=null)Modifier.semantics{contentDescription=description} else Modifier)){
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f,1f)).fillMaxHeight().clip(CircleShape).background(AksaraUnifiedGlass.primary))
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
