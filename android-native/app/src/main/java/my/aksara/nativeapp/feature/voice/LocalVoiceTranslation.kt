package my.aksara.nativeapp.feature.voice

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal object LocalVoiceTranslation {
    suspend fun translate(text:String,source:String,target:String,onDownloading:()->Unit):String{
        require(source in setOf("ms","en")&&target in setOf("ms","en")&&source!=target)
        require(text.isNotBlank()&&text.length<=20000)
        val client=Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        try{
            onDownloading()
            withTimeout(120_000L){client.downloadModelIfNeeded(DownloadConditions.Builder().requireWifi().build()).awaitResult()}
            return withTimeout(30_000L){client.translate(text).awaitResult()}.also{check(it.isNotBlank())}
        }finally{client.close()}
    }
    private suspend fun <T> Task<T>.awaitResult():T=suspendCancellableCoroutine{continuation->
        addOnSuccessListener{if(continuation.isActive)continuation.resume(it)}
        addOnFailureListener{if(continuation.isActive)continuation.resumeWithException(it)}
        addOnCanceledListener{continuation.cancel()}
    }
}
