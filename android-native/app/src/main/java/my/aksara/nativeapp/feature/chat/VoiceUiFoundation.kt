package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.voice.AksaraSpeechInput
import androidx.compose.ui.platform.LocalContext

/** Gesture acceptance is separate from the speech input lifetime. */
internal class VoiceHoldGesture(private val cancelDistance:Float){
    private var offset=0f
    var holding=false;private set
    var cancelled=false;private set
    fun start(){offset=0f;holding=true;cancelled=false}
    fun drag(dx:Float){if(holding&&!cancelled){offset+=dx;if(offset<=-cancelDistance)cancelled=true}}
    fun finish():Boolean{val send=holding&&!cancelled;holding=false;cancelled=false;offset=0f;return send}
    fun cancel(){holding=false;cancelled=false;offset=0f}
}

/** Shared icon-only audio controls. Content descriptions preserve accessibility. */
@Composable internal fun AudioControl(icon:String,label:String,onClick:()->Unit,enabled:Boolean=true,
    tint:Color=AksaraUnifiedGlass.primary,diameter:Dp=44.dp,emphasized:Boolean=false){
    Box(Modifier.size(diameter).aksaraBouncyClick(enabled=enabled,onClick=onClick)
        .semantics{contentDescription=label},contentAlignment=Alignment.Center){
        if(emphasized)AksaraGlassSurface(Modifier.fillMaxSize(),radius=999.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
            AksaraIcon(icon,Modifier.align(Alignment.Center).size(23.dp),if(enabled)tint else AksaraSemanticColour.disabled)
        }else AksaraIcon(icon,Modifier.size(22.dp),if(enabled)tint else AksaraSemanticColour.disabled)
    }
}

/** The composer receives only a finalized transcript; no direct submission on Done. */
@Composable internal fun VoiceComposerFoundation(kind:String,onCancel:()->Unit,speech:AksaraSpeechInput,finalText:String="",onDone:()->Unit){
    val samples=remember{mutableStateListOf<Float>()}
    LaunchedEffect(speech.owner){
        samples.clear()
        while(speech.owner!=null&&!speech.stopping){
            if(samples.size>=32)samples.removeAt(0)
            samples.add(speech.level)
            kotlinx.coroutines.delay(70)
        }
    }
    val errorOnly=speech.owner==null&&finalText.isBlank()&&speech.error!=null
    Column(Modifier.fillMaxWidth().then(if(speech.recoveryPurpose!=null)Modifier.heightIn(max=156.dp).verticalScroll(rememberScrollState()) else Modifier).padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterVertically),horizontalAlignment=Alignment.CenterHorizontally){
        Row(Modifier.fillMaxWidth().heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AudioControl("close",uiLabel("Cancel","Batal"),onCancel)
            if(errorOnly) AksaraText(uiStatusLabel(speech.error.orEmpty()),Modifier.weight(1f),size=12f,color=AksaraSemanticColour.error,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            else VoiceInputWaveform(Modifier.weight(1f).height(28.dp),speech.level,if(speech.owner!=null)samples.toList() else emptyList())
            AudioControl(if(speech.owner==null&&finalText.isBlank())"refresh" else "audio-confirm",if(speech.owner==null&&finalText.isBlank())uiLabel("Retry","Cuba semula") else uiLabel("Done","Selesai"),onDone,enabled=!speech.stopping,emphasized=true)
        }
        val transcript=speech.partial.ifBlank{finalText}
        if(transcript.isNotBlank())LiveTranscript(transcript)
        if(speech.startingDictation)AksaraText(uiLabel("Starting microphone…","Menyediakan mikrofon…"),Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center,size=11f,color=AksaraSemanticColour.secondary)
        if(speech.stopping)AksaraText(uiLabel("Processing","Memproses"),Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center,size=11f,color=AksaraSemanticColour.secondary)
        speech.error?.takeUnless{errorOnly}?.let{AksaraText(uiStatusLabel(it),Modifier.fillMaxWidth(),size=11f,color=AksaraSemanticColour.error,textAlign=androidx.compose.ui.text.style.TextAlign.Center)}
        SpeechRecoveryControl(speech,"dictation")
    }
}

/** Follow the newest words only while the reader is already at the end of the transcript. */
internal object TranscriptFollow{
    fun atBottom(value:Int,max:Int,slack:Int):Boolean=max<=0||value>=max-slack.coerceAtLeast(0)
}

/**
 * Compact four-line viewport over the complete live transcript. New recognition scrolls into view
 * unless the user has scrolled back to review; returning to the end resumes following. The text is
 * never clipped, so what the user reviews is exactly what Done commits.
 */
@Composable internal fun LiveTranscript(text:String,size:Float=12f,lines:Int=4){
    val scroll=rememberScrollState()
    val density=androidx.compose.ui.platform.LocalDensity.current
    val lineSp=size*1.6f
    val viewport=with(density){(lineSp*lines).sp.toDp()}
    val slack=with(density){(lineSp*.5f).sp.roundToPx()}
    var follow by remember{mutableStateOf(true)}
    // Only a user drag or fling changes the follow decision; content growth never does.
    LaunchedEffect(scroll){
        androidx.compose.runtime.snapshotFlow{scroll.isScrollInProgress to scroll.value}.collect{(moving,value)->
            if(moving)follow=TranscriptFollow.atBottom(value,scroll.maxValue,slack)
        }
    }
    LaunchedEffect(scroll){
        androidx.compose.runtime.snapshotFlow{scroll.maxValue}.collect{max->
            if(follow&&!scroll.isScrollInProgress&&scroll.value!=max)scroll.scrollTo(max)
        }
    }
    Box(Modifier.fillMaxWidth().heightIn(max=viewport).verticalScroll(scroll)){
        AksaraText(text,Modifier.fillMaxWidth(),size=size,line=lineSp)
    }
}

@Composable internal fun SpeechRecoveryControl(speech:AksaraSpeechInput,purpose:String){
    if(speech.recoveryPurpose!=purpose)return
    val context=LocalContext.current
    if(speech.cloudRecoveryPurpose==purpose){
        AksaraText(uiLabel("ILMU AI sends microphone audio to the cloud while listening. Allow it for future voice requests?", "ILMU AI menghantar audio mikrofon ke awan semasa mendengar. Benarkan untuk permintaan suara seterusnya?"),size=11f)
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(uiLabel("Use Offline","Guna Luar Talian"),{speech.declineIlmuRecognition(purpose)},Modifier.weight(1f),height=36.dp)
            AksaraButton(uiLabel("Allow ILMU","Benarkan ILMU"),{speech.retryWithIlmuRecognition(purpose)},Modifier.weight(1f),height=36.dp)
        }
        return
    }
    val allowed=my.aksara.nativeapp.feature.voice.SpeechFallbackConsent.allowed(context)
    if(!allowed)AksaraText(uiLabel("Your Android speech service may send audio online. Allow automatic system fallback for future microphone, notes and translation requests? You can revoke this in Settings, Audio.",
        "Perkhidmatan pengecaman Android mungkin menghantar audio dalam talian. Benarkan sandaran automatik untuk mikrofon, nota dan terjemahan? Kebenaran boleh ditarik balik dalam Tetapan, Audio."),size=11f)
    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraButton(uiLabel("Cancel","Batal"),{speech.declineSystemRecognition(purpose)},Modifier.weight(1f),height=36.dp)
        AksaraButton(if(allowed)uiLabel("Retry","Cuba semula") else uiLabel("Allow","Benarkan"),{speech.retryWithSystemRecognition(purpose)},Modifier.weight(1f),height=36.dp)
    }
}

/** Samples represent observed amplitudes; silence never produces a fake waveform. */
@Composable internal fun VoiceInputWaveform(modifier:Modifier,level:Float=0f,samples:List<Float> = emptyList(),progress:Float?=null){
    val ink=AksaraUnifiedGlass.secondary
    val active=AksaraUnifiedGlass.primary
    Canvas(modifier){
        val count=32
        val step=size.width/count
        if(samples.isEmpty()&&level<=0f){
            drawLine(ink.copy(alpha=.55f),Offset(0f,center.y),Offset(size.width,center.y),strokeWidth=1.dp.toPx(),cap=StrokeCap.Round)
        }else{
            for(i in 0 until count){
                val sample=if(samples.isEmpty()){
                    if(i==count-1)level else 0f
                }else if(samples.size<=count){
                    samples.getOrNull(i-(count-samples.size))?:0f
                }else {
                    val start=i*samples.size/count
                    val end=((i+1)*samples.size/count).coerceAtLeast(start+1)
                    (start until end).maxOf{samples[it]}
                }
                val height=(sample.coerceIn(0f,1f)*size.height*.9f).coerceAtLeast(2.dp.toPx())
                val color=if(progress!=null&&i.toFloat()/count<=progress)active else ink.copy(alpha=if(progress==null).85f else .35f)
                val x=(i+.5f)*step
                drawLine(color,Offset(x,center.y-height/2),Offset(x,center.y+height/2),strokeWidth=minOf(3.dp.toPx(),step*.55f),cap=StrokeCap.Round)
            }
        }
    }
}

@Composable internal fun VoiceDetailFoundation(notes:Boolean,onClose:()->Unit,speech:AksaraSpeechInput,listen:MessageListenEngine,onUseTranscript:(String)->Unit){
    var showHistory by remember(notes){mutableStateOf(false)}
    val back:()->Unit={if(notes&&showHistory){listen.stop();showHistory=false}else onClose()}
    AksaraGlassModal(onClose=back,preferredHeight=Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(if(notes)uiLabel("Voice Notes","Nota Suara") else uiLabel("Live Translation","Terjemahan Langsung"),back,closeModal=!showHistory)
            Column(Modifier.fillMaxWidth().weight(1f,fill=false).heightIn(max=480.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(if(notes) 5.dp else 10.dp)){
            if(notes){
                VoiceNotesContent(speech,listen,onUseTranscript,showHistory){showHistory=it}
            }else{
                LocalConversationTranslation(speech,listen)
            }
            }
        }
    }
}
