package my.aksara.nativeapp.feature.chat

import android.app.Application
import android.os.Build
import my.aksara.engine.localinference.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Optional build only. The selected descriptor is supplied by an explicitly
 * approved import/activation operation; no implicit model discovery or downloads. */
internal object LocalChatRuntime {
    private val owner = Mutex()
    private fun approvedCatalog(snapshot:LocalModelCatalogSnapshot)=LocalModelCatalog(
        if(!snapshot.approved)emptyList() else snapshot.candidates.map{
            LocalModelManifest(it.id,it.revision,it.url,it.license,it.sha256,it.bytes,it.contextTokens)
        })
    private fun manager(app:Application,snapshot:LocalModelCatalogSnapshot)=
        LocalModelManager(AndroidLocalInference.privateModelRoot(app),approvedCatalog(snapshot))
    private suspend fun manager(app:Application)=manager(app,LocalModelUiCatalog.read(app))
    private fun outcome(result:LocalInferenceResult<*>):String?=when(result){
        is LocalInferenceResult.Success -> null
        is LocalInferenceResult.Failure -> result.message ?: result.code.name
    }

    suspend fun models(app:Application):List<LocalModelUiRow> = owner.withLock {
        val snapshot=LocalModelUiCatalog.read(app)
        if(!snapshot.approved)return@withLock snapshot.candidates.map{LocalModelUiRow(it)}
        val rows=manager(app,snapshot).states().associateBy{it.manifest.modelId}
        snapshot.candidates.map{
            val state=rows[it.id]
            LocalModelUiRow(it,state?.installed==true,state?.selected==true,available=true,status="")
        }
    }

    suspend fun download(app:Application,modelId:String,onProgress:(Long,Long)->Unit):String?=owner.withLock {
        outcome(manager(app).download(modelId,onProgress))
    }
    suspend fun activate(app:Application,modelId:String):String?=owner.withLock {
        outcome(manager(app).select(modelId))
    }
    suspend fun deactivate(app:Application):String?=owner.withLock {
        outcome(manager(app).clearSelection())
    }
    suspend fun remove(app:Application,modelId:String):String?=owner.withLock {
        outcome(manager(app).remove(modelId))
    }

    suspend fun memoryProposal(app:Application,prompt:String):String? {
        if(models(app).none{it.installed&&it.selected&&it.available})return null
        return my.aksara.nativeapp.core.network.NativeInferenceScheduler.run { generate(app,prompt){}.answer }
    }

    suspend fun generate(app: Application, prompt: String, onDelta: (String) -> Unit): LocalChatRoute.Result =
        GlobalModelExecution.run { owner.withLock {
            val model = manager(app).selectedDescriptor() ?: return@withLock LocalChatRoute.Result(error = "Belum ada model setempat yang dipilih. Tiada fallback cloud.")
            if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" })
                return@withLock LocalChatRoute.Result(error = "Local Generative memerlukan ARM64.")
            if (!LlamaCppNative.isAvailable())
                return@withLock LocalChatRoute.Result(error = "Runtime setempat tidak tersedia.")
            try {
                AndroidLocalInference.configure(app)
                val loaded = CpuLocalInferenceEngine.loadModel(model)
                if (loaded is LocalInferenceResult.Failure)
                    return@withLock LocalChatRoute.Result(error = "Model setempat gagal dimuat: " + loaded.code.name)
                val output = CpuLocalInferenceEngine.generateStreaming(
                    LocalInferenceRequest(prompt, 128, 0.7f, applyChatTemplate = true), onDelta)
                when (output) {
                    is LocalInferenceResult.Success -> LocalChatRoute.Result(answer = output.value.text)
                    is LocalInferenceResult.Failure -> LocalChatRoute.Result(error = "Inferens setempat gagal: " + output.code.name)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { LocalChatRoute.Result(error = "Runtime setempat gagal.") }
            finally {
                // Joining/cleanup is independent of the cancelled request.
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    CpuLocalInferenceEngine.unloadModel()
                }
            }
        } }
}
