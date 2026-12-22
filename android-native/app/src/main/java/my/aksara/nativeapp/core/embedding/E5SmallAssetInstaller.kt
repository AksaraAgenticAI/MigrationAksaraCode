package my.aksara.nativeapp.core.embedding

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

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
        val required = (if (valid(model, E5SmallModelManifest.MODEL_SHA256)) 0L else E5SmallModelManifest.MODEL_MAX_BYTES) +
            (if (valid(tokenizer, E5SmallModelManifest.TOKENIZER_SHA256)) 0L else E5SmallModelManifest.TOKENIZER_MAX_BYTES) +
            MIN_FREE_BYTES
        check(StatFs(directory.absolutePath).availableBytes >= required) {
            "Storan tidak mencukupi untuk menyediakan E5-Small."
        }
        if (!valid(model, E5SmallModelManifest.MODEL_SHA256)) {
            copyVerified("e5-small/${E5SmallModelManifest.MODEL_FILE}", model,
                E5SmallModelManifest.MODEL_SHA256, E5SmallModelManifest.MODEL_MAX_BYTES)
        }
        if (!valid(tokenizer, E5SmallModelManifest.TOKENIZER_SHA256)) {
            copyVerified("e5-small/${E5SmallModelManifest.TOKENIZER_FILE}", tokenizer,
                E5SmallModelManifest.TOKENIZER_SHA256, E5SmallModelManifest.TOKENIZER_MAX_BYTES)
        }
        check(valid(model, E5SmallModelManifest.MODEL_SHA256))
        check(valid(tokenizer, E5SmallModelManifest.TOKENIZER_SHA256))
        InstallResult(model, tokenizer)
    }

    private fun copyVerified(assetPath: String, destination: File, expectedHash: String, maxBytes: Long) {
        val temporary = File(destination.parentFile, destination.name + ".partial")
        temporary.delete()
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            appContext.assets.open(assetPath).use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= maxBytes) { "Aset E5-Small melebihi had saiz." }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            require(total > 0 && actual.equals(expectedHash, ignoreCase = true)) {
                "Checksum aset E5-Small tidak sepadan."
            }
            if (destination.exists()) destination.delete()
            check(temporary.renameTo(destination)) { "Could not install the E5-Small asset." }
        } finally {
            temporary.delete()
        }
    }

    private fun valid(file: File, expectedHash: String): Boolean {
        if (!file.isFile) return false
        return runCatching { sha256(file).equals(expectedHash, ignoreCase = true) }.getOrDefault(false)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MIN_FREE_BYTES = 64L * 1024L * 1024L
    }
}
