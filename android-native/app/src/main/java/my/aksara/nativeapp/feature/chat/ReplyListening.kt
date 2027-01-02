package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.Spannable
import android.text.style.LineBackgroundSpan
import android.text.style.ClickableSpan
import android.widget.TextView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.library.BookListenService
import my.aksara.nativeapp.feature.library.EditorialAction
import my.aksara.nativeapp.feature.library.EditorialEnd
import my.aksara.nativeapp.feature.library.ReadAloud
import my.aksara.nativeapp.feature.sara.*

/**
 * A reply read aloud, by the same voice and with the same care as a book. One for the app, so it goes on while another
 * screen is open or the screen is off. In Listening [mode] it starts at the first whole sentence of each new reply.
 */
internal object ReplyListener:ReadAloud {
    private const val REST_MS=10*60_000L
    private val scope by lazy{CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)}
    @Volatile private var voice:MessageListenEngine?=null
    private var opening:Job?=null
    private var following:Job?=null
    private var locale:Locale=Locale.US
    /** The reply that Listening Mode has done with: heard to its end, stopped, or older than the mode. */
    private var heard:String?=null

    /** The reply being read. */
    var messageId by mutableStateOf<String?>(null);private set
    var pieces by mutableStateOf<List<SpokenPiece>>(emptyList());private set
    var mode by mutableStateOf(false);private set
    val error:String? get()=voice?.error
    /** The words that are heard now; null while the voice waits. */
    val saying get()=voice?.saying
    fun mouth(out:FloatArray):Float=voice?.mouth(out)?:0f.also{out.fill(0f)}
    override val active:Boolean get()=messageId!=null
    override val piece:Int get()=voice?.piece?:0
    override val paused:Boolean get()=voice?.paused!=false
    override val title:String get()="Aksara"
    // What is read stays in the app; a notification says only that something is.
    override fun subtitle(malay:Boolean)=if(malay)"Membaca jawapan" else "Reading the reply"

    fun listenTo(on:Boolean,latest:String?){mode=on;if(!on)stop();heard=latest;voice?.setReadingMode(on)}

    /** The language of the reply; when a short one does not say it, that of what was written before it. */
    private fun language(app:Application,text:String,around:String):Locale =
        SpokenLanguage.detect(app,listenText(text))?:SpokenLanguage.detect(app,listenText(around))?:Locale("ms","MY")

    fun start(context:Context,id:String,text:String,around:String){
        opening?.cancel()
        opening=scope.launch{begin(context.applicationContext as Application,id,text,around,true)}
    }
    private suspend fun begin(app:Application,id:String,text:String,around:String,complete:Boolean){
        val (spoken,found)=withContext(Dispatchers.Default){
            val spoken=language(app,text,around)
            spoken to if(complete)SpokenText.reply(text,spoken) else SpokenText.soFar(text,spoken)
        }
        if(found.isEmpty()){
            if(complete){heard=id;if(!mode)NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.AUDIO_UNAVAILABLE)}
            return
        }
        val engine=voice?:MessageListenEngine(app,scope,lasting=true).also{voice=it}
        following?.cancel()
        locale=spoken;pieces=found
        engine.setReadingMode(mode)
        engine.read("reply-$id",found,0,spoken,complete)
        if(engine.activeId==null){close();heard=id;NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.AUDIO_UNAVAILABLE);return}
        messageId=id
        following=scope.launch{
            launch{snapshotFlow{engine.paused}.distinctUntilChanged().collectLatest{waiting->if(waiting){delay(REST_MS);stop()}}}
            launch{snapshotFlow{engine.error}.distinctUntilChanged().collect{if(it!=null)NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.AUDIO_UNAVAILABLE)}}
            snapshotFlow{engine.activeId}.collect{if(it==null){if(messageId==id)heard=id;close()}}
        }
        BookListenService.start(app)
    }
    private fun close(){messageId=null;pieces=emptyList();following?.cancel();following=null}

    /** Follows the chat for as long as it lives: new replies in Listening Mode, and an end to one that is gone. */
    suspend fun watch(context:Context,chat:Flow<ChatState>){
        val app=context.applicationContext as Application
        coroutineScope{
            launch{chat.collect{state->messageId?.let{id->if(streamingReplyIndex(state.messages,id)<0)stop()}}}
            snapshotFlow{mode}.collectLatest{on->if(on)chat.map{it.messages.takeLast(2) to it.busy}.distinctUntilChanged().conflate().collect{(last,busy)->
                val reply=last.lastOrNull()?.takeIf{it.role=="assistant"&&it.id!=heard}?:return@collect
                val complete=!busy&&!reply.incomplete
                // An answer that was stopped half way is not read on its own.
                if(!busy&&reply.incomplete&&messageId!=reply.id)return@collect
                val text=UnifiedContextEngine.visibleAssistantText(reply.text,streaming=reply.incomplete)
                if(messageId!=reply.id){
                    // A question that is being dictated is not talked over.
                    my.aksara.nativeapp.feature.voice.VoiceCaptureOwner.lease.awaitIdle()
                    begin(app,reply.id,text,last.first().text,complete)
                }else{
                    val found=withContext(Dispatchers.Default){if(busy)SpokenText.soFar(text,locale) else SpokenText.reply(text,locale)}
                    if(messageId==reply.id){pieces=found;voice?.extend("reply-"+reply.id,found,!busy)}
                }
            }}
        }
    }

    override fun pauseOrResume(context:Context){
        val engine=voice?:return
        if(engine.paused){engine.resume();if(!engine.paused)BookListenService.start(context.applicationContext)} else engine.pause()
    }
    override fun pause(){val now=voice?:return;scope.launch{now.pause()}}
    override fun skip(sentences:Int){voice?.moveTo(piece+sentences)}
    fun moveTo(index:Int){voice?.moveTo(index)}
    fun nextSpeed(context:Context):Float=ListenSpeed.next(context).also{voice?.speedChanged()}
    override fun stop(){opening?.cancel();messageId?.let{heard=it};voice?.stop();close()}
    const val LABEL="Reading Reply"
    override fun activity(malay:Boolean):WorkspaceActivity? = if(!active)null else WorkspaceActivity(LABEL,if(paused)"Paused" else "Playing Response",
        media=IslandMedia(subtitle(malay),"Aksara · ${percent()}%",playing=!paused,canPrevious=true,canNext=true,canStop=true))
    override fun percent():Int=((piece+1)*100L/pieces.size.coerceAtLeast(1)).toInt().coerceIn(0,100)
}

/** What the text on screen knows of the voice. [follow] is false while the reader looks elsewhere in the chat. */
@Immutable internal data class SpokenOnScreen(val pieces:List<SpokenPiece>,val piece:Int,val follow:Boolean,val above:Dp,val jump:(Int)->Unit)
internal val LocalSpokenOnScreen=compositionLocalOf<SpokenOnScreen?>{null}

/** How strong the light behind the sentence being read is. */
private const val LIGHT=.17f
/** Its own paint: the one of the text casts the shadow of the letters, and that would make the light a dark box. */
private class SpokenLight(private val view:TextView,private val from:Int,private val until:Int,private val colour:Int):LineBackgroundSpan {
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=colour}
    fun shows(range:IntRange,end:Int,ink:Int)=range.first==from&&end==until&&ink==colour
    override fun drawBackground(canvas:Canvas,text:Paint,left:Int,right:Int,top:Int,baseline:Int,bottom:Int,all:CharSequence,start:Int,end:Int,line:Int){
        val layout=view.layout?:return
        if(line>=layout.lineCount||until<=start||from>=end)return
        val x=if(from>start)layout.getPrimaryHorizontal(from) else layout.getLineLeft(line)
        val to=if(until<end)layout.getPrimaryHorizontal(until) else layout.getLineRight(line)
        val dp=view.resources.displayMetrics.density
        canvas.drawRoundRect(minOf(x,to)-3*dp,top.toFloat(),maxOf(x,to)+3*dp,bottom.toFloat(),6*dp,6*dp,paint)
    }
}
/** The same light in Compose. */
internal fun Modifier.spokenLight(sentence:IntRange?,ink:Color,layout:()->TextLayoutResult?):Modifier=if(sentence==null)this else drawBehind{
    val set=layout()?.takeIf{sentence.last<it.layoutInput.text.length}?:return@drawBehind
    val first=set.getLineForOffset(sentence.first);val last=set.getLineForOffset(sentence.last)
    for(line in first..last){
        val x=if(line==first)set.getHorizontalPosition(sentence.first,true) else set.getLineLeft(line)
        val to=if(line==last&&sentence.last+1<set.getLineEnd(line,true))set.getHorizontalPosition(sentence.last+1,true) else set.getLineRight(line)
        val top=set.getLineTop(line)
        drawRoundRect(ink.copy(alpha=LIGHT),Offset(minOf(x,to)-3.dp.toPx(),top),Size(kotlin.math.abs(to-x)+6.dp.toPx(),set.getLineBottom(line)-top),CornerRadius(6.dp.toPx()))
    }
}
/** Lights the sentence being read. The text of a view is its own copy, so nothing of this is kept with the message. */
internal fun TextView.lightSpoken(sentence:IntRange?,ink:Color){
    val text=text as? Spannable?:return
    val old=text.getSpans(0,text.length,SpokenLight::class.java)
    val end=sentence?.let{(it.last+1).coerceAtMost(text.length)}?:0
    val colour=ink.copy(alpha=LIGHT).toArgb()
    if(old.isEmpty()&&sentence==null||old.size==1&&sentence!=null&&old[0].shows(sentence,end,colour))return
    old.forEach(text::removeSpan)
    if(sentence!=null&&sentence.first<end)text.setSpan(SpokenLight(this,sentence.first,end,colour),sentence.first,end,Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
}
/** A tap on a sentence reads on from there; links keep their own tap, and a long press its menu. */
@android.annotation.SuppressLint("ClickableViewAccessibility")
internal fun TextView.tapSpoken(places:List<IntRange?>?,jump:((Int)->Unit)?){
    if(places==null||jump==null){if(hasOnClickListeners()){setOnClickListener(null);setOnTouchListener(null)};return}
    var x=0f;var y=0f
    setOnTouchListener{_,event->x=event.x;y=event.y;false}
    setOnClickListener{
        val at=getOffsetForPosition(x,y)
        val link=(text as? Spannable)?.getSpans(at,at,ClickableSpan::class.java).orEmpty().isNotEmpty()
        if(!link)places.indexOfFirst{it!=null&&at<=it.last}.takeIf{it>=0}?.let(jump)
    }
}
/** Brings a sentence to where it can be read, below what covers the top of the chat. */
@OptIn(ExperimentalFoundationApi::class)
internal suspend fun BringIntoViewRequester.showSpoken(top:Float,bottom:Float,width:Float,above:Float){bringIntoView(Rect(0f,top-above,width,bottom+above*.35f))}

/** Plain text of a reply while it is read. */
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun SpokenPlainText(text:String,spoken:SpokenOnScreen,modifier:Modifier=Modifier){
    val places=remember(text,spoken.pieces){SpokenText.places(text,spoken.pieces)}
    val lit=places.getOrNull(spoken.piece)
    val style=aksaraResolvedTextStyle(15f,23.85f,400,AksaraColors.text,tracking=-.12f)
    val ink=AksaraColors.text
    val layout=remember{arrayOfNulls<TextLayoutResult>(1)}
    val view=remember{BringIntoViewRequester()}
    val above=with(LocalDensity.current){spoken.above.toPx()}
    LaunchedEffect(lit,spoken.follow){
        if(lit==null||!spoken.follow)return@LaunchedEffect
        withFrameNanos{}
        val now=layout[0]?:return@LaunchedEffect
        if(lit.last<now.layoutInput.text.length)view.showSpoken(now.getLineTop(now.getLineForOffset(lit.first)),now.getLineBottom(now.getLineForOffset(lit.last)),now.size.width.toFloat(),above)
    }
    val jump by rememberUpdatedState(spoken.jump)
    BasicText(text,modifier.bringIntoViewRequester(view).spokenLight(lit,ink){layout[0]}.pointerInput(places){awaitEachGesture{
        val down=awaitFirstDown(requireUnconsumed=false)
        val up=waitForUpOrCancellation()?:return@awaitEachGesture
        if(up.uptimeMillis-down.uptimeMillis>300)return@awaitEachGesture
        val at=layout[0]?.getOffsetForPosition(up.position)?:return@awaitEachGesture
        places.indexOfFirst{it!=null&&at<=it.last}.takeIf{it>=0}?.let(jump)
    }},style=style,onTextLayout={layout[0]=it})
}

/** Tells the texts of one message where the voice is, and nothing to all the others. */
@Composable internal fun SpokenMessage(id:String,follow:()->Boolean,above:Dp,onJump:()->Unit,content:@Composable ()->Unit){
    val now=if(ReplyListener.messageId!=id)null else SpokenOnScreen(ReplyListener.pieces,ReplyListener.piece,follow(),above){onJump();ReplyListener.moveTo(it)}
    CompositionLocalProvider(LocalSpokenOnScreen provides now,content=content)
}

/** The character reads the reply: small, over the controls, and out of the way of a keyboard. Touches pass through her. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun ReplyReader(){
    val context=LocalContext.current
    val character=SaraCharacter.load(context).choice
    if(!character.listen||WindowInsets.isImeVisible)return
    val source=remember(character){SaraCharacter.source(context,character)}
    val wallpaper=LocalAksaraAppearance.current?.state?.wallpaper?:fallbackWallpaperId
    val flat=aksaraFlatTheme()
    var absent by remember(character){mutableStateOf(false)}
    if(!absent)Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.BottomCenter){
        SaraFigure(source,SaraShot.BUST,.10f,remember(wallpaper,flat){SaraWorld.of(context,wallpaper,flat)},if(character.imported)character.name else "Sara",Modifier.size(176.dp,152.dp),instead={LaunchedEffect(Unit){absent=true}}){her->
            val said=ReplyListener.saying
            her.speaking=said!=null
            her.mood=said?.mood?:Mood.CALM
            her.level=ReplyListener.mouth(her.mouth)
        }
    }
}

/** The controls of a reply being read: the ones of a book, in one row over the composer. */
@Composable internal fun ReplyListenBar(onMoved:()->Unit){
    val context=LocalContext.current
    AksaraGlassSurface(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp).testTag("reply-listen-bar"),radius=999.dp,role=LiquidGlassRole.Floating,border=Color.Transparent,physics=false){
        Row(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
            EditorialAction("media-previous",uiLabel("Previous sentence","Ayat sebelumnya"),{onMoved();ReplyListener.skip(-1)})
            EditorialAction(if(ReplyListener.paused)"play" else "pause",if(ReplyListener.paused)uiLabel("Continue","Sambung") else uiLabel("Pause","Jeda"),{onMoved();ReplyListener.pauseOrResume(context)},active=true)
            EditorialAction("media-next",uiLabel("Next sentence","Ayat seterusnya"),{onMoved();ReplyListener.skip(1)})
            AksaraButton(ListenSpeed.label(ListenSpeed.of(context)),{ReplyListener.nextSpeed(context)},Modifier.widthIn(min=84.dp),icon="gauge",height=40.dp,size=13f)
            EditorialEnd("stop",uiLabel("Stop","Henti"),{ReplyListener.stop()})
        }
    }
}
