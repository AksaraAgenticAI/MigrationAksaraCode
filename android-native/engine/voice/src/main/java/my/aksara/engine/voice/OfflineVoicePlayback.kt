package my.aksara.engine.voice

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID

/** Only an installed offline Android voice, never a second cloud speech request.
 * Used only if ILMU TTS failed before emitting any audio for this answer. */
internal object OfflineVoicePlayback {
    suspend fun speak(context:Context,text:String,language:String,volume:Float,speed:Double,onSpeaking:(Boolean)->Unit):Boolean =
        withContext(Dispatchers.Main.immediate){
            val ready=CompletableDeferred<Int>()
            val tts=TextToSpeech(context.applicationContext){ready.complete(it)}
            try{
                if(withTimeoutOrNull(20_000){ready.await()}!=TextToSpeech.SUCCESS)return@withContext false
                val locale=when(language){"ms"->Locale.forLanguageTag("ms-MY");"en"->Locale.ENGLISH;"auto"->Locale.getDefault();else->Locale.forLanguageTag(language)}
                // Select a verified offline voice rather than the engine's network default.
                val voice=tts.voices?.filter{!it.isNetworkConnectionRequired&&it.locale.language==locale.language}
                    ?.maxByOrNull{it.quality}?:return@withContext false
                if(tts.setVoice(voice)!=TextToSpeech.SUCCESS)return@withContext false
                tts.setSpeechRate(speed.toFloat())
                tts.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                for(part in VoiceTtsText.parts(VoiceTtsText.live(text),TextToSpeech.getMaxSpeechInputLength().coerceAtMost(10_000))){
                    currentCoroutineContext().ensureActive()
                    val id=UUID.randomUUID().toString()
                    val done=CompletableDeferred<Boolean>()
                    tts.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                        override fun onStart(utteranceId:String?){if(utteranceId==id)onSpeaking(true)}
                        override fun onDone(utteranceId:String?){if(utteranceId==id)done.complete(true)}
                        @Deprecated("Android legacy TTS error callback")
                        override fun onError(utteranceId:String?){if(utteranceId==id)done.complete(false)}
                        override fun onError(utteranceId:String?,errorCode:Int){if(utteranceId==id)done.complete(false)}
                        override fun onStop(utteranceId:String?,interrupted:Boolean){if(utteranceId==id)done.complete(false)}
                    })
                    val params=Bundle().apply{putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,volume.coerceIn(0f,1f))}
                    if(tts.speak(part,TextToSpeech.QUEUE_FLUSH,params,id)!=TextToSpeech.SUCCESS||!done.await())
                        return@withContext false
                }
                true
            }finally{
                onSpeaking(false)
                runCatching{tts.stop();tts.shutdown()}
            }
        }
}
