package my.aksara.nativeapp.feature.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import android.app.Application

/** One screen-scoped owner of explicitly started on-device speech recognition.
 * No raw recording is retained or uploaded. Never silently switch to network recognition. */
internal class AksaraSpeechInput(private val context:Context){
    private val handler=Handler(Looper.getMainLooper())
    private var recognizer:SpeechRecognizer?=null
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var offlineRecorder:VoiceNoteRecorder?=null
    private var offlineMonitor:Job?=null
    private var offlineJob:Job?=null
    private var offlineLanguage="ms"
    private var generation=0L
    private var result:((String)->Unit)?=null
    private var timeout:Runnable?=null
    var owner by mutableStateOf<String?>(null);private set
    var partial by mutableStateOf("");private set
    var level by mutableFloatStateOf(0f);private set
    var stopping by mutableStateOf(false);private set
    var error by mutableStateOf<String?>(null);private set

    fun start(purpose:String,language:String="ms-MY",onResult:(String)->Unit):Boolean{
        if(owner!=null)return false
        error=null
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            error="Microphone permission required";return false
        }
        val app=context.applicationContext as Application
        if(OfflineSpeechModels.selectionRequested(app))return startOffline(app,purpose,language,onResult)
        if(!runCatching{SpeechRecognizer.isOnDeviceRecognitionAvailable(context)}.getOrDefault(false)){
            error="On-device speech recognition is unavailable on this device";return false
        }
        if(!VoiceCaptureOwner.lease.acquire(this)){error="Microphone is in use";return false}
        val token=++generation
        owner=purpose;partial="";level=0f;stopping=false;result=onResult
        try{
            val engine=SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer=engine
            engine.setRecognitionListener(object:RecognitionListener{
                private fun current()=generation==token&&owner==purpose
                override fun onReadyForSpeech(params:Bundle?){}
                override fun onBeginningOfSpeech(){}
                override fun onRmsChanged(rmsdB:Float){if(current())level=if(rmsdB.isFinite())((rmsdB+2f)/12f).coerceIn(0f,1f)else 0f}
                override fun onBufferReceived(buffer:ByteArray?){}
                override fun onEndOfSpeech(){if(current()){level=0f;stopping=true;armTimeout(token,8000L)}}
                override fun onPartialResults(results:Bundle?){if(current())partial=best(results)}
                override fun onResults(results:Bundle?){if(current()){
                    val text=best(results).trim().take(20000)
                    val callback=result
                    release()
                    if(text.isNotBlank())callback?.invoke(text) else error="No speech recognized"
                }}
                override fun onError(code:Int){if(current()){
                    release()
                    error=when(code){
                        SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT->"No speech recognized"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS->"Microphone permission required"
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE->"On-device language model unavailable"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY->"Speech recognizer busy"
                        else->"Speech recognition failed ($code)"
                    }
                }}
                override fun onEvent(eventType:Int,params:Bundle?){}
            })
            engine.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1))
            armTimeout(token,60_000L)
            return true
        }catch(e:Exception){release();error="Speech recognizer unavailable";return false}
    }
    private fun startOffline(app:Application,purpose:String,language:String,onResult:(String)->Unit):Boolean{
        val recorder=VoiceNoteRecorder(context,maxDurationMs=55_000)
        recorder.start()
        if(recorder.phase!="recording"){error=recorder.error?:"Could not start offline capture";recorder.cancel();return false}
        val token=++generation
        offlineRecorder=recorder;offlineLanguage=language.substringBefore('-')
        owner=purpose;partial="";level=0f;stopping=false;result=onResult
        offlineMonitor=scope.launch{
            while(generation==token&&owner==purpose&&!stopping){
                level=recorder.level
                if(recorder.phase=="idle"){finishOffline(app);break}
                if(recorder.elapsedMs>=54_000L){finishOffline(app);break}
                delay(100L)
            }
        }
        armTimeout(token,60_000L)
        return true
    }
    private fun finishOffline(app:Application){
        val recorder=offlineRecorder?:return
        if(stopping)return
        stopping=true;level=0f
        offlineMonitor?.cancel();offlineMonitor=null
        recorder.finish()
        val file=recorder.file
        if(file==null){val reason=recorder.error?:"No speech recorded";release();error=reason;return}
        val token=generation
        armTimeout(token,150_000L)
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{
                val text=OfflineSpeechModels.transcribe(app,file,offlineLanguage)
                if(generation==token){val callback=result;offlineJob=null;release();callback?.invoke(text)}
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(generation==token){offlineJob=null;release();error="Offline speech recognition failed; select Android Speech to retry"}}
        }
        offlineJob=job;job.start()
    }
    private fun best(bundle:Bundle?):String=bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    private fun armTimeout(token:Long,delay:Long){
        timeout?.let(handler::removeCallbacks)
        val task=Runnable{if(generation==token&&owner!=null){release();error="Speech recognition timed out"}}
        timeout=task;handler.postDelayed(task,delay)
    }
    fun finish(){
        if(owner==null)return
        if(offlineRecorder!=null){finishOffline(context.applicationContext as Application);return}
        stopping=true;level=0f
        armTimeout(generation,8000L)
        runCatching{recognizer?.stopListening()}.onFailure{release();error="Could not finish recognition"}
    }
    fun cancel(){release();error=null}
    private fun release(){
        generation++
        timeout?.let(handler::removeCallbacks);timeout=null
        offlineMonitor?.cancel();offlineMonitor=null
        offlineJob?.cancel();offlineJob=null
        offlineRecorder?.cancel();offlineRecorder=null
        val engine=recognizer;recognizer=null
        owner=null;partial="";level=0f;stopping=false;result=null
        engine?.let{runCatching{it.cancel()};runCatching{it.destroy()}}
        VoiceCaptureOwner.lease.release(this)
    }
}
