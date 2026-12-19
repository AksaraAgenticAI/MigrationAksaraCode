package my.aksara.nativeapp.feature.voice
import android.content.Intent
class AndroidSpeechPcmInput{
 var ended=false;var closed=false
 lateinit var failure:(Boolean)->Unit
 fun configure(intent:Intent){intent.putExtra("fd",true)}
 fun start(onFailure:(Boolean)->Unit){failure=onFailure}
 fun finish(){ended=true}
 fun close(){finish();closed=true}
 companion object{
  val all=mutableListOf<AndroidSpeechPcmInput>()
  fun open()=AndroidSpeechPcmInput().also{all.add(it)}
 }
}
