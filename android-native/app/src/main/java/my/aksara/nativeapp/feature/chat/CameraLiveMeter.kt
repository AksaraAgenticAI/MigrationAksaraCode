package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class CameraLiveQuality(val light: Int, val detail: Int)

internal object CameraLiveMath {
    /** Sample the luma plane only; handles padded rows and non-unit pixel strides. */
    fun sample(buffer: ByteBuffer, rowStride: Int, pixelStride: Int, left: Int, top: Int, width: Int, height: Int): CameraLiveQuality? {
        if (rowStride <= 0 || pixelStride <= 0 || left < 0 || top < 0 || width <= 1 || height <= 1) return null
        val start = buffer.position()
        val limit = buffer.limit()
        val step = maxOf(1, maxOf(width, height) / 96)
        var sum = 0L
        var detail = 0L
        var count = 0L
        var edgeCount = 0L
        for (y in 0 until height step step) {
            for (x in 0 until width step step) {
                val index = start.toLong() + (top.toLong() + y) * rowStride + (left.toLong() + x) * pixelStride
                if (index < start || index >= limit) continue
                val value = buffer.get(index.toInt()).toInt() and 255
                sum += value
                count++
                if (x + 1 < width && index + pixelStride < limit) {
                    detail += abs(value - (buffer.get((index + pixelStride).toInt()).toInt() and 255))
                    edgeCount++
                }
            }
        }
        if (count == 0L) return null
        return CameraLiveQuality((sum.toDouble() * 100 / count / 255).roundToInt(),
            if (edgeCount == 0L) 0 else (detail.toDouble() * 100 / edgeCount / 255).roundToInt())
    }
}

/** At most two local measurements per second; no frame retention, transmission or bitmap allocation. */
internal class CameraLiveMeter(context: Context, private val onSample: (CameraLiveQuality) -> Unit) : ImageAnalysis.Analyzer {
    private val power = context.applicationContext.getSystemService(PowerManager::class.java)
    private var lastSample = 0L
    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastSample < 500 || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) return
            lastSample = now
            val plane = image.planes.firstOrNull() ?: return
            val rect = image.cropRect
            CameraLiveMath.sample(plane.buffer, plane.rowStride, plane.pixelStride,
                rect.left, rect.top, rect.width(), rect.height())?.let(onSample)
        } finally { image.close() }
    }
}
