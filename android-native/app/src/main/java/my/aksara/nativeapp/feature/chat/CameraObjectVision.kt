package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.RectF
import android.net.Uri
import android.os.PowerManager
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import com.google.mediapipe.tasks.vision.core.RunningMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.security.MessageDigest

internal data class CameraObjectRegion(val label: String, val confidence: Float, val bounds: RectF)

/** Explicit offline COCO object detection. No identity recognition, no background upload. */
internal object CameraObjectVision {
    private const val ASSET = "camera-neural/efficientdet-lite0-int8.tflite"
    private const val HASH = "0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb"
    internal fun open(context: Context): ObjectDetector {
        val sha = MessageDigest.getInstance("SHA-256")
        context.assets.open(ASSET).use { input ->
            val buf = ByteArray(64*1024)
            while (true) {
                val size = input.read(buf)
                if (size < 0) break
                sha.update(buf,0,size)
            }
        }
        check(sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) } == HASH) { "Object model checksum mismatch." }
        val options = ObjectDetector.ObjectDetectorOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(ASSET).build())
            .setRunningMode(RunningMode.IMAGE).setScoreThreshold(0.5f).setMaxResults(8).build()
        return ObjectDetector.createFromOptions(context,options)
    }
    suspend fun detect(context: Context, uri: Uri): List<CameraObjectRegion> = withContext(Dispatchers.Default) {
        require(context.getSystemService(PowerManager::class.java).currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
        val bitmap = CameraImagePipeline.decode(context,uri,960,921_600)
        try {
            open(context).use { detector ->
                val image = BitmapImageBuilder(bitmap).build()
                try {
                    currentCoroutineContext().ensureActive()
                    detector.detect(image).detections().mapNotNull { detection ->
                        val category = detection.categories().maxByOrNull { it.score() } ?: return@mapNotNull null
                        val b = detection.boundingBox()
                        val rect = RectF((b.left/bitmap.width).coerceIn(0f,1f),(b.top/bitmap.height).coerceIn(0f,1f),
                            (b.right/bitmap.width).coerceIn(0f,1f),(b.bottom/bitmap.height).coerceIn(0f,1f))
                        if (rect.width() <= 0 || rect.height() <= 0) null
                        else CameraObjectRegion(category.categoryName(),category.score(),rect)
                    }
                } finally { image.close() }
            }
        } finally { bitmap.recycle() }
    }
}
