package my.aksara.nativeapp.feature.chat

import android.graphics.ImageFormat
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** CameraX calls back twice in unspecified order. Both files must exist before publishing. */
internal suspend fun ImageCapture.captureRawPair(raw: File,jpeg: File,executor: Executor): Unit =
    suspendCancellableCoroutine { continuation ->
        var rawReady = false
        var jpegReady = false
        try {
            takePicture(ImageCapture.OutputFileOptions.Builder(raw).build(),
                ImageCapture.OutputFileOptions.Builder(jpeg).build(),executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                        if (!continuation.isActive) { if (!rawReady || !jpegReady) { raw.delete(); jpeg.delete() }; return }
                        when (result.imageFormat) {
                            ImageFormat.RAW_SENSOR -> rawReady = raw.isFile && raw.length() > 0
                            ImageFormat.JPEG -> jpegReady = jpeg.isFile && jpeg.length() > 0
                            else -> {
                                continuation.resumeWithException(IllegalStateException("Unexpected RAW pair format"))
                                return
                            }
                        }
                        if (rawReady && jpegReady) continuation.resume(Unit)
                    }
                    override fun onError(exception: ImageCaptureException) {
                        raw.delete(); jpeg.delete()
                        if (continuation.isActive) continuation.resumeWithException(exception)
                    }
                })
        } catch (failure: Exception) {
            raw.delete(); jpeg.delete()
            if (continuation.isActive) continuation.resumeWithException(failure)
        }
    }
