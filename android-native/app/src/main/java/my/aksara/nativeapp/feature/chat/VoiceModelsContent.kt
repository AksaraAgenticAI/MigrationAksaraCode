package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Intent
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

@Composable internal fun VoiceModelsContent(chatBusy:Boolean){
    val app=LocalContext.current.applicationContext as Application
    val owner=LocalModelOperationOwner
    var tab by remember{mutableStateOf("Speech")}
    var installed by remember{mutableStateOf<Set<String>>(emptySet())}
    var statusKnown by remember{mutableStateOf(false)}
    var problem by remember{mutableStateOf("")}
    val available=remember{runCatching{SpeechRecognizer.isOnDeviceRecognitionAvailable(app)}.getOrDefault(false)}
    LaunchedEffect(tab,owner.job){
        if(tab=="Translation"&&owner.job==null){
            try{
                installed=LocalVoiceTranslation.installed()
                statusKnown=true;problem=""
                if("ms" !in installed && !app.getSharedPreferences("aksara_voice_models",0).getBoolean("default_requested",false)&&!chatBusy){
                    app.getSharedPreferences("aksara_voice_models",0).edit().putBoolean("default_requested",true).apply()
                    owner.start(app,"translation:ms","Download"){LocalVoiceTranslation.download("ms");null}
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){statusKnown=false;problem="Language models unavailable"}
        }
    }
    AksaraGlobalSelector(listOf("Speech","Translation"),tab){tab=it}
    if(tab=="Speech"){
        ModelTextRow("Android Speech","System Engine",if(available)"Default" else "Unavailable")
        ModelTextRow("Whisper Base Q5","Low End · 4–8 GB RAM · ~60 MB","Evaluating")
        ModelTextRow("Whisper Small Q5","Mid Range · 6–8 GB RAM · ~190 MB","Evaluating")
        ModelTextRow("Qwen3-ASR 0.6B INT8","Flagship · 8–12 GB RAM · ~1 GB","Evaluating")
    }else{
        LocalVoiceTranslation.languages.forEach{(code,name)->
            val ready=code=="en"||code in installed
            val working=owner.workingId=="translation:$code"
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText(name,size=14f,weight=600)
                    AksaraText(if(code=="en")"Built-in" else if(code=="ms")"Default · ~30 MB" else "~30 MB",size=11f,color=AksaraSemanticColour.secondary)
                }
                AksaraText(when{working->if(owner.operation=="Delete")"Removing" else "Downloading";ready->"Installed";!statusKnown->"Checking";else->"Not installed"},size=11f,color=AksaraSemanticColour.secondary)
                if(statusKnown&&!working&&code!="en"&&(!ready||code!="ms")){
                    AksaraButton("",{
                        if(owner.job==null&&!chatBusy){
                            owner.start(app,"translation:$code",if(ready)"Delete" else "Download"){
                                if(ready)LocalVoiceTranslation.remove(code)else LocalVoiceTranslation.download(code)
                                null
                            }
                        }
                    },Modifier.size(40.dp),icon=if(ready)"trash" else "download",height=40.dp,enabled=owner.job==null&&!chatBusy)
                }
            }
        }
        if(problem.isNotBlank())AksaraText(problem,size=11f,color=AksaraSemanticColour.error)
        if(owner.error.isNotBlank())AksaraText(owner.error,size=11f,color=AksaraSemanticColour.error)
    }
}
@Composable private fun ModelTextRow(name:String,metadata:String,status:String){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
            AksaraText(name,size=14f,weight=600)
            AksaraText(metadata,size=11f,color=AksaraSemanticColour.secondary)
        }
        AksaraText(status,size=11f,color=AksaraSemanticColour.secondary)
    }
}
