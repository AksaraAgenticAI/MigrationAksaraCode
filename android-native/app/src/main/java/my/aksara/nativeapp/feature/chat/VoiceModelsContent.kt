package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.content.Intent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.voice.LocalVoiceTranslation
import my.aksara.nativeapp.feature.voice.OfflineSpeechModels
import my.aksara.nativeapp.feature.voice.SpeechModelReadiness
import java.util.Locale

@Composable internal fun VoiceModelsContent(chatBusy:Boolean,speechSettings:@Composable ()->Unit={}){
    val app=LocalContext.current.applicationContext as Application
    val owner=LocalModelOperationOwner
    var tab by remember{mutableStateOf("Speech")}
    var installed by remember{mutableStateOf<Set<String>>(emptySet())}
    var statusKnown by remember{mutableStateOf(false)}
    var problem by remember{mutableStateOf("")}
    var speechRows by remember{mutableStateOf<List<OfflineSpeechModels.Row>>(emptyList())}
    val progress by owner.progress.collectAsState()
    val available=remember{runCatching{SpeechRecognizer.isOnDeviceRecognitionAvailable(app)||SpeechRecognizer.isRecognitionAvailable(app)}.getOrDefault(false)}
    var attemptedDefault by remember{mutableStateOf(false)}
    LaunchedEffect(tab,owner.job,chatBusy){
        if(tab=="Speech"&&owner.job==null){
            try{
                speechRows=OfflineSpeechModels.rows(app);problem=""
            }
            catch(e:CancellationException){throw e}
            catch(_:Exception){problem="Speech catalog unavailable"}
        }
        if(tab=="Translation"&&owner.job==null){
            try{
                installed=LocalVoiceTranslation.installed()
                statusKnown=true;problem=""
                if("ms" !in installed && !attemptedDefault&&!chatBusy){
                    attemptedDefault=true
                    owner.start(app,"translation:ms","Download"){LocalVoiceTranslation.download("ms");null}
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){statusKnown=false;problem="Language models unavailable"}
        }
    }
    AksaraGlobalSelector(listOf("Speech","Translation"),tab){tab=it}
    if(tab=="Speech"){
        val selected=OfflineSpeechModels.selectionRequested(app)
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                AksaraText("Android Speech",size=14f,weight=600)
                AksaraText(uiLabel("System Engine","Enjin sistem"),size=11f,color=AksaraSemanticColour.secondary)
            }
            if(selected)AksaraButton(if(available)uiLabel("Use","Guna") else uiLabel("Reset","Tetap semula"),{owner.start(app,"speech:system","Select"){OfflineSpeechModels.select(app,"")}},height=36.dp,enabled=owner.job==null&&!chatBusy)
            else AksaraText(uiStatusLabel(if(available)"Default" else "Unavailable"),size=11f,color=AksaraSemanticColour.status(if(available)"Default" else "Unavailable"))
        }
        speechRows.forEach{row->
            val c=row.candidate
            val size=if(c.bytes>=1000000000L)String.format(Locale.ROOT,"~%.1f GB",c.bytes/1000000000.0)else String.format(Locale.ROOT,"%.0f MB",c.bytes/1000000.0)
            val working=owner.workingId=="speech:"+c.id
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText(c.name,size=14f,weight=600)
                    AksaraText(size,size=11f,color=AksaraSemanticColour.secondary)
                    if(working&&owner.operation=="Download"){
                        val amount=progress
                        val label=if(owner.networkWaiting)uiStatusLabel("Waiting for Network") else if(amount!=null&&amount.second>0)uiStatusLabel("Downloading")+" · "+(amount.first*100/amount.second)+"%" else uiStatusLabel("Downloading")
                        AksaraText(label,size=11f,color=AksaraSemanticColour.status("Downloading"))
                    }
                }
                if(working&&owner.operation=="Download")AksaraButton(uiLabel("Cancel","Batal"),owner::cancel,Modifier.widthIn(min=84.dp),height=36.dp)
                else if(!row.available)AksaraText(uiStatusLabel(row.status),size=11f,color=AksaraSemanticColour.status(row.status))
                else if(row.selected)AksaraText(uiStatusLabel("Default"),size=11f,color=AksaraSemanticColour.status("Default"))
                else if(row.installed){
                    AksaraButton(uiLabel("Use","Guna"),{owner.start(app,"speech:"+c.id,"Select"){OfflineSpeechModels.select(app,c.id)}},height=36.dp,enabled=owner.job==null&&!chatBusy)
                    AksaraButton(uiLabel("Delete","Padam"),{owner.start(app,"speech:"+c.id,"Delete"){OfflineSpeechModels.remove(app,c.id)}},Modifier.widthIn(min=84.dp),contentColor=AksaraSemanticColour.error,height=36.dp,enabled=owner.job==null&&!chatBusy)
                }else AksaraButton(uiLabel("Download","Muat turun"),{owner.start(app,"speech:"+c.id,"Download"){OfflineSpeechModels.download(app,c.id,owner::report)}},Modifier.widthIn(min=84.dp),height=36.dp,enabled=owner.job==null&&!chatBusy)
            }
        }
        if(problem.isNotBlank())AksaraText(problem,size=11f,color=AksaraSemanticColour.error)
        if(owner.error.isNotBlank())AksaraText(owner.error,size=11f,color=AksaraSemanticColour.error)
        speechSettings()
    }else{
        LocalVoiceTranslation.languages.forEach{(code,name)->
            val ready=code=="en"||code in installed
            val working=owner.workingId=="translation:$code"
            Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText(name,size=14f,weight=600)
                    AksaraText(if(code=="en")uiLabel("Built-in","Terbina dalam") else if(code=="ms")uiStatusLabel("Default")+" · ~30 MB" else "~30 MB",size=11f,color=AksaraSemanticColour.secondary)
                }
                val label=when{working->if(owner.operation=="Delete")"Removing" else if(owner.networkWaiting)"Waiting for Network" else "Downloading";ready->"Installed";!statusKnown->"Checking";else->"Not installed"}
                if(label!="Not installed")AksaraText(uiStatusLabel(label),size=11f,color=AksaraSemanticColour.status(label))
                if(working&&owner.operation=="Download"){
                    AksaraButton(uiLabel("Stop waiting","Henti menunggu"),owner::cancel,Modifier.widthIn(min=84.dp),height=36.dp)
                }else if(statusKnown&&!working&&code!="en"&&(!ready||code!="ms")){
                    AksaraButton(if(ready)uiLabel("Delete","Padam") else uiLabel("Download","Muat turun"),{
                        if(owner.job==null&&!chatBusy){
                            owner.start(app,"translation:$code",if(ready)"Delete" else "Download"){
                                if(ready)LocalVoiceTranslation.remove(code)else LocalVoiceTranslation.download(code)
                                null
                            }
                        }
                    },Modifier.widthIn(min=84.dp),contentColor=if(ready)AksaraSemanticColour.error else AksaraColors.text,height=36.dp,enabled=owner.job==null&&!chatBusy)
                }
            }
        }
        if(problem.isNotBlank())AksaraText(problem,size=11f,color=AksaraSemanticColour.error)
        if(owner.error.isNotBlank())AksaraText(owner.error,size=11f,color=AksaraSemanticColour.error)
    }
}

/** Read-only offline recognition diagnostics; separate from system engine selection and ML Kit models. */
@Composable internal fun VoiceSpeechDiagnostics(chatBusy:Boolean){
    val app=LocalContext.current.applicationContext as Application
    var rows by remember{mutableStateOf<Map<String,String>>(emptyMap())}
    LaunchedEffect(chatBusy){
        if(!chatBusy){
            rows=emptyMap()
            rows=mapOf("en-US" to SpeechModelReadiness.query(app,"en-US"),"ms-MY" to SpeechModelReadiness.query(app,"ms-MY"))
        }
    }
    AksaraText(uiLabel("Android offline speech recognition","Pengecaman pertuturan luar talian Android"),size=14f,weight=600)
    for((code,label) in listOf("en-US" to uiLabel("English","Bahasa Inggeris"),"ms-MY" to uiLabel("Malay","Bahasa Melayu"))){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            AksaraText(label,Modifier.weight(1f),size=12f)
            AksaraText(uiStatusLabel(rows[code]?:if(chatBusy)"Unverified" else "Checking"),size=11f,color=AksaraSemanticColour.secondary)
        }
    }
    var whisper by remember { mutableStateOf<List<OfflineSpeechModels.Row>?>(null) }
    var translation by remember { mutableStateOf<Set<String>?>(null) }
    val owner=LocalModelOperationOwner
    LaunchedEffect(chatBusy,owner.job){
        whisper=null;translation=null
        if(!chatBusy&&owner.job==null){
            whisper=try{OfflineSpeechModels.rows(app)}catch(e:CancellationException){throw e}catch(_:Exception){null}
            translation=try{LocalVoiceTranslation.installed()}catch(e:CancellationException){throw e}catch(_:Exception){null}
        }
    }
    AksaraText(uiLabel("Speech Engine","Enjin pertuturan"),size=14f,weight=600)
    VoiceDiagnosticRow("Android Speech",if(OfflineSpeechModels.selectionRequested(app))"Not selected" else if(runCatching{SpeechRecognizer.isRecognitionAvailable(app)||SpeechRecognizer.isOnDeviceRecognitionAvailable(app)}.getOrDefault(false))"Default" else "Unavailable")
    VoiceDiagnosticRow(uiLabel("System Speech Fallback","Sandaran pertuturan sistem"),if(my.aksara.nativeapp.feature.voice.SpeechFallbackConsent.allowed(app))"On" else "Off")
    whisper?.forEach{row->VoiceDiagnosticRow(row.candidate.name,if(row.selected)"Selected" else row.status)}
    if(whisper==null)VoiceDiagnosticRow("Whisper","Unverified")
    AksaraText(uiLabel("Translation","Terjemahan"),size=14f,weight=600)
    LocalVoiceTranslation.languages.forEach{(code,name)->
        VoiceDiagnosticRow(name,when{code=="en"->"Installed";translation==null->"Unverified";code in translation.orEmpty()->"Installed";else->"Not installed"})
    }
}

@Composable private fun VoiceDiagnosticRow(label:String,status:String){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        AksaraText(label,Modifier.weight(1f),size=12f)
        AksaraText(uiStatusLabel(status),size=11f,color=AksaraSemanticColour.status(status))
    }
}
