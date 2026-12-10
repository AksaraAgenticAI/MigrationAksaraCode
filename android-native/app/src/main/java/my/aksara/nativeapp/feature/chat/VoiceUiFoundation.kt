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
            AksaraButton("Cancel",onCancel,height=36.dp)
            AksaraIcon("mic",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
            VoiceInputWaveform(Modifier.weight(1f).height(20.dp),speech.level)
            AksaraButton(if(speech.owner==null)"Retry" else "Done",onDone,height=36.dp,enabled=!speech.stopping)
        }
        if(speech.partial.isNotBlank())AksaraText(speech.partial,size=12f,maxLines=2)
        speech.error?.let{AksaraText(it,size=11f,color=AksaraSemanticColour.error)}
    }
}
@Composable private fun VoiceInputWaveform(modifier:Modifier,level:Float=0f){
    val ink=AksaraUnifiedGlass.secondary
    Canvas(modifier){
        if(level<=0f)drawLine(ink,Offset(0f,center.y),Offset(size.width,center.y),strokeWidth=1.dp.toPx(),cap=StrokeCap.Round)
        else drawLine(ink,Offset(0f,center.y),Offset(size.width*level,center.y),strokeWidth=4.dp.toPx(),cap=StrokeCap.Round)
    }
}

@Composable internal fun VoiceDetailFoundation(notes:Boolean,onClose:()->Unit,speech:AksaraSpeechInput,onUseTranscript:(String)->Unit){
    val context=LocalContext.current
    var transcript by remember{mutableStateOf("")}
    var permissionDenied by remember{mutableStateOf(false)}
    fun startNote(){speech.start("notes"){text->transcript=listOf(transcript.trimEnd(),text).filter{it.isNotBlank()}.joinToString("\n").take(20000)}}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted&&notes)startNote()else permissionDenied=true}
    fun recordNote(){permissionDenied=false;if(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED)startNote()else permission.launch(android.Manifest.permission.RECORD_AUDIO)}
    DisposableEffect(speech){onDispose{speech.cancel()}}
    var reversed by remember { mutableStateOf(false) }
    var languagePicker by remember { mutableStateOf(0) }
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraDialogHeader(if(notes)"Voice Notes" else "Live Translation",onClose)
            Column(Modifier.fillMaxWidth().heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            if(notes){
                AksaraText(if(speech.owner=="notes")"Listening" else "Voice Notes",size=18f,weight=600)
                 VoiceInputWaveform(Modifier.fillMaxWidth().height(24.dp),speech.level)
                AksaraText("Transcript",size=14f,weight=550)
                BasicTextField(transcript,{transcript=it.take(20000)},Modifier.fillMaxWidth().heightIn(min=56.dp),textStyle=AksaraTypography.style(13f,color=AksaraSemanticColour.primary))
                 if(speech.partial.isNotBlank())AksaraText(speech.partial,size=12f,color=AksaraSemanticColour.secondary)
                 speech.error?.let{AksaraText(it,size=11f,color=AksaraSemanticColour.error)}
                 if(permissionDenied)AksaraText("Microphone permission denied",size=11f,color=AksaraSemanticColour.error)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraButton("Record",::recordNote,Modifier.weight(1f),height=40.dp,enabled=speech.owner==null)
                    AksaraButton("Pause",{},Modifier.weight(1f),height=40.dp,enabled=false)
                    AksaraButton("Stop",speech::finish,Modifier.weight(1f),height=40.dp,enabled=speech.owner=="notes"&&!speech.stopping)
                }
                AksaraButton("Save",{},Modifier.fillMaxWidth(),height=40.dp,enabled=false)
                AksaraButton("Send to Chat",{onUseTranscript(transcript)},Modifier.fillMaxWidth(),height=40.dp,enabled=transcript.isNotBlank()&&speech.owner==null)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton("Summary",{},Modifier.weight(1f),height=36.dp,enabled=false)
                    AksaraButton("Key Points",{},Modifier.weight(1f),height=36.dp,enabled=false)
                    AksaraButton("History",{},Modifier.weight(1f),height=36.dp,enabled=false)
                }
            }else{
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                        AksaraButton(if(reversed)"English" else "Malay",{languagePicker=if(languagePicker==1)0 else 1},Modifier.fillMaxWidth(),height=40.dp)
                    }
                    AksaraButton("",{reversed=!reversed;languagePicker=0},Modifier.width(44.dp).semantics{contentDescription="Swap languages"},icon="repeat",height=44.dp)
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                        AksaraButton(if(reversed)"Malay" else "English",{languagePicker=if(languagePicker==2)0 else 2},Modifier.fillMaxWidth(),height=40.dp)
                    }
                }
                if(languagePicker!=0)AksaraGlobalSelector(listOf("Malay","English"),if((languagePicker==1)==reversed)"English" else "Malay"){choice->
                    reversed=if(languagePicker==1)choice=="English" else choice=="Malay";languagePicker=0
                }
                AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
                    AksaraText("Original",Modifier.padding(12.dp),size=13f,weight=550)
                }
                AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
                    AksaraText("Translation",Modifier.padding(12.dp),size=13f,weight=550)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraButton(if(reversed)"English" else "Malay",{},Modifier.weight(1f),icon="mic",height=40.dp,enabled=false)
                    AksaraButton(if(reversed)"Malay" else "English",{},Modifier.weight(1f),icon="mic",height=40.dp,enabled=false)
                }
                AksaraButton("Read Aloud",{},Modifier.fillMaxWidth(),height=36.dp,enabled=false)
                AksaraButton("Auto Conversation",{},Modifier.fillMaxWidth(),height=36.dp,enabled=false)
            }
            }
        }
    }
}
