package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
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
    fun goTo(at:Long){
        val seek=controls?.seek?:return
        song=song?.takeIf{it.canSeek}?.movedTo(at,AksaraMonotonicClock.nowMillis())?:return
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
        if(tall>=120.dp)SaraSings(media,tall,Modifier.align(Alignment.BottomStart).offset(x=(-14).dp))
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
    // The kittens of the wallpaper look at her face while she sings.
    val face=remember{arrayOfNulls<Offset>(1)}
    DisposableEffect(media.playing){LiveSinger.at=if(media.playing)face[0] else null;onDispose{LiveSinger.at=null}}
    SaraFigure(source,SaraShot.WAIST,.17f,remember(wallpaper,flat){saraLight(wallpaper,flat)},if(character.imported)character.name else "Sara",modifier.size(tall*.73f,tall).onGloballyPositioned{
        val b=it.boundsInWindow();face[0]=Offset(b.center.x,b.top+b.height*.3f);if(now.playing)LiveSinger.at=face[0]}){her->
        her.cover=shine
        val at=now.position(AksaraMonotonicClock.nowMillis())
        val sings=now.playing&&!now.loading&&words.sings(at)
        her.music=now.playing;her.singing=true
        her.speaking=sings;her.level=if(sings)words.mouth(at,her.mouth).coerceAtLeast(.3f) else 0f
        if(!sings)her.mouth.fill(0f)
        her.mood=if(now.playing)words.mood else Mood.CALM
    }
}

/** Long lines that do not fit dissolve above and below instead of being cut. */
private fun Modifier.softEnds()=graphicsLayer{compositingStrategy=CompositingStrategy.Offscreen}.drawWithCache{
    val edge=(18.dp.toPx()/size.height).coerceAtMost(.5f)
    val mask=Brush.verticalGradient(0f to Color.Transparent,edge to Color.Black,1f-edge to Color.Black,1f to Color.Transparent)
    onDrawWithContent{drawContent();drawRect(mask,blendMode=BlendMode.DstIn)}
}

/** The line being sung, large and lit word by word, with [around] lines before and after it; with none, only the next one. */
@Composable private fun SongWords(media:IslandMedia,around:Int,size:Float,modifier:Modifier=Modifier){
    DisposableEffect(Unit){SongOnStage.sung=true;onDispose{SongOnStage.sung=false}}
    val line=rememberLyricLine(media)
    val song=remember(media.lyrics){SaraSong(media.lyrics)}
    var letters by remember(line,media.lyrics){mutableIntStateOf(0)}
    LaunchedEffect(media,line){while(true){letters=song.letters(media.position(AksaraMonotonicClock.nowMillis()));if(!media.playing)break;delay(60L)}}
    val ink=AksaraColors.text
    Column(modifier.fillMaxWidth().semantics{testTag="song-words"}.aksaraMotionChange(line),verticalArrangement=Arrangement.spacedBy(if(around>0)11.dp else 4.dp)){
        for(offset in -around..maxOf(around,1)){
            val text=media.lyrics.getOrNull(line+offset)?.text.orEmpty()
            val at=media.lyrics.getOrNull(line+offset)?.atMs
            val tap=if(at!=null&&media.canSeek)Modifier.aksaraBouncyClick{SongOnStage.goTo(at)} else Modifier
            if(offset==0){
                val shown=text.ifEmpty{"…"}
                BasicText(buildAnnotatedString{append(shown);if(letters<text.length)addStyle(SpanStyle(color=ink.copy(alpha=.62f)),letters,text.length)},tap,
                    style=aksaraResolvedTextStyle(size,size*1.28f,700,ink),maxLines=if(size>20f)4 else 2,overflow=TextOverflow.Ellipsis)
            } else if(text.isNotEmpty())AksaraText(text,tap.alpha(if(offset==1||offset==-1).78f else .5f),size=if(around>0)15f else 12.5f,line=if(around>0)20f else 17f,weight=500,maxLines=2,overflow=TextOverflow.Ellipsis)
        }
    }
}
