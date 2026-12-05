package my.aksara.nativeapp.core.embedding

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Installs the explicitly selected E5-Small artifacts into app-private storage.
 * Downloads are on-demand, checksum-pinned, bounded and atomically published.
 */
internal class E5SmallAssetInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val directory = File(
        appContext.noBackupFilesDir,
        "aksara/embedding/e5-small/${E5SmallModelManifest.REVISION}"
    )
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.MINUTES)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    data class InstallResult(val modelFile: File, val tokenizerFile: File)

    suspend fun installIfNeeded(): InstallResult = withContext(Dispatchers.IO) {
        check(directory.mkdirs() || directory.isDirectory) { "Tidak dapat menyediakan storan model." }
        val model = File(directory, E5SmallModelManifest.MODEL_FILE)
        val tokenizer = File(directory, E5SmallModelManifest.TOKENIZER_FILE)
        val modelValid = valid(model, E5SmallModelManifest.MODEL_SHA256, E5SmallModelManifest.MODEL_MAX_BYTES)
        val tokenizerValid = valid(tokenizer, E5SmallModelManifest.TOKENIZER_SHA256, E5SmallModelManifest.TOKENIZER_MAX_BYTES)
        val required = (if (modelValid) 0L else E5SmallModelManifest.MODEL_MAX_BYTES) +
            (if (tokenizerValid) 0L else E5SmallModelManifest.TOKENIZER_MAX_BYTES) + MIN_FREE_BYTES
        check(StatFs(directory.absolutePath).availableBytes >= required) {
            "Storan tidak mencukupi untuk memasang model E5-Small."
        }
        if (!modelValid) download(
            E5SmallModelManifest.MODEL_DOWNLOAD_URL, model,
            E5SmallModelManifest.MODEL_SHA256, E5SmallModelManifest.MODEL_MAX_BYTES
        )
        if (!tokenizerValid) download(
            E5SmallModelManifest.TOKENIZER_DOWNLOAD_URL, tokenizer,
            E5SmallModelManifest.TOKENIZER_SHA256, E5SmallModelManifest.TOKENIZER_MAX_BYTES
        )
        check(valid(model, E5SmallModelManifest.MODEL_SHA256, E5SmallModelManifest.MODEL_MAX_BYTES))
        check(valid(tokenizer, E5SmallModelManifest.TOKENIZER_SHA256, E5SmallModelManifest.TOKENIZER_MAX_BYTES))
        InstallResult(model, tokenizer)
    }

    private suspend fun download(url: String, destination: File, expectedHash: String, maxBytes: Long) {
        val temporary = File(destination.parentFile, destination.name + ".partial")
        temporary.delete()
        var activeCall: okhttp3.Call? = null
        val cancellation = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) activeCall?.cancel()
        }
        try {
            var currentUrl = url
            for (hop in 0..5) {
                val currentUri = java.net.URI(currentUrl)
                require(currentUri.scheme == "https" &&
                    currentUri.host?.lowercase() in ALLOWED_DOWNLOAD_HOSTS) {
                    "Sumber muat turun model tidak dibenarkan."
                }
                val request = Request.Builder().url(currentUrl)
                    .header("Accept", "application/octet-stream").build()
                val call = client.newCall(request)
                activeCall = call
                val response = call.execute()
                if (response.isRedirect) {
                    val location = response.header("Location")
                        ?: run { response.close(); error("Redirect muat turun model tiada lokasi.") }
                    val next = currentUri.resolve(location)
                    response.close()
                    require(next.scheme == "https" &&
                        next.host?.lowercase() in ALLOWED_DOWNLOAD_HOSTS) {
                        "Redirect muat turun model menuju host yang tidak dibenarkan."
                    }
                    currentUrl = next.toString()
                    continue
                }
                response.use { finalResponse ->
                    require(finalResponse.isSuccessful) {
                        "Muat turun model gagal: HTTP ${finalResponse.code}."
                    }
                    val body = finalResponse.body ?: error("Respons muat turun model kosong.")
                    val declaredLength = body.contentLength()
                    require(declaredLength == -1L || declaredLength in 1..maxBytes) {
                        "Saiz artifak model di luar had."
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var total = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(temporary).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= maxBytes) { "Artifak model melebihi had saiz." }
                                digest.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                            output.fd.sync()
                        }
                    }
                    require(total > 0 && (declaredLength < 0 || total == declaredLength))
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    require(actual.equals(expectedHash, ignoreCase = true)) {
                        "Checksum artifak model tidak sepadan."
                    }
                }
                if (destination.exists()) destination.delete()
                check(temporary.renameTo(destination)) {
                    "Tidak dapat menerbitkan fail model yang disahkan."
                }
                return
            }
            error("Terlalu banyak redirect ketika memuat turun model.")
        } catch (failure: Throwable) {
            temporary.delete()
            throw failure
        } finally {
            cancellation.dispose()
        }
    }

    private fun valid(file: File, expectedHash: String, maxBytes: Long): Boolean {
        if (!file.isFile || file.length() !in 1..maxBytes) return false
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
        private val ALLOWED_DOWNLOAD_HOSTS = setOf(
            "huggingface.co", "cdn-lfs.huggingface.co",
            "cas-bridge.xethub.hf.co", "cdn-lfs-us-1.huggingface.co"
        )
    }
}
