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

    internal data class Transfer(val stream:InputStream,val offset:Long)
    internal fun acceptedOffset(code:Int,requested:Long,total:Long,range:String?,length:Long):Long {
        if(code==200&&range==null&&(length<0||length==total))return 0L
        if(code==206&&requested in 1 until total&&range=="bytes $requested-${total-1}/$total"&&
            (length<0||length==total-requested))return requested
        throw IOException("Invalid model response range or length")
    }
    fun open(manifest: LocalModelManifest): InputStream = openRange(manifest,0L).stream
    fun openRange(manifest:LocalModelManifest,offset:Long):Transfer {
        require(offset in 0 until manifest.bytes)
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
                if(offset>0)connection.setRequestProperty("Range","bytes=$offset-")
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
                    val start=acceptedOffset(code,offset,manifest.bytes,connection.getHeaderField("Content-Range"),connection.contentLengthLong)
                    val encoding = connection.getHeaderField("Content-Encoding")
                    if (encoding != null && !encoding.equals("identity", ignoreCase = true))
                        throw IOException("Unexpected model encoding")
                    return Transfer(object : FilterInputStream(connection.inputStream) {
                        override fun close() {
                            try { super.close() } finally { connection.disconnect() }
                        }
                    },start)
                }
            } catch (e: Exception) {
                connection.disconnect()
                throw IOException("Model download failed", e)
            }
        }
        throw IOException("Too many model redirects")
    }
}
