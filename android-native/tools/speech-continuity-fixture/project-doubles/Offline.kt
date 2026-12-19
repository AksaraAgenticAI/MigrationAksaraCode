package my.aksara.nativeapp.feature.voice
import android.app.Application
import android.content.Context
import java.io.File
class VoiceNoteRecorder(context:Context) {
 var phase="idle"; var level=0f; var file:File?=null; var error:String?=null
 fun start(){};fun cancel(){};fun finish(){}
}
object OfflineSpeechModels {
 suspend fun fallbackReady(app:Application)=false
 suspend fun transcribe(app:Application,file:File,language:String,fallbackModel:Boolean)=""
}
