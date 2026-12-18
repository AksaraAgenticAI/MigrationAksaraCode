package my.aksara.nativeapp.feature.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.compose.runtime.*
import java.io.File
import java.util.UUID

/** Private, explicit raw recording. It never runs concurrently with speech recognition.
 * Uncommitted clips are removed when the owning modal is disposed. */
internal class VoiceNoteRecorder(private val context:Context,private val maxDurationMs:Int=0){
    private var recorder:MediaRecorder?=null
    private var startedAt=0L
    private var accumulated=0L
    var phase by mutableStateOf("idle");private set
    var file by mutableStateOf<File?>(null);private set
    var error by mutableStateOf<String?>(null);private set
    val elapsedMs:Long get()=accumulated+if(phase=="recording")SystemClock.elapsedRealtime()-startedAt else 0L
    val level:Float get()=if(phase=="recording")runCatching{(recorder?.maxAmplitude?:0)/32767f}.getOrDefault(0f).coerceIn(0f,1f) else 0f
    fun start(){
        if(phase!="idle"||file!=null)return
        error=null
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){error="Microphone permission required";return}
        if(!VoiceCaptureOwner.lease.acquire(this)){error="Microphone is in use";return}
        val out=File(context.cacheDir,"voice-note-${UUID.randomUUID()}.m4a")
        try{
            val engine=MediaRecorder(context);recorder=engine
            engine.setAudioSource(MediaRecorder.AudioSource.MIC)
            engine.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            engine.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            engine.setAudioSamplingRate(44100)
            engine.setAudioEncodingBitRate(64000)
            // Voice Notes end on the user's action or a real recorder/storage error.
            // A bounded duration remains available to short offline speech capture.
            if(maxDurationMs>0)engine.setMaxDuration(maxDurationMs)
            engine.setOutputFile(out.absolutePath)
            file=out
            engine.setOnErrorListener{source,_,_->if(recorder===source){cancel();error="Recording failed"}}
            engine.setOnInfoListener{source,what,_->if(recorder===source&&(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED||what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED))finish()}
            engine.prepare();engine.start()
            accumulated=0L;startedAt=SystemClock.elapsedRealtime();phase="recording"
        }catch(e:Exception){cancel();out.delete();error="Could not start recording"}
    }
    fun pauseOrResume(){
        val engine=recorder?:return
        try{
            when(phase){
                "recording"->{engine.pause();accumulated+=SystemClock.elapsedRealtime()-startedAt;phase="paused"}
                "paused"->{engine.resume();startedAt=SystemClock.elapsedRealtime();phase="recording"}
            }
        }catch(e:Exception){cancel();error="Could not change recording state"}
    }
    fun finish(){
        val engine=recorder?:return
        val duration=elapsedMs
        recorder=null
        val success=runCatching{engine.stop()}.isSuccess
        runCatching{engine.release()}
        VoiceCaptureOwner.lease.release(this)
        phase="idle";accumulated=duration
        if(!success||file?.let{it.isFile&&it.length()>0}!=true){file?.delete();file=null;error="Recording too short or unavailable"}
    }
    fun cancel(){
        val engine=recorder;recorder=null
        engine?.let{runCatching{it.reset()};runCatching{it.release()}}
        VoiceCaptureOwner.lease.release(this)
        file?.delete();file=null;phase="idle";accumulated=0L
    }
}
