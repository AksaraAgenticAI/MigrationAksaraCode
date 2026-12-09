package my.aksara.engine.localinference

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

/** Initial distribution source: immutable Hugging Face GGUF objects.
 * Redirects are checked manually; credentials, cleartext and arbitrary hosts
 * are never accepted. Signed CDN query strings are not persisted or logged. */
internal object LocalModelDownload {
    fun isPinnedSource(manifest: LocalModelManifest): Boolean = runCatching {
        val uri = URI(manifest.sourceUrl)
        val parts = uri.path.split('/').filter { it.isNotEmpty() }
        uri.scheme == "https" && uri.host == "huggingface.co" && uri.userInfo == null &&
            uri.port in listOf(-1,443) && uri.query == null && uri.fragment == null &&
            uri.normalize() == uri && parts.size >= 5 &&
            parts[2] == "resolve" && parts[3].equals(manifest.immutableRevision, ignoreCase = true) &&
            parts.last().endsWith(".gguf", ignoreCase = true)
    }.getOrDefault(false)

    internal fun allowedRedirect(uri: URI): Boolean {
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return uri.scheme == "https" && uri.userInfo == null && uri.fragment == null &&
            uri.port in listOf(-1,443) &&
            (host == "huggingface.co" || host.endsWith(".huggingface.co") ||
                host == "hf.co" || host.endsWith(".hf.co"))
    }

    fun open(manifest: LocalModelManifest): InputStream {
        if (!manifest.valid() || !isPinnedSource(manifest)) throw IOException("Invalid model source")
        var uri = URI(manifest.sourceUrl)
        repeat(6) { hop ->
            if (!allowedRedirect(uri)) throw IOException("Unapproved model redirect")
            val connection = uri.toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 20_000
                connection.readTimeout = 20_000
                connection.useCaches = false
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept-Encoding", "identity")
                val code = connection.responseCode
                if (code in setOf(301,302,303,307,308)) {
                    if (hop == 5) throw IOException("Too many model redirects")
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("Missing model redirect")
                    uri = try { uri.resolve(location) } catch (_: IllegalArgumentException) {
                        throw IOException("Invalid model redirect")
                    }
                    connection.disconnect()
                } else {
                    if (code != 200) throw IOException("Model download HTTP " + code)
                    val length = connection.contentLengthLong
                    if (length >= 0 && length != manifest.bytes) throw IOException("Unexpected model length")
                    val encoding = connection.getHeaderField("Content-Encoding")
                    if (encoding != null && !encoding.equals("identity", ignoreCase = true))
                        throw IOException("Unexpected model encoding")
                    return object : FilterInputStream(connection.inputStream) {
                        override fun close() {
                            try { super.close() } finally { connection.disconnect() }
                        }
                    }
                }
            } catch (e: Exception) {
                connection.disconnect()
                throw IOException("Model download failed", e)
            }
        }
        throw IOException("Too many model redirects")
    }
}
