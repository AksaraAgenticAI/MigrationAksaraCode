package my.aksara.nativeapp.feature.voice

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal object LocalVoiceTranslation {
    val languages=linkedMapOf("ms" to "Malay","en" to "English","ar" to "Arabic","zh" to "Chinese","ja" to "Japanese","ko" to "Korean","ta" to "Tamil","id" to "Indonesian","fr" to "French","de" to "German")
    private val modelLock=Mutex()
    private val manager get()=RemoteModelManager.getInstance()
    private fun model(code:String):TranslateRemoteModel{require(code in languages&&code!="en"&&code!="ms");return TranslateRemoteModel.Builder(code).build()}
    suspend fun installed():Set<String> = manager.getDownloadedModels(TranslateRemoteModel::class.java).awaitResult().map{it.language}.toSet()
    private suspend fun downloadLocked(code:String){withTimeout(180_000L){manager.download(model(code),DownloadConditions.Builder().build()).awaitResult()}}
    suspend fun download(code:String)=modelLock.withLock{downloadLocked(code)}
    suspend fun remove(code:String)=modelLock.withLock{require(code!="ms"&&code!="en");manager.deleteDownloadedModel(model(code)).awaitResult();Unit}
    fun isMalayPackaged(context:Context)=BundledMalayTranslation.isPackaged(context)
    suspend fun prepareMalay(context:Context){BundledMalayTranslation.prepare(context)}
    fun requiredDownloads(source:String,target:String)=setOf(source,target)-setOf("en","ms")
    suspend fun translate(context:Context,text:String,source:String,target:String,onDownloading:()->Unit):String=modelLock.withLock{
        require(source in languages&&target in languages&&source!=target)
        require(text.isNotBlank())
        when {
            source=="ms" -> {
                val english=BundledMalayTranslation.translate(context,text,"ms","en")
                if(target=="en")english else translateMlKit(english,"en",target,onDownloading)
            }
            target=="ms" -> {
                val english=if(source=="en")text else translateMlKit(text,source,"en",onDownloading)
                BundledMalayTranslation.translate(context,english,"en","ms")
            }
            else -> translateMlKit(text,source,target,onDownloading)
        }
    }
    private suspend fun translateMlKit(text:String,source:String,target:String,onDownloading:()->Unit):String{
        val client=Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
        return try{
            val required=setOf(source,target)
            // The existing global model owner provisions missing packs before capture.
            check(required.all{it in installed()||it=="en"}){"Download language packs in Voice Models"}
            // A downloaded pack is inventory evidence, not proof this Translator is ready.
            // Use the documented client readiness operation before translating.
            onDownloading()
            withTimeout(30_000L){client.downloadModelIfNeeded(DownloadConditions.Builder().build()).awaitResult()}
            withTimeout(30_000L){client.translate(text).awaitResult()}.also{check(it.isNotBlank())}
        }finally{client.close()}
    }
    private suspend fun <T> Task<T>.awaitResult():T=suspendCancellableCoroutine{continuation->
        addOnSuccessListener{if(continuation.isActive)continuation.resume(it)}
        addOnFailureListener{if(continuation.isActive)continuation.resumeWithException(it)}
        addOnCanceledListener{continuation.cancel()}
    }
}
