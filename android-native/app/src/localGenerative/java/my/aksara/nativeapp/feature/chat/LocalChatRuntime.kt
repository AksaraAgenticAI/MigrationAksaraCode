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
    // Production choices remain unlocked. Populate only after model approval;
    // the CI Qwen fixture is not an implicitly approved application model.
    private val catalog = LocalModelCatalog(emptyList())
    private fun manager(app: Application) = LocalModelManager(AndroidLocalInference.privateModelRoot(app), catalog)

    suspend fun models(app: Application): List<LocalModelState> = owner.withLock { manager(app).states() }

    suspend fun download(app: Application, modelId: String, onProgress: (Long, Long) -> Unit):
        LocalInferenceResult<LocalModelDescriptor> = owner.withLock {
        if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" })
            return@withLock LocalInferenceResult.Failure(LocalInferenceError.UNSUPPORTED_ABI)
        manager(app).download(modelId, onProgress)
    }

    suspend fun activate(app: Application, modelId: String): LocalInferenceResult<Unit> = owner.withLock {
        manager(app).select(modelId)
    }

    suspend fun deactivate(app: Application): LocalInferenceResult<Unit> = owner.withLock {
        manager(app).clearSelection()
    }

    suspend fun remove(app: Application, modelId: String): LocalInferenceResult<Unit> = owner.withLock {
        manager(app).remove(modelId)
    }

    suspend fun generate(app: Application, prompt: String, onDelta: (String) -> Unit): LocalChatRoute.Result =
        owner.withLock {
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
        }
}
