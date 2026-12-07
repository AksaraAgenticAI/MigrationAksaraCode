package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.*

internal suspend fun ImageCapture.captureFusionFrame(file: File, executor: Executor): Unit =
    suspendCancellableCoroutine { continuation ->
        try {
            takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                        if (continuation.isActive) continuation.resume(Unit) else file.delete()
                    }
                    override fun onError(exception: ImageCaptureException) {
                        file.delete()
                        if (continuation.isActive) continuation.resumeWithException(exception)
                    }
                })
        } catch (failure: Exception) {
            file.delete()
            if (continuation.isActive) continuation.resumeWithException(failure)
        }
    }

internal data class CameraFrameShift(val x: Int, val y: Int, val error: Double)
internal object CameraFusionMath {
    /** Integer translation search on bounded luminance previews. A high residual rejects a whole frame. */
    fun align(reference: IntArray, candidate: IntArray, width: Int, height: Int, radius: Int): CameraFrameShift {
        require(radius in 0..12 && width > 2*radius && height > 2*radius)
        require(reference.size == width*height && candidate.size == reference.size)
        var best = CameraFrameShift(0,0,Double.POSITIVE_INFINITY)
        for (dy in -radius..radius) for (dx in -radius..radius) {
            var error = 0L
            var count = 0
            for (y in radius until height-radius step 2) for (x in radius until width-radius step 2) {
                error += abs(CameraImageMath.luma(reference[y*width+x]) -
                    CameraImageMath.luma(candidate[(y+dy)*width+x+dx]))
                count++
            }
            val score = error.toDouble()/count + (abs(dx)+abs(dy))*0.01
            if (score < best.error) best = CameraFrameShift(dx,dy,score)
        }
        return best
    }
    /** Reject local luminance disagreement to reduce moving-object ghosts. */
    fun blend(reference: Int, candidates: IntArray, count: Int): Int {
        var red = reference ushr 16 and 255
        var green = reference ushr 8 and 255
        var blue = reference and 255
        var n = 1
        val luma = CameraImageMath.luma(reference)
        for (i in 0 until count) {
            val p = candidates[i]
            if (abs(CameraImageMath.luma(p)-luma) > 18 ||
                abs((p ushr 16 and 255)-(reference ushr 16 and 255)) > 24 ||
                abs((p ushr 8 and 255)-(reference ushr 8 and 255)) > 24 ||
                abs((p and 255)-(reference and 255)) > 24) continue
            red += p ushr 16 and 255
            green += p ushr 8 and 255
            blue += p and 255
            n++
        }
        return 0xff000000.toInt() or ((red/n) shl 16) or ((green/n) shl 8) or (blue/n)
    }
}
internal data class CameraFusionResult(val reference: File, val accepted: Int)

/** Three real captures, no synthesized detail. Original JPEG retained; output capped at 3 MP. */
internal object CameraBurstFusion {
    private data class Frame(val pixels: IntArray, val w: Int, val h: Int)
    suspend fun merge(context: Context, files: List<File>, output: File): CameraFusionResult = withContext(Dispatchers.Default) {
        require(files.size == 3 && files.all { it.isFile && it.length() > 0 })
        val power = context.getSystemService(PowerManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        require(!memory.lowMemory && memory.availMem >= 256L*1024*1024) { "Memori tidak mencukupi." }
        require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
        fun decode(file: File, edge: Int, max: Long): Frame {
            val b = CameraImagePipeline.decode(context, Uri.fromFile(file), edge, max)
            try {
                val p = IntArray(b.width*b.height)
                b.getPixels(p,0,b.width,0,0,b.width,b.height)
                return Frame(p,b.width,b.height)
            } finally { b.recycle() }
        }
        val previews = files.map { decode(it, 240, 57_600) }
        val best = previews.indices.maxByOrNull { i ->
            val p = previews[i]; val m = CameraImageMath.metrics(p.pixels,p.w,p.h)
            m.detail*2 - m.clippedPercent - abs(m.brightness-50)/3
        } ?: 0
        val ref = previews[best]
        if (ref.w <= 16 || ref.h <= 16) return@withContext CameraFusionResult(files[best],1)
        val shifts = previews.mapIndexedNotNull { i, p ->
            if (i == best || p.w != ref.w || p.h != ref.h) null
            else CameraFusionMath.align(ref.pixels,p.pixels,ref.w,ref.h,6).takeIf { it.error <= 14 }?.let { i to it }
        }
        if (shifts.isEmpty()) return@withContext CameraFusionResult(files[best],1)
        val full = decode(files[best],2048,3_000_000)
        val accepted = shifts.mapNotNull { (i, shift) ->
            currentCoroutineContext().ensureActive()
            val frame = decode(files[i],2048,3_000_000)
            if (frame.w != full.w || frame.h != full.h) null else frame to CameraFrameShift(
                (shift.x*full.w.toDouble()/ref.w).roundToInt(), (shift.y*full.h.toDouble()/ref.h).roundToInt(),shift.error)
        }
        if (accepted.isEmpty()) return@withContext CameraFusionResult(files[best],1)
        val bitmap = Bitmap.createBitmap(full.w,full.h,Bitmap.Config.ARGB_8888)
        try {
            val row = IntArray(full.w)
            val candidates = IntArray(accepted.size)
            for (y in 0 until full.h) {
                currentCoroutineContext().ensureActive()
                if (y % 128 == 0) require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
                for (x in 0 until full.w) {
                    var n = 0
                    for ((frame, shift) in accepted) {
                        val px = x+shift.x; val py = y+shift.y
                        if (px in 0 until full.w && py in 0 until full.h) candidates[n++] = frame.pixels[py*full.w+px]
                    }
                    row[x] = CameraFusionMath.blend(full.pixels[y*full.w+x],candidates,n)
                }
                bitmap.setPixels(row,0,full.w,0,y,full.w,1)
            }
            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,96,it)) }
            CameraFusionResult(files[best],accepted.size+1)
        } catch (failure: Throwable) { output.delete(); throw failure }
        finally { bitmap.recycle() }
    }
}
