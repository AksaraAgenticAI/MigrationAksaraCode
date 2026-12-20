package my.aksara.nativeapp.core.linux

import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.util.concurrent.TimeUnit
import java.nio.file.Files

/**
 * Download an immutable, APK-pinned payload only when invoked by the consent flow.
 * The caller must supply trusted manifest data from the APK, not a remote unsigned manifest.
 * Partial files are kept for retry, but never exposed as a verified archive.
 */
internal object LinuxPayloadDownload {
    data class Manifest(val url: String, val sha256: String, val bytes: Long) {
        init {
            require(url.toHttpUrl().isHttps)
            require(sha256.matches(Regex("[a-f0-9]{64}")))
            require(bytes in 1..(8L * 1024 * 1024 * 1024))
        }
    }
    private val client = my.aksara.nativeapp.core.network.SharedHttp.builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.MINUTES)
        .followSslRedirects(false).build()

    @Synchronized
    fun fetch(manifest: Manifest, cache: File, onProgress: (Long, Long) -> Unit = { _, _ -> }): File {
        require(!Files.isSymbolicLink(cache.toPath()))
        require(cache.isDirectory || cache.mkdirs())
        val verified = File(cache, manifest.sha256 + ".bundle")
        val partial = File(cache, manifest.sha256 + ".part")
        for (f in listOf(verified, partial)) require(!Files.isSymbolicLink(f.toPath())) { "Unsafe download path" }
        if (verified.isFile && verify(verified, manifest)) return verified
        if (verified.exists()) require(verified.delete())
        if (partial.length() > manifest.bytes) require(partial.delete())
        val remaining = manifest.bytes - partial.length()
        require(cache.usableSpace >= remaining + 64L * 1024 * 1024) { "Storan tidak mencukupi untuk download Linux" }
        var offset = partial.length()
        if (offset < manifest.bytes) {
            val request = Request.Builder().url(manifest.url).header("Accept-Encoding", "identity")
                .apply { if (offset > 0) header("Range", "bytes=" + offset + "-") }.build()
            client.newCall(request).execute().use { response ->
                require(response.request.url.isHttps) { "Unsafe redirect" }
                when (response.code) {
                    200 -> offset = 0
                    206 -> require(offset > 0 && validRange(response.header("Content-Range"), offset, manifest.bytes)) {
                        "Server returned an invalid download range"
                    }
                    else -> throw IOException("Linux download HTTP " + response.code)
                }
                val body = response.body ?: throw IOException("Empty Linux response")
                val length = body.contentLength()
                require(length < 0 || length == manifest.bytes - offset) { "Unexpected Linux payload size" }
                var received = offset
                var last = -1L
                FileOutputStream(partial, offset > 0).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw IOException("Download interrupted")
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(received + n <= manifest.bytes) { "Linux payload exceeded pinned size" }
                            output.write(buffer, 0, n)
                            received += n
                            val percent = received * 100 / manifest.bytes
                            if (percent != last) { onProgress(received, manifest.bytes); last = percent }
                        }
                    }
                    output.fd.sync()
                }
            }
        }
        if (partial.length() != manifest.bytes) throw IOException("Download incomplete; retry to resume")
        if (!verify(partial, manifest)) {
            partial.delete()
            throw IOException("SHA-256 Linux tidak sepadan")
        }
        require(partial.renameTo(verified)) { "Cannot activate verified download" }
        onProgress(manifest.bytes, manifest.bytes)
        return verified
    }

    internal fun validRange(header: String?, offset: Long, size: Long): Boolean =
        header == "bytes " + offset + "-" + (size - 1) + "/" + size

    internal fun verify(file: File, manifest: Manifest): Boolean {
        if (!file.isFile || file.length() != manifest.bytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if(Thread.currentThread().isInterrupted)throw IOException("Verification interrupted")
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == manifest.sha256
    }
}
