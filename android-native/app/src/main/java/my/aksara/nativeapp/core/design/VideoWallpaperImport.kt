package my.aksara.nativeapp.core.design

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.nio.ByteBuffer

/**
 * Imports a Gallery video as Aksara's in-app wallpaper. Only the video track is copied (no re-encode, no audio), so
 * the wallpaper can never compete with music, speech or the microphone. The first frame becomes the poster shown
 * before playback starts and whenever the video cannot be played.
 */
internal object VideoWallpaperImport {
    const val MAX_LONG_SIDE = 1920
    const val MAX_SHORT_SIDE = 1080
    const val UNSUPPORTED = "This video cannot be used as a wallpaper."
    const val TOO_LARGE = "Videos up to 1080 × 1920 are supported."
    const val NO_VIDEO = "This file has no video track."

    /** Display size after rotation metadata; null when it exceeds 1080 × 1920 in either orientation. */
    fun displaySize(width: Int, height: Int, rotation: Int): Pair<Int, Int>? {
        if (width <= 0 || height <= 0) return null
        val (w, h) = if (rotation % 180 != 0) height to width else width to height
        return (w to h).takeIf { maxOf(w, h) <= MAX_LONG_SIDE && minOf(w, h) <= MAX_SHORT_SIDE }
    }

    fun import(context: Context, uri: Uri, target: File, poster: File): Result<Pair<Int, Int>> = runCatching {
        val retriever = MediaMetadataRetriever()
        val size: Pair<Int, Int>
        val rotation: Int
        val frame: Bitmap?
        try {
            retriever.setDataSource(context, uri)
            require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") { NO_VIDEO }
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            size = requireNotNull(displaySize(width, height, rotation)) { if (width > 0 && height > 0) TOO_LARGE else UNSUPPORTED }
            frame = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } finally { retriever.release() }

        val temporary = File(target.parentFile, target.name + ".part")
        temporary.delete()
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: error(NO_VIDEO)
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            val muxer = MediaMuxer(temporary.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                muxer.setOrientationHint(rotation)
                val output = runCatching { muxer.addTrack(format) }.getOrElse { error(UNSUPPORTED) }
                muxer.start()
                val capacity = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 4 shl 20
                val buffer = ByteBuffer.allocate(maxOf(capacity, 1 shl 20))
                val info = MediaCodec.BufferInfo()
                var samples = 0
                while (true) {
                    val length = extractor.readSampleData(buffer, 0)
                    if (length < 0) break
                    info.set(0, length, extractor.sampleTime,
                        if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                    muxer.writeSampleData(output, buffer, info)
                    samples++
                    extractor.advance()
                }
                check(samples > 0) { UNSUPPORTED }
                muxer.stop()
            } finally { runCatching { muxer.release() } }
        } catch (e: Exception) {
            temporary.delete()
            throw IllegalStateException(e.message?.takeIf { it == NO_VIDEO || it == TOO_LARGE } ?: UNSUPPORTED, e)
        } finally { extractor.release() }

        frame?.let { image ->
            val atomic = AtomicFile(poster)
            val stream = atomic.startWrite()
            try { check(image.compress(Bitmap.CompressFormat.JPEG, 90, stream)); atomic.finishWrite(stream) }
            catch (e: Exception) { atomic.failWrite(stream) }
            finally { image.recycle() }
        } ?: poster.delete()
        check(temporary.renameTo(target)) { UNSUPPORTED }
        size
    }.recoverCatching { error -> throw IllegalStateException(error.message?.takeIf { it in setOf(NO_VIDEO, TOO_LARGE, UNSUPPORTED) } ?: UNSUPPORTED, error) }
}
