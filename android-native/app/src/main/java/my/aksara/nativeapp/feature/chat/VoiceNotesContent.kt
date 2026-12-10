package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.voice.*
import java.text.DateFormat
import java.util.Date

@Composable internal fun VoiceNotesContent(speech:AksaraSpeechInput,listen:MessageListenEngine,onUseTranscript:(String)->Unit){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scope=rememberCoroutineScope()
    val recorder=remember(context){VoiceNoteRecorder(context)}
    val store=remember(context){VoiceNoteStore(context)}
    var transcript by remember{mutableStateOf("")}
    var history by remember{mutableStateOf<List<SavedVoiceNote>>(emptyList())}
    var showHistory by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf<String?>(null)}
    var status by remember{mutableStateOf<String?>(null)}
    var saving by remember{mutableStateOf(false)}
    var elapsed by remember{mutableLongStateOf(0L)}
    var level by remember{mutableFloatStateOf(0f)}
    val idle=recorder.phase=="idle"&&speech.owner==null&&!saving
    fun stopAll(){pending=null;recorder.cancel();speech.cancel();listen.stop()}
    fun begin(mode:String){
        if(recorder.phase!="idle"||speech.owner!=null||saving)return
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        listen.stop();status=null
        if(mode=="record")recorder.start()
        else speech.start("notes"){text->transcript=listOf(transcript.trimEnd(),text).filter{it.isNotBlank()}.joinToString("\n").take(20000)}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        val mode=pending;pending=null
        if(granted&&mode!=null)begin(mode) else status="Microphone permission denied"
    }
    fun request(mode:String){
        if(!idle)return
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)begin(mode)
        else{pending=mode;permission.launch(Manifest.permission.RECORD_AUDIO)}
    }
    fun refresh(){scope.launch{history=withContext(Dispatchers.IO){store.list()}}}
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)stopAll()}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);stopAll()}
    }
    LaunchedEffect(recorder.phase){
        while(true){elapsed=recorder.elapsedMs;level=recorder.level;if(recorder.phase!="recording")break;delay(100L)}
    }
    if(showHistory){
        AksaraButton("Back to Note",{listen.stop();showHistory=false},height=36.dp)
        if(history.isEmpty())AksaraText("No saved notes",size=12f,color=AksaraSemanticColour.secondary)
        history.forEach{note->
            Column(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                AksaraText(DateFormat.getDateTimeInstance().format(Date(note.createdAt)),size=12f,weight=550)
                if(note.transcript.isNotBlank())AksaraText(note.transcript,size=12f,maxLines=4)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    if(note.hasAudio)AksaraButton(if(listen.activeId==note.id)"Stop" else "Play",{store.audio(note)?.let{listen.toggleFile(note.id,it)}},height=36.dp)
                    if(note.transcript.isNotBlank())AksaraButton("Use",{listen.stop();transcript=note.transcript;showHistory=false},height=36.dp)
                    AksaraButton("Delete",{listen.stop();scope.launch{withContext(Dispatchers.IO){store.delete(note)};refresh()}},height=36.dp)
                }
            }
        }
        return
    }
    AksaraText(String.format(java.util.Locale.US,"%02d:%02d",elapsed/60000,(elapsed/1000)%60),size=30f,weight=600,tabularNums=true)
    VoiceInputWaveform(Modifier.fillMaxWidth().height(24.dp),if(speech.owner=="notes")speech.level else level)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton("Record",{request("record")},Modifier.weight(1f),height=40.dp,enabled=idle&&recorder.file==null)
        AksaraButton(if(recorder.phase=="paused")"Resume" else "Pause",recorder::pauseOrResume,Modifier.weight(1f),height=40.dp,enabled=recorder.phase!="idle")
        AksaraButton("Stop",{if(recorder.phase!="idle")recorder.finish()else speech.finish()},Modifier.weight(1f),height=40.dp,enabled=recorder.phase!="idle"||speech.owner=="notes"&&!speech.stopping)
    }
    if(recorder.file!=null&&recorder.phase=="idle"){
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            AksaraButton(if(listen.activeId=="note-draft")"Stop" else "Play",{recorder.file?.let{listen.toggleFile("note-draft",it)}},height=36.dp,enabled=speech.owner==null&&!saving)
            AksaraButton("Discard audio",{listen.stop();recorder.cancel()},height=36.dp,enabled=!saving)
        }
    }
    AksaraText("Transcript",size=14f,weight=550)
    BasicTextField(transcript,{transcript=it.take(20000)},Modifier.fillMaxWidth().heightIn(min=56.dp),textStyle=AksaraTypography.style(13f,color=AksaraSemanticColour.primary),enabled=!saving)
    AksaraButton("Dictate transcript",{request("dictate")},Modifier.fillMaxWidth(),height=36.dp,enabled=idle)
    if(speech.partial.isNotBlank())AksaraText(speech.partial,size=12f,color=AksaraSemanticColour.secondary)
    (status?:recorder.error?:speech.error?:listen.error)?.let{AksaraText(it,size=11f,color=AksaraSemanticColour.secondary)}
    AksaraButton("Save",{
        val audio=recorder.file
        val text=transcript
        listen.stop();saving=true
        scope.launch{
            try{
                withContext(Dispatchers.IO){store.save(text,audio)}
                recorder.cancel();transcript="";status="Saved"
            }catch(e:CancellationException){throw e}
            catch(e:Exception){status="Could not save note"}
            finally{saving=false}
        }
    },Modifier.fillMaxWidth(),height=40.dp,enabled=idle&&(transcript.isNotBlank()||recorder.file!=null))
    AksaraButton("Send to Chat",{onUseTranscript(transcript)},Modifier.fillMaxWidth(),height=40.dp,enabled=idle&&transcript.isNotBlank())
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        AksaraButton("Summary",{onUseTranscript("Ringkaskan nota berikut:\n\n"+transcript)},Modifier.weight(1f),height=36.dp,enabled=idle&&transcript.isNotBlank())
        AksaraButton("Key Points",{onUseTranscript("Senaraikan isi penting nota berikut:\n\n"+transcript)},Modifier.weight(1f),height=36.dp,enabled=idle&&transcript.isNotBlank())
        AksaraButton("History",{listen.stop();refresh();showHistory=true},Modifier.weight(1f),height=36.dp,enabled=idle)
    }
}
