package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.sara.*

/** The song that Mochy plays, for Main Chat. While its words stand there, the island shows the title instead of them. */
internal object SongOnStage {
    var song by mutableStateOf<IslandMedia?>(null)
    var sung by mutableStateOf(false)
    var controls by mutableStateOf<IslandMediaControls?>(null)
    /** Plays on from [at]; the words follow at once. */
    fun goTo(at:Long,now:Long=AksaraMonotonicClock.nowMillis()){
        val seek=controls?.seek?:return
        song=song?.takeIf{it.canSeek}?.movedTo(at,now)?:return
        seek(at)
    }
}

/** The song she may sing now: hers to turn off, and never while she reads a reply or a keyboard needs the room. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun songOnStage():IslandMedia? =
    if(!SaraCharacter.load(LocalContext.current).choice.sing||ReplyListener.messageId!=null||WindowInsets.isImeVisible)null else SongOnStage.song

/** An empty chat: the words in the left column and Sara below them. The wallpaper keeps the right side, and touches beside the words pass through. */
@Composable internal fun SongOnEmptyChat(modifier:Modifier=Modifier){
    val media=songOnStage()?:return
    BoxWithConstraints(modifier.fillMaxSize()){
        val tall=minOf(336.dp,maxHeight*.56f)
        val wide=minOf(maxWidth*.58f,320.dp)
        val room=maxHeight-tall
        if(media.lyrics.isNotEmpty()&&room>=96.dp)Box(Modifier.width(wide).height(room).softEnds().padding(start=8.dp),contentAlignment=Alignment.CenterStart){SongWords(media,if(room>=230.dp)2 else if(room>=170.dp)1 else 0,23f,Modifier.wrapContentHeight(Alignment.CenterVertically,unbounded=true))}
        if(tall>=120.dp)SaraSings(media,tall,Modifier.align(Alignment.BottomStart))
    }
}

/** A conversation: she stands small under it, beside the line she sings. A song without timed words takes no room here. */
@Composable internal fun SongInChat(){
    val media=songOnStage()?.takeIf{it.lyrics.isNotEmpty()}?:return
    Row(Modifier.fillMaxWidth().height(112.dp),verticalAlignment=Alignment.Bottom){
        SaraSings(media,112.dp,Modifier)
        Box(Modifier.weight(1f).fillMaxHeight().padding(start=6.dp,end=12.dp),contentAlignment=Alignment.CenterStart){SongWords(media,0,16f)}
    }
}

@Composable private fun SaraSings(media:IslandMedia,tall:Dp,modifier:Modifier){
    val context=LocalContext.current
    val character=SaraCharacter.load(context).choice
    val source=remember(character.imported,character.revision){SaraCharacter.source(context,character)}
    val wallpaper=LocalAksaraAppearance.current?.state?.wallpaper?:fallbackWallpaperId
    val flat=aksaraFlatTheme()
    val now by rememberUpdatedState(media)
    val song=remember(media.lyrics){SaraSong(media.lyrics)}
    val words by rememberUpdatedState(song)
    val cover=SongOnStage.controls?.artwork
    val shine by produceState<FloatArray?>(null,cover){value=if(cover==null)null else withContext(Dispatchers.Default){runCatching{
        val small=android.graphics.Bitmap.createScaledBitmap(cover.copy(android.graphics.Bitmap.Config.ARGB_8888,false),24,24,true)
        coverLight(IntArray(24*24).also{small.getPixels(it,0,24,0,0,24,24)})}.getOrNull()}}
    SaraFigure(source,SaraShot.WAIST,.17f,remember(wallpaper,flat){SaraWorld.of(context,wallpaper,flat)},if(character.imported)character.name else "Sara",
        // Her picture is as wide as it is high: a raised or open arm is not cut off. It starts where the chat does, which cuts
        // whatever lies further left, and reaches past the room she takes on the right only.
        modifier.size(tall*.9f,tall).wrapContentSize(Alignment.BottomStart,unbounded=true).size(tall)){her->
        her.cover=shine
        // Beside the words of a conversation she is too small to be shown whole.
        her.room=tall>=220.dp;her.near=!now.moves
        her.follow(now,words)
    }
}

/** She sings and dances to what plays now. A paused song, or one that still loads, lets her come to rest; the next one finds her there. */
internal fun SaraActor.follow(now:IslandMedia,words:SaraSong){
    val at=now.position(AksaraMonotonicClock.nowMillis())
    val sings=now.playing&&!now.loading&&words.sings(at)
    music=now.moves;singing=true
    val feel=now.beat
    dance=feel?.kind(words.mood)?:if(words.mood==Mood.SAD)Dance.SOFT else Dance.GROOVE
    beat=if(now.moves)feel?.at(at)?:Double.NaN else Double.NaN
    strength=feel?.strength(at)?:.7f;part=feel?.lift(at)?:Float.NaN
    speaking=sings;level=if(sings)words.mouth(at,mouth).coerceAtLeast(.3f) else 0f
    if(!sings)mouth.fill(0f)
    mood=if(!now.moves)Mood.CALM else words.mood.takeIf{it!=Mood.CALM}?:if(feel?.sad==true)Mood.SAD else if(dance==Dance.LIVELY)Mood.HAPPY else Mood.CALM
}

/** Long lines that do not fit dissolve above and below instead of being cut. */
private fun Modifier.softEnds()=graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}.drawWithCache{
    val edge=(18.dp.toPx()/size.height).coerceAtMost(.5f)
    val mask=Brush.verticalGradient(0f to Color.Transparent,edge to Color.Black,1f-edge to Color.Black,1f to Color.Transparent)
    onDrawWithContent{drawContent();drawRect(mask,blendMode=BlendMode.DstIn)}
}

/**
 * One line that lights up as it is sung. The light moves over the letters without a new layout or a new composition, and rests
 * once the line is over. With animations removed it goes on word by word.
 */
@Composable internal fun SungLine(media:IslandMedia,line:Int,text:String,style:TextStyle,maxLines:Int,modifier:Modifier=Modifier){
    val song=remember(media.lyrics){SaraSong(media.lyrics)}
    val flows=aksaraMotionAllowed()
    val lit=remember(line,media.lyrics){mutableFloatStateOf(song.sung(line,media.position(AksaraMonotonicClock.nowMillis())))}
    LaunchedEffect(media,line,flows){while(true){
        val at=media.position(AksaraMonotonicClock.nowMillis())
        lit.floatValue=if(flows)song.sung(line,at) else song.letters(line,at).toFloat()
        if(!media.moves||!song.has(line)||lit.floatValue>=text.length)break
        if(flows)withFrameNanos{} else delay(60L)
    }}
    val layout=remember{mutableStateOf<TextLayoutResult?>(null)}
    BasicText(text,modifier.graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}.drawWithContent{
        drawContent()
        val rows=layout.value
        if(rows!=null&&song.has(line))for(row in 0 until rows.lineCount)dimUnsung(rows,row,lit.floatValue,10.dp.toPx())
    },style=style,maxLines=maxLines,overflow=TextOverflow.Ellipsis,onTextLayout={layout.value=it})
}
/** Takes light from the letters of one [row] that are still to come. The border between is [soft] wide. */
private fun DrawScope.dimUnsung(rows:TextLayoutResult,row:Int,lit:Float,soft:Float){
    val first=rows.getLineStart(row);val last=rows.getLineEnd(row,visibleEnd=true)
    if(lit>=last)return
    val leftward=rows.getParagraphDirection(first)==ResolvedTextDirection.Rtl
    val begin=if(leftward)rows.getLineRight(row) else rows.getLineLeft(row);val end=if(leftward)rows.getLineLeft(row) else rows.getLineRight(row)
    fun x(letter:Int)=if(letter<=first)begin else if(letter>=last)end else rows.getHorizontalPosition(letter,true)
    val whole=lit.toInt();val at=if(lit<=first)begin else x(whole)+(x(whole+1)-x(whole))*(lit-whole)
    val top=if(row==0)0f else rows.getLineTop(row);val bottom=if(row==rows.lineCount-1)size.height else rows.getLineBottom(row)
    // Before the first letter the border lies outside the row, so that a line still to come is dim as a whole.
    val edge=if(lit<=first)(if(leftward)at+soft else at-soft) else at
    val light=if(leftward)listOf(Color.Black.copy(alpha=.62f),Color.Black) else listOf(Color.Black,Color.Black.copy(alpha=.62f))
    drawRect(Brush.horizontalGradient(light,edge-soft/2,edge+soft/2),Offset(0f,top),Size(size.width,bottom-top),blendMode=BlendMode.DstIn)
}

/** The line being sung, large and lit as it is sung, with [around] lines before and after it; with none, only the next one. */
@Composable private fun SongWords(media:IslandMedia,around:Int,size:Float,modifier:Modifier=Modifier){
    DisposableEffect(Unit){SongOnStage.sung=true;onDispose{SongOnStage.sung=false}}
    val line=rememberLyricLine(media)
    val ink=AksaraColors.text
    Column(modifier.fillMaxWidth().semantics{testTag="song-words"}.aksaraMotionChange(line),verticalArrangement=Arrangement.spacedBy(if(around>0)11.dp else 4.dp)){
        for(offset in -around..maxOf(around,1)){
            val text=media.lyrics.getOrNull(line+offset)?.text.orEmpty()
            val at=media.lyrics.getOrNull(line+offset)?.atMs
            val tap=if(at!=null&&media.canSeek)Modifier.aksaraBouncyClick{SongOnStage.goTo(at)} else Modifier
            if(offset==0)SungLine(media,line,text.ifEmpty{"…"},aksaraResolvedTextStyle(size,size*1.28f,700,ink),if(size>20f)4 else 2,tap)
            else if(text.isNotEmpty())AksaraText(text,tap.alpha(if(offset==1||offset==-1).78f else .5f),size=if(around>0)15f else 12.5f,line=if(around>0)20f else 17f,weight=500,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}
