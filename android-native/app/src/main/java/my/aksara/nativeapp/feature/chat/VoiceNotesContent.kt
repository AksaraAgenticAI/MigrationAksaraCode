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

@Composable internal fun VoiceNotesContent(speech:AksaraSpeechInput,listen:MessageListenEngine,onUseTranscript:(String)->Unit,showHistory:Boolean,onHistory:(Boolean)->Unit){
    val context=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val scope=rememberCoroutineScope()
    val recorder=remember(context){VoiceNoteRecorder(context)}
    val store=remember(context){VoiceNoteStore(context)}
    var transcript by remember{mutableStateOf("")}
    var history by remember{mutableStateOf<List<SavedVoiceNote>>(emptyList())}
    var pending by remember{mutableStateOf<String?>(null)}
    var status by remember{mutableStateOf<String?>(null)}
    var saving by remember{mutableStateOf(false)}
    var transcriptionJob by remember{mutableStateOf<Job?>(null)}
    var preparingAudio by remember{mutableStateOf(false)}
    var pendingAudio by remember{mutableStateOf<java.io.File?>(null)}
    var transcriptionEpoch by remember{mutableLongStateOf(0L)}
    var autoTranscribedPath by remember{mutableStateOf<String?>(null)}
    var elapsed by remember{mutableLongStateOf(0L)}
    var level by remember{mutableFloatStateOf(0f)}
    val samples=remember{mutableStateListOf<Float>()}
    var confirmDiscard by remember{mutableStateOf(false)}
    var playbackPosition by remember{mutableLongStateOf(0L)}
    var playbackDuration by remember{mutableLongStateOf(0L)}
    val idle=recorder.phase=="idle"&&speech.owner==null&&!saving&&transcriptionJob==null&&pendingAudio==null
    fun stopAll(){pending=null;pendingAudio=null;transcriptionEpoch++;preparingAudio=false;transcriptionJob?.cancel();transcriptionJob=null;recorder.cancel();speech.cancel();listen.stop()}
    fun transcribeFile(file:java.io.File){
        val app=context.applicationContext as android.app.Application
        if(OfflineSpeechModels.selectionRequested(app)){
            listen.stop();val generation=++transcriptionEpoch
            transcriptionJob=scope.launch{
                status="Transcribing offline"
                try{
                    val result=OfflineSpeechModels.transcribe(app,file,onPreparing={active->
                        if(generation==transcriptionEpoch)preparingAudio=active
                    },onProgress={done,total->
                        if(generation==transcriptionEpoch)status="Transcribing offline · $done/$total"
                    })
                    if(generation==transcriptionEpoch){transcript=result;onHistory(false);status="Transcribed offline"}
                }catch(e:CancellationException){throw e}
                catch(e:Exception){if(generation==transcriptionEpoch)status=e.message?.take(120)?:"Offline transcription unavailable; audio retained"}
                finally{if(generation==transcriptionEpoch){preparingAudio=false;transcriptionJob=null}}
            }
            return
        }
        if(!VoiceFileTranscription.eligible(file)){status="Cloud transcription unavailable or file exceeds 3.6 MB";return}
        listen.stop();pendingAudio=file
    }
    fun confirmTranscription(){
        val file=pendingAudio?:return
        pendingAudio=null
        val generation=++transcriptionEpoch
        transcriptionJob=scope.launch{
            status="Transcribing with Groq"
            try{
                val result=VoiceFileTranscription.transcribe(file,consented=true)
                if(generation==transcriptionEpoch){transcript=result;onHistory(false);status="Transcribed by Groq"}
            }catch(e:TimeoutCancellationException){if(generation==transcriptionEpoch)status="Transcription timed out"}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==transcriptionEpoch)status="Transcription unavailable; audio retained"}
            finally{if(generation==transcriptionEpoch){preparingAudio=false;transcriptionJob=null}}
        }
    }
    fun begin(mode:String){
        if(recorder.phase!="idle"||speech.owner!=null||saving)return
        if(!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))return
        listen.stop();status=null
        if(mode=="record"){samples.clear();elapsed=0L;recorder.start()}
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
    fun useTranscript(text:String){
        if(!idle||transcript.isBlank())return
        val audio=recorder.file
        if(audio==null){onUseTranscript(text);return}
        listen.stop();saving=true
        val capturedTranscript=transcript
        scope.launch{
            try{
                withContext(Dispatchers.IO){store.save(capturedTranscript,audio)}
                recorder.cancel();samples.clear();elapsed=0L;saving=false
                onUseTranscript(text)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){status="Could not save note; audio retained"}
            finally{saving=false}
        }
    }
    RegisterWorkspaceCancellation("Voice Notes",recorder.phase!="idle"||speech.owner=="notes"||transcriptionJob!=null,::stopAll)
    val islandActive=recorder.phase!="idle"||speech.owner=="notes"||transcriptionJob!=null
    val islandPhase=when{pending!=null->"permission";transcriptionJob!=null&&preparingAudio->"preparing";transcriptionJob!=null->"transcribing";islandActive->"running";else->"idle"}
    LaunchedEffect(islandPhase){NativeRuntimeBus.publish("voice.notes",islandPhase)}
    DisposableEffect(Unit){onDispose{NativeRuntimeBus.publish("voice.notes","idle")}}
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP)stopAll()}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer);stopAll()}
    }
    LaunchedEffect(recorder.phase,recorder.file){
        val file=recorder.file
        if(recorder.phase=="idle"&&file!=null&&file.isFile&&file.length()>0&&autoTranscribedPath!=file.absolutePath){
            autoTranscribedPath=file.absolutePath
            // Local transcription runs immediately when selected. Otherwise present
            // the per-file Groq consent; never upload merely because recording ended.
            if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)&&transcript.isBlank()&&transcriptionJob==null)transcribeFile(file)
        }
    }
    LaunchedEffect(recorder.phase){
        while(true){
            elapsed=recorder.elapsedMs;level=recorder.level
            if(recorder.phase!="recording")break
            if(samples.size<6000)samples.add(level)
            delay(100L)
        }
    }
    LaunchedEffect(listen.activeId,listen.filePlaybackReady){
        playbackPosition=0L;playbackDuration=0L
        while(listen.activeId=="note-draft"&&listen.filePlaybackReady){
            playbackPosition=listen.filePositionMs("note-draft")?:0L
            playbackDuration=listen.fileDurationMs("note-draft")?:0L
            delay(100L)
        }
    }
    if(pendingAudio!=null){
        AksaraText(uiLabel("Send this audio file to the Aksara gateway and Groq for transcription? The file leaves your device. No chat history or memory is included.","Hantar fail audio ini kepada gateway Aksara dan Groq untuk transkripsi? Fail akan meninggalkan peranti. Sejarah chat dan memori tidak disertakan."),size=13f)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraButton(uiLabel("Cancel","Batal"),{pendingAudio=null},Modifier.weight(1f),height=40.dp)
            AksaraButton(uiLabel("Allow & Transcribe","Benarkan & transkripsi"),::confirmTranscription,Modifier.weight(1f),height=40.dp)
        }
    }
    if(showHistory){
        if(history.isEmpty())AksaraText(uiLabel("No saved notes","Tiada nota disimpan"),Modifier.fillMaxWidth(),size=12f,color=AksaraSemanticColour.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        history.forEach{note->
            Column(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                AksaraText(DateFormat.getDateTimeInstance().format(Date(note.createdAt)),size=12f,weight=550)
                if(note.transcript.isNotBlank())AksaraText(note.transcript,size=12f,maxLines=4)
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    if(note.hasAudio)AksaraButton(if(listen.activeId==note.id)uiLabel("Stop","Henti") else uiLabel("Play","Mainkan"),{store.audio(note)?.let{listen.toggleFile(note.id,it)}},height=36.dp)
                    if(note.hasAudio)AksaraButton(uiLabel("Transcribe","Transkripsi"),{store.audio(note)?.let(::transcribeFile)},height=36.dp)
                    }
                    Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    if(note.transcript.isNotBlank())AksaraButton(uiLabel("Use","Guna"),{listen.stop();transcript=note.transcript;onHistory(false)},height=36.dp)
                    AksaraButton(uiLabel("Delete","Padam"),{listen.stop();scope.launch{withContext(Dispatchers.IO){store.delete(note)};refresh()}},height=36.dp)
                    }
                }
            }
        }
        return
    }
    val notePlaying=listen.activeId=="note-draft"
    val displayTime=if(notePlaying)playbackPosition else elapsed
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
        AksaraText(String.format(java.util.Locale.US,"%02d:%02d",displayTime/60000,(displayTime/1000)%60),size=30f,weight=600,tabularNums=true)
        Box(Modifier.align(Alignment.CenterEnd)){
            AudioControl("history",uiLabel("History","Sejarah"),{listen.stop();refresh();onHistory(true)},enabled=idle)
        }
    }
    VoiceInputWaveform(Modifier.fillMaxWidth().height(32.dp),
        if(speech.owner=="notes")speech.level else level,
        if(speech.owner=="notes")emptyList() else if(recorder.phase=="recording")samples.takeLast(32) else samples.toList(),
        if(notePlaying&&playbackDuration>0)(playbackPosition.toFloat()/playbackDuration).coerceIn(0f,1f) else null)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically){
        when {
            recorder.phase!="idle"->{
                AudioControl(if(recorder.phase=="paused")"mic" else "audio-pause",
                    if(recorder.phase=="paused")uiLabel("Resume","Sambung") else uiLabel("Pause","Jeda"),recorder::pauseOrResume)
                AudioControl("stop",uiLabel("Stop recording","Henti rakaman"),recorder::finish,tint=AksaraSemanticColour.error,diameter=52.dp,emphasized=true)
            }
            speech.owner=="notes"->AudioControl("audio-confirm",uiLabel("Done","Selesai"),speech::finish,enabled=!speech.stopping,diameter=52.dp,emphasized=true)
            recorder.file!=null->{
                AudioControl("stop",uiLabel("Stop playback","Henti audio"),listen::stop,enabled=notePlaying&&!saving)
                AudioControl(if(notePlaying&&!listen.filePlaybackPaused)"audio-pause" else "audio-play",
                    if(notePlaying&&!listen.filePlaybackPaused)uiLabel("Pause","Jeda") else uiLabel("Play","Mainkan"),{
                        if(notePlaying)listen.pauseOrResumeFile("note-draft") else recorder.file?.let{listen.toggleFile("note-draft",it)}
                    },enabled=idle&&(!notePlaying||listen.filePlaybackReady),diameter=52.dp,emphasized=true)
                AudioControl("trash",uiLabel("Discard audio","Buang audio"),{confirmDiscard=true},enabled=idle,tint=AksaraSemanticColour.error)
            }
            else->AudioControl("mic",uiLabel("Record","Rakam"),{request("record")},enabled=idle,tint=AksaraSemanticColour.error,diameter=52.dp,emphasized=true)
        }
    }
    if(confirmDiscard&&recorder.file!=null&&recorder.phase=="idle"){
        AksaraText(uiLabel("Discard this recording?","Buang rakaman ini?"),size=12f)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraButton(uiLabel("Cancel","Batal"),{confirmDiscard=false},Modifier.weight(1f),height=36.dp)
            AksaraButton(uiLabel("Discard","Buang"),{listen.stop();recorder.cancel();samples.clear();elapsed=0L;confirmDiscard=false},Modifier.weight(1f),height=36.dp,contentColor=AksaraSemanticColour.error)
        }
    }
    if(recorder.file!=null&&recorder.phase=="idle"&&pendingAudio==null&&transcriptionJob==null&&transcript.isBlank())AksaraButton(uiLabel("Transcribe audio","Transkripsi audio"),{recorder.file?.let(::transcribeFile)},Modifier.fillMaxWidth(),height=36.dp,enabled=idle)
    BasicTextField(transcript,{transcript=it.take(20000)},Modifier.fillMaxWidth().heightIn(min=56.dp,max=112.dp),textStyle=AksaraTypography.style(13f,color=AksaraSemanticColour.primary),enabled=idle)
    if(recorder.file==null&&recorder.phase=="idle")AksaraButton(uiLabel("Dictate transcript","Dikte transkrip"),{request("dictate")},Modifier.fillMaxWidth(),height=36.dp,enabled=idle)
    if(speech.partial.isNotBlank())AksaraText(speech.partial,size=12f,color=AksaraSemanticColour.secondary)
    val failure=recorder.error?:speech.error?:listen.error
    (failure?:status)?.let{AksaraText(uiStatusLabel(it),Modifier.fillMaxWidth(),size=11f,color=if(failure!=null||it.contains("unavailable",true)||it.contains("failed",true)||it.contains("denied",true)||it.contains("timed out",true)||it.startsWith("Could not"))AksaraSemanticColour.error else AksaraSemanticColour.status(it),textAlign=androidx.compose.ui.text.style.TextAlign.Center)}
    if(transcriptionJob!=null) AksaraButton(uiLabel("Cancel","Batal"),{transcriptionEpoch++;preparingAudio=false;transcriptionJob?.cancel();transcriptionJob=null;status="Cancelled"},Modifier.fillMaxWidth(),height=36.dp)
    SpeechRecoveryControl(speech,"notes")
    if(recorder.phase=="idle"&&(transcript.isNotBlank()||recorder.file!=null))Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
    AksaraButton(uiLabel("Save","Simpan"),{
        val audio=recorder.file
        val text=transcript
        listen.stop();saving=true
        scope.launch{
            try{
                withContext(Dispatchers.IO){store.save(text,audio)}
                recorder.cancel();samples.clear();elapsed=0L;transcript="";status="Saved"
            }catch(e:CancellationException){throw e}
            catch(e:Exception){status="Could not save note"}
            finally{saving=false}
        }
    },Modifier.weight(1f),height=40.dp,enabled=idle)
    if(transcript.isNotBlank())AksaraButton(uiLabel("Send to Chat","Hantar ke Chat"),{useTranscript(transcript)},Modifier.weight(1f),height=40.dp,enabled=idle)
    }
    if(transcript.isNotBlank()&&recorder.phase=="idle")Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        if(transcript.isNotBlank())AksaraButton(uiLabel("Summary","Ringkasan"),{useTranscript("Ringkaskan nota berikut:\n\n"+transcript)},Modifier.weight(1f),height=36.dp,enabled=idle&&transcript.isNotBlank())
        if(transcript.isNotBlank())AksaraButton(uiLabel("Key Points","Isi penting"),{useTranscript("Senaraikan isi penting nota berikut:\n\n"+transcript)},Modifier.weight(1f),height=36.dp,enabled=idle&&transcript.isNotBlank())
    }
}
