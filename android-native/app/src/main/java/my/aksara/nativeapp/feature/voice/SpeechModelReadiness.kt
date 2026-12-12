package my.aksara.nativeapp.feature.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.*
import java.util.Locale

/** Read-only Android speech support, separate from ML Kit translation assets.
 * Querying this status never starts recording or requests a model download. */
internal object SpeechModelReadiness {
    fun matches(requested:String,reported:String):Boolean {
        fun tag(s:String)=s.trim().replace('_','-').lowercase(Locale.ROOT)
        val a=tag(requested);val b=tag(reported)
        return a.isNotBlank()&&b.isNotBlank()&&(a==b||(!b.contains('-')&&a.substringBefore('-')==b)||(!a.contains('-')&&b.substringBefore('-')==a))
    }
    fun status(language:String,installed:List<String>,pending:List<String>,supported:List<String>):String=when{
        installed.any{matches(language,it)}->"Installed"
        pending.any{matches(language,it)}->"Download pending"
        supported.any{matches(language,it)}->"Not installed"
        else->"Unverified"
    }
    fun mixedLanguages(installed:List<String>):Boolean = listOf("ms-MY","en-US").all{language->installed.any{matches(language,it)}}
    fun intent(language:String)=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
    suspend fun query(context:Context,language:String):String=withContext(Dispatchers.Main.immediate){
        if(Build.VERSION.SDK_INT<33)return@withContext "Unverified"
        if(!runCatching{SpeechRecognizer.isOnDeviceRecognitionAvailable(context)}.getOrDefault(false))return@withContext "Unavailable"
        val recognizer=runCatching{SpeechRecognizer.createOnDeviceSpeechRecognizer(context)}.getOrNull()?:return@withContext "Unavailable"
        try{
            val result=CompletableDeferred<String>()
            recognizer.checkRecognitionSupport(intent(language),context.mainExecutor,object:RecognitionSupportCallback{
                override fun onSupportResult(support:RecognitionSupport){
                    result.complete(status(language,support.installedOnDeviceLanguages,support.pendingOnDeviceLanguages,support.supportedOnDeviceLanguages))
                }
                override fun onError(error:Int){result.complete("Unverified")}
            })
            withTimeoutOrNull(2000L){result.await()}?:"Unverified"
        }catch(e:CancellationException){throw e}
        catch(_:Exception){"Unverified"}
        finally{runCatching{recognizer.destroy()}}
    }
}
