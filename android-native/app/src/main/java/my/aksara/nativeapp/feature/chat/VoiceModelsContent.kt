package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.voice.LocalVoiceTranslation
import my.aksara.nativeapp.feature.voice.BundledSpeech
import my.aksara.nativeapp.feature.voice.SpeechEngine
import my.aksara.nativeapp.feature.voice.SpeechModelReadiness

@Composable internal fun VoiceModelsContent(chatBusy:Boolean,speechSettings:@Composable ()->Unit={}){
    val app=LocalContext.current.applicationContext as Application
    val owner=LocalModelOperationOwner
    var tab by remember{mutableStateOf("Speech")}
    var installed by remember{mutableStateOf<Set<String>>(emptySet())}
    var statusKnown by remember{mutableStateOf(false)}
    var problem by remember{mutableStateOf("")}
    var speechEngine by remember{mutableStateOf(BundledSpeech.engine(app))}
    val sherpaReady=remember{BundledSpeech.isAvailable(app)}
    val androidReady=remember{runCatching{SpeechRecognizer.isOnDeviceRecognitionAvailable(app) ||
        SpeechRecognizer.isRecognitionAvailable(app)}.getOrDefault(false)}
    val malayPackaged=remember{LocalVoiceTranslation.isMalayPackaged(app)}
    LaunchedEffect(tab,owner.job,chatBusy){
        if(tab=="Translation"&&owner.job==null){
            try{
                installed=LocalVoiceTranslation.installed(app)
                statusKnown=true;problem=""
            }catch(e:CancellationException){throw e}
            catch(_:Exception){statusKnown=false;problem="Language models unavailable"}
        }
    }
    AksaraGlobalSelector(listOf("Speech","Translation"),tab){tab=it}
    if(tab=="Speech"){
        AksaraSettingsCluster {
        AksaraText(uiLabel("Selecting ILMU lets active microphone audio and selected reading text reach ILMU AI.","Memilih ILMU membenarkan audio mikrofon aktif dan teks bacaan terpilih dihantar kepada ILMU AI."),size=11f,line=16f)
        SpeechEngineSelector("ILMU AI",true,speechEngine==SpeechEngine.ILMU,!chatBusy,"waveform"){
            BundledSpeech.select(app,SpeechEngine.ILMU);speechEngine=SpeechEngine.ILMU
        }
        SpeechEngineSelector("Sherpa ONNX Engine",sherpaReady,speechEngine==SpeechEngine.SHERPA,!chatBusy,"microchip"){
            BundledSpeech.select(app,SpeechEngine.SHERPA);speechEngine=SpeechEngine.SHERPA
        }
        SpeechEngineSelector("Android Speech Engine",androidReady,speechEngine==SpeechEngine.ANDROID,!chatBusy,"phone"){
            BundledSpeech.select(app,SpeechEngine.ANDROID);speechEngine=SpeechEngine.ANDROID
        }
        // It hears that somebody speaks and writes no words, so it works beside the engine chosen above and is no choice.
        AksaraSettingsLine("Silero Engine","voice",uiLabel("Voice detection in Voice Chat · Always on","Pengesan suara dalam Voice Chat · Sentiasa aktif")){}
        }
        speechSettings()
    }else AksaraSettingsCluster(readable=true){
        LocalVoiceTranslation.languages.forEach{(code,name)->
            val builtIn=code=="en"||code=="ms"
            val ready=code=="en"||(code=="ms"&&malayPackaged)||(!builtIn&&code in installed)
            val working=owner.workingId=="translation:$code"
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText(name,size=15f,line=20f,weight=550)
                    AksaraText(if(builtIn)uiLabel("Built-in","Terbina dalam") else "${LocalVoiceTranslation.downloadMegabytes(app,code)} MB",size=12f,color=AksaraSemanticColour.secondary)
                }
                val label=when{working->if(owner.operation=="Delete")"Removing" else if(owner.networkWaiting)"Waiting for Network" else "Downloading";ready->"Installed";builtIn->"Unavailable";!statusKnown->"Checking";else->"Not installed"}
                if(label!="Not installed")AksaraText(uiStatusLabel(label),size=12f,color=AksaraSemanticColour.status(label))
                if(working&&owner.operation=="Download"){
                    AksaraButton(uiLabel("Stop waiting","Henti menunggu"),owner::cancel,Modifier.widthIn(min=84.dp),height=36.dp)
                }else if(statusKnown&&!working&&!builtIn){
                    AksaraButton(if(ready)uiLabel("Delete","Padam") else uiLabel("Download","Muat turun"),{
                        if(owner.job==null&&!chatBusy){
                            owner.start(app,"translation:$code",if(ready)"Delete" else "Download"){
                                if(ready)LocalVoiceTranslation.remove(app,code)else LocalVoiceTranslation.download(app,code)
                                null
                            }
                        }
                    },Modifier.widthIn(min=84.dp),contentColor=if(ready)AksaraSemanticColour.error else AksaraColors.text,height=36.dp,enabled=owner.job==null&&!chatBusy)
                }
            }
        }
        if(problem.isNotBlank())AksaraText(problem,size=12f,color=AksaraSemanticColour.error)
        if(owner.error.isNotBlank())AksaraText(owner.error,size=12f,color=AksaraSemanticColour.error)
    }
}

@Composable private fun SpeechEngineSelector(name:String,available:Boolean,selected:Boolean,editable:Boolean,icon:String,onSelect:()->Unit)=
    AksaraSettingsChoice(name,icon,selected,available&&editable&&!selected,uiStatusLabel("Unavailable").takeUnless{available},onSelect)

/** Read-only offline recognition diagnostics; separate from system engine selection and translation packs. */
@Composable internal fun VoiceSpeechDiagnostics(chatBusy:Boolean){
    val app=LocalContext.current.applicationContext as Application
    var rows by remember{mutableStateOf<Map<String,String>>(emptyMap())}
    LaunchedEffect(chatBusy){
        if(!chatBusy){
            rows=emptyMap()
            rows=mapOf("en-US" to SpeechModelReadiness.query(app,"en-US"),"ms-MY" to SpeechModelReadiness.query(app,"ms-MY"))
        }
    }
    AksaraText(uiLabel("Android offline speech recognition","Pengecaman pertuturan luar talian Android"),size=16f,weight=600)
    for((code,label) in listOf("en-US" to uiLabel("English","Bahasa Inggeris"),"ms-MY" to uiLabel("Malay","Bahasa Melayu"))){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            AksaraText(label,Modifier.weight(1f),size=14f,line=20f)
            AksaraText(uiStatusLabel(rows[code]?:if(chatBusy)"Unverified" else "Checking"),size=12f,color=AksaraSemanticColour.secondary)
        }
    }
    var translation by remember { mutableStateOf<Set<String>?>(null) }
    val owner=LocalModelOperationOwner
    LaunchedEffect(chatBusy,owner.job){
        translation=null
        if(!chatBusy&&owner.job==null){
            translation=try{LocalVoiceTranslation.installed(app)}catch(e:CancellationException){throw e}catch(_:Exception){null}
        }
    }
    AksaraText(uiLabel("Speech Engine","Enjin pertuturan"),size=16f,weight=600)
    VoiceDiagnosticRow("ILMU AI",if(BundledSpeech.engine(app)==SpeechEngine.ILMU)"Selected" else "Available to select")
    VoiceDiagnosticRow("Sherpa ONNX Engine",if(BundledSpeech.isAvailable(app)) {
        if(BundledSpeech.engine(app)==SpeechEngine.SHERPA)"Selected" else "Built-in"
    } else "Unavailable")
    val androidReady=remember{runCatching{SpeechRecognizer.isOnDeviceRecognitionAvailable(app) ||
        SpeechRecognizer.isRecognitionAvailable(app)}.getOrDefault(false)}
    VoiceDiagnosticRow("Android Speech Engine",when{
        !androidReady->"Unavailable"
        BundledSpeech.engine(app)==SpeechEngine.ANDROID->"Selected"
        else->"Available to select"
    })
    VoiceDiagnosticRow("Silero Engine","Built-in")
    VoiceDiagnosticRow(uiLabel("System Speech Fallback","Sandaran pertuturan sistem"),if(my.aksara.nativeapp.feature.voice.SpeechFallbackConsent.allowed(app))"On" else "Off")
    AksaraText(uiLabel("Translation","Terjemahan"),size=16f,weight=600)
    val malayPackaged=remember{LocalVoiceTranslation.isMalayPackaged(app)}
    VoiceDiagnosticRow("Bergamot (Malay / English)",if(malayPackaged)"Installed" else "Unavailable")
    LocalVoiceTranslation.languages.forEach{(code,name)->
        VoiceDiagnosticRow(name,when{code=="en"->"Installed";code=="ms"->if(malayPackaged)"Installed" else "Unavailable";translation==null->"Unverified";code in translation.orEmpty()->"Installed";else->"Not installed"})
    }
}

@Composable private fun VoiceDiagnosticRow(label:String,status:String){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        AksaraText(label,Modifier.weight(1f),size=14f,line=20f)
        AksaraText(uiStatusLabel(status),size=12f,color=AksaraSemanticColour.status(status))
    }
}
