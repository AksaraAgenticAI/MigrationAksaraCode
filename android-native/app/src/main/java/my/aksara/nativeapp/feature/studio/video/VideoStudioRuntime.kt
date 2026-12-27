package my.aksara.nativeapp.feature.studio.video

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.SharedHttp
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** HTTPS-only streaming download with a hard size limit and real byte progress. */
internal object OkHttpVideoDownloader : VideoDownloader {
    private val client by lazy {
        SharedHttp.builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true).followSslRedirects(false).build()
    }

    override suspend fun download(url: String, target: File, maxBytes: Long, onProgress: (Long, Long?) -> Unit): Long = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Video download must use HTTPS" }
        client.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Video download failed (HTTP ${response.code})")
            if (response.request.url.scheme != "https") throw IOException("Video download left HTTPS")
            val body = response.body ?: throw IOException("Video download is empty")
            val expected = body.contentLength().takeIf { it > 0 }
            if (expected != null && expected > maxBytes) throw IOException("Video is larger than allowed")
            var received = 0L
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        received += read
                        if (received > maxBytes) throw IOException("Video is larger than allowed")
                        output.write(buffer, 0, read)
                        onProgress(received, expected)
                    }
                }
            }
            received
        }
    }
}

internal object AndroidVideoInspector : VideoInspector {
    override fun inspect(file: File): VideoInspector.Metadata? = runCatching {
        MediaMetadataRetriever().useRetriever { r ->
            r.setDataSource(file.absolutePath)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val duration = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            // Displayed orientation is what the user sees; a rotated landscape stream is portrait output.
            if (rotation % 180 != 0) VideoInspector.Metadata(h, w, duration) else VideoInspector.Metadata(w, h, duration)
        }
    }.getOrNull()

    override fun thumbnail(file: File, target: File): Boolean = runCatching {
        MediaMetadataRetriever().useRetriever { r ->
            r.setDataSource(file.absolutePath)
            val frame = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@useRetriever false
            try { target.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 85, it) } } finally { frame.recycle() }
        }
    }.getOrDefault(false)

    private inline fun <T> MediaMetadataRetriever.useRetriever(block: (MediaMetadataRetriever) -> T): T = try { block(this) } finally { release() }
}

/** Process-wide owner: one engine per process, application-scoped so jobs outlive the workspace UI. */
internal object VideoStudioRuntime {
    @Volatile private var engine: VideoGenerationEngine? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun store(context: Context) = VideoJobStore(File(context.applicationContext.filesDir, "generate-video"))

    fun engine(context: Context): VideoGenerationEngine = engine ?: synchronized(this) {
        engine ?: VideoGenerationEngine(store(context), scope, OkHttpVideoDownloader, AndroidVideoInspector,
            publish = { module, status -> my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish(module, status) })
            .also { engine = it; it.recover() }
    }

    /** First compatible provider registered at runtime, or null (minimal unavailable state). */
    suspend fun activeCapabilities(): VideoProviderCapabilities? = VideoProviderRegistry.all().firstNotNullOfOrNull { provider ->
        runCatching { provider.capabilities() }.getOrNull()?.takeIf { it.compatible }
    }

    /** Stops at the limit while it reads, and leaves no file behind unless the whole image arrived. */
    suspend fun copyReference(input: java.io.InputStream, target: File, limit: Long = 20L * 1024 * 1024) {
        var whole = false
        try {
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024); var copied = 0L
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val count = input.read(buffer); if (count < 0) break
                    copied += count
                    if (copied > limit) throw IOException("Reference image size is not accepted")
                    output.write(buffer, 0, count)
                }
                if (copied == 0L) throw IOException("Reference image size is not accepted")
            }
            whole = true
        } finally { if (!whole) target.delete() }
    }

    /** Copies a picked reference image into app-private storage so the job can survive process recreation. */
    suspend fun importReference(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val dir = store(context).referenceDir
        val target = File(dir, "ref-" + System.currentTimeMillis() + ".img")
        context.contentResolver.openInputStream(uri)?.use { copyReference(it, target) } ?: throw IOException("Could not read reference image")
        target
    }

    /** Saves a copy to the user's Movies collection; the app-private original remains in the Gallery. */
    suspend fun export(context: Context, job: VideoJob): Uri = withContext(Dispatchers.IO) {
        val source = File(requireNotNull(job.outputPath) { "Video is not ready" })
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "Aksara-Video-" + job.createdAt + ".mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Aksara")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Could not create video in Movies")
        try {
            resolver.openOutputStream(uri)?.use { out -> source.inputStream().use { it.copyTo(out) } } ?: throw IOException("Could not write video")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) { resolver.delete(uri, null, null); throw e }
    }
}
