package android.speech
import android.os.Bundle
import android.content.Intent
import android.content.Context
import java.util.concurrent.Executor
interface RecognitionListener {
 fun onReadyForSpeech(params:Bundle?)
 fun onBeginningOfSpeech()
 fun onRmsChanged(rmsdB:Float)
 fun onBufferReceived(buffer:ByteArray?)
 fun onEndOfSpeech()
 fun onPartialResults(results:Bundle?)
 fun onSegmentResults(results:Bundle)
 fun onEndOfSegmentedSession()
 fun onResults(results:Bundle?)
 fun onError(code:Int)
 fun onEvent(eventType:Int,params:Bundle?)
}
class RecognitionSupport{
 val installedOnDeviceLanguages=listOf("ms-MY","en-US")
 val pendingOnDeviceLanguages=emptyList<String>()
 val supportedOnDeviceLanguages=installedOnDeviceLanguages
}
interface RecognitionSupportCallback{
 fun onSupportResult(support:RecognitionSupport)
 fun onError(error:Int)
}
object RecognizerIntent {
 const val ACTION_RECOGNIZE_SPEECH="listen"
 const val EXTRA_LANGUAGE_MODEL="model"
 const val LANGUAGE_MODEL_FREE_FORM="free"
 const val EXTRA_LANGUAGE="language"
 const val EXTRA_PARTIAL_RESULTS="partial"
 const val EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS="silence"
 const val EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS="maybe_silence"
 const val EXTRA_PREFER_OFFLINE="offline"
 const val EXTRA_MAX_RESULTS="max"
 const val EXTRA_SEGMENTED_SESSION="segmented"
 const val EXTRA_ENABLE_LANGUAGE_SWITCH="switch"
 const val LANGUAGE_SWITCH_BALANCED="balanced"
 const val EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES="languages"
}
class SpeechRecognizer{
 lateinit var callback:RecognitionListener
 fun setRecognitionListener(v:RecognitionListener){callback=v}
 fun startListening(i:Intent){starts.add(Triple(this,i,callback));callback.onReadyForSpeech(null)}
 fun stopListening(){stopCalls++}
 fun cancel(){}
 fun destroy(){destroys++}
 fun triggerModelDownload(i:Intent){}
 fun checkRecognitionSupport(i:Intent,e:Executor,c:RecognitionSupportCallback){e.execute{c.onSupportResult(RecognitionSupport())}}
 companion object{
  val starts=mutableListOf<Triple<SpeechRecognizer,Intent,RecognitionListener>>()
  var stopCalls=0
  var destroys=0
  fun reset(){starts.clear();stopCalls=0;destroys=0}
  fun createSpeechRecognizer(context:Context)=SpeechRecognizer()
  fun createOnDeviceSpeechRecognizer(context:Context)=SpeechRecognizer()
  fun isRecognitionAvailable(context:Context)=true
  fun isOnDeviceRecognitionAvailable(context:Context)=true
  const val RESULTS_RECOGNITION="results"
  const val ERROR_NETWORK_TIMEOUT=1
  const val ERROR_NETWORK=2
  const val ERROR_AUDIO=3
  const val ERROR_SERVER=4
  const val ERROR_CLIENT=5
  const val ERROR_SPEECH_TIMEOUT=6
  const val ERROR_NO_MATCH=7
  const val ERROR_RECOGNIZER_BUSY=8
  const val ERROR_INSUFFICIENT_PERMISSIONS=9
  const val ERROR_SERVER_DISCONNECTED=11
  const val ERROR_LANGUAGE_NOT_SUPPORTED=12
  const val ERROR_LANGUAGE_UNAVAILABLE=13
 }
}
