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
    private var selected: LocalModelDescriptor? = null

    suspend fun activate(app: Application, manifest: LocalModelManifest,
                         open: () -> java.io.InputStream): LocalChatRoute.Result = owner.withLock {
        if (Build.SUPPORTED_ABIS.none { it == "arm64-v8a" })
            return@withLock LocalChatRoute.Result(error = "Local Generative memerlukan ARM64.")
        val installed = AndroidLocalInference.modelStore(app).importApproved(manifest, open)
        if (installed !is LocalInferenceResult.Success)
            return@withLock LocalChatRoute.Result(error = "Import model gagal.")
        // Keep selection independent from resident weights. Each turn releases
        // its model before leaving the request owner, including Stop.
        selected = installed.value
        LocalChatRoute.Result(answer = "Model disahkan dan dipilih untuk sesi proses ini.")
    }

    suspend fun generate(app: Application, prompt: String, onDelta: (String) -> Unit): LocalChatRoute.Result =
        owner.withLock {
            val model = selected ?: return@withLock LocalChatRoute.Result(error = "Belum ada model setempat yang dipilih. Tiada fallback cloud.")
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
