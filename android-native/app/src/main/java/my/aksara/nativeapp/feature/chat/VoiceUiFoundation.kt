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
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.voice.AksaraSpeechInput
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.BasicTextField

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

/** The composer receives only a finalized transcript; no direct submission on Done. */
@Composable internal fun VoiceComposerFoundation(kind:String,onCancel:()->Unit,speech:AksaraSpeechInput,onDone:()->Unit){
    Column(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row(Modifier.fillMaxWidth().heightIn(min=40.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraButton(uiLabel("Cancel","Batal"),onCancel,height=36.dp)
            AksaraIcon("mic",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
            VoiceInputWaveform(Modifier.weight(1f).height(20.dp),speech.level)
            AksaraButton(if(speech.owner==null)"Retry" else "Done",onDone,height=36.dp,enabled=!speech.stopping)
        }
        if(speech.partial.isNotBlank())AksaraText(speech.partial,size=12f,maxLines=2)
        speech.error?.let{AksaraText(it,size=11f,color=AksaraSemanticColour.error)}
    }
}
@Composable internal fun VoiceInputWaveform(modifier:Modifier,level:Float=0f){
    val ink=AksaraUnifiedGlass.secondary
    Canvas(modifier){
        if(level<=0f)drawLine(ink,Offset(0f,center.y),Offset(size.width,center.y),strokeWidth=1.dp.toPx(),cap=StrokeCap.Round)
        else drawLine(ink,Offset(0f,center.y),Offset(size.width*level,center.y),strokeWidth=4.dp.toPx(),cap=StrokeCap.Round)
    }
}

@Composable internal fun VoiceDetailFoundation(notes:Boolean,onClose:()->Unit,speech:AksaraSpeechInput,listen:MessageListenEngine,onUseTranscript:(String)->Unit){
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraDialogHeader(if(notes)"Voice Notes" else "Live Translation",onClose)
            Column(Modifier.fillMaxWidth().then(if(notes) Modifier else Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState())),verticalArrangement=Arrangement.spacedBy(if(notes) 5.dp else 10.dp)){
            if(notes){
                VoiceNotesContent(speech,listen,onUseTranscript)
            }else{
                LocalConversationTranslation(speech,listen)
            }
            }
        }
    }
}
