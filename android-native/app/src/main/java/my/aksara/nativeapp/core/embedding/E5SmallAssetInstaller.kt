package my.aksara.nativeapp.core.embedding

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Copies the build-verified E5-Small assets shipped in the APK into app-private storage.
 * No runtime network access is used; ONNX Runtime loads the verified local file.
 */
internal class E5SmallAssetInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(
        appContext.noBackupFilesDir,
        "aksara/embedding/e5-small/${E5SmallModelManifest.REVISION}"
    )

    data class InstallResult(val modelFile: File, val tokenizerFile: File)

    suspend fun installIfNeeded(): InstallResult = withContext(Dispatchers.IO) {
        check(directory.mkdirs() || directory.isDirectory) {
            "Tidak dapat menyediakan storan model."
        }
        val model = File(directory, E5SmallModelManifest.MODEL_FILE)
        val tokenizer = File(directory, E5SmallModelManifest.TOKENIZER_FILE)
        val active = { ensureActive() }
        val missing = listOf(
            Triple(model, E5SmallModelManifest.MODEL_SHA256, E5SmallModelManifest.MODEL_MAX_BYTES),
            Triple(tokenizer, E5SmallModelManifest.TOKENIZER_SHA256, E5SmallModelManifest.TOKENIZER_MAX_BYTES)
        ).filterNot { (file, hash) ->
            try { PinnedAsset.matches(file, hash, active) } catch (_: java.io.IOException) { false }
        }
        if (missing.isNotEmpty()) {
            check(StatFs(directory.absolutePath).availableBytes >= missing.sumOf { it.third } + MIN_FREE_BYTES) {
                "Storan tidak mencukupi untuk menyediakan E5-Small."
            }
            missing.forEach { (file, hash, maxBytes) ->
                appContext.assets.open("e5-small/${file.name}").use { PinnedAsset.install(it, file, hash, maxBytes, active) }
            }
        }
        InstallResult(model, tokenizer)
    }

    companion object {
        private const val MIN_FREE_BYTES = 64L * 1024L * 1024L
    }
}
