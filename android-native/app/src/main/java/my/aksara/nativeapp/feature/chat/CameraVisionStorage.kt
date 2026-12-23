package my.aksara.nativeapp.feature.chat

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.camera.video.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.platform.NativeLocalOcr
import java.io.File
import java.util.UUID

/** Bridge selected media to the existing bounded OCR engine. No upload or duplicate ML runtime. */
internal suspend fun readCameraOcr(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val mime = context.contentResolver.getType(uri)
    val suffix = when (mime) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        "image/bmp", "image/x-ms-bmp" -> ".bmp"
        else -> kotlin.error("OCR format is not supported.")
    }
    val temp = File.createTempFile("camera-ocr-", suffix, context.cacheDir)
    try {
        val limit = 22L * 1024L * 1024L
        context.contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= limit) { "Had OCR 22 MiB." }
                    output.write(buffer, 0, count)
                }
            }
        } ?: kotlin.error("Image could not be read.")
        NativeLocalOcr.read(context, temp)
    } finally { temp.delete() }
}

internal suspend fun saveCameraMedia(context: Context, uri: Uri, video: Boolean, raw: Boolean = false) = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val mime = if (raw) "image/x-adobe-dng" else resolver.getType(uri) ?: if (video) "video/mp4" else "image/jpeg"
    val suffix = if (raw) "dng" else android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (video) "mp4" else "jpg"
    val target = resolver.insert(
        if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Aksara-${UUID.randomUUID()}.$suffix")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/Aksara" else "Pictures/Aksara")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("MediaStore is unavailable.")
    try {
        resolver.openInputStream(uri)?.use { input ->
            resolver.openOutputStream(target)?.use { output -> input.copyTo(output) } ?: error("Media could not be written.")
        } ?: error("Media could not be read.")
        check(resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0)
        target
    } catch (failure: Throwable) { resolver.delete(target, null, null); throw failure }
}
