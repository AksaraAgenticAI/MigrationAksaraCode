package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import java.io.File
import kotlin.math.roundToInt

internal object CameraBracketMath {
    /** Request approximately +/- 1.5 EV, but never invent indices outside the device range. */
    fun indices(min: Int, max: Int, step: Double): List<Int>? {
        if (!step.isFinite() || step <= 0 || min >= 0 || max <= 0) return null
        val target = (1.5 / step).roundToInt().coerceAtLeast(1)
        val negative = (-target).coerceAtLeast(min)
        val positive = target.coerceAtMost(max)
        if (negative * step > -0.5 || positive * step < 0.5) return null
        return listOf(negative, 0, positive)
    }
}

/** Exposure-fused SDR output, not a radiance map or gain-map Ultra HDR. Static scenes only. */
internal object CameraExposureFusion {
    suspend fun merge(context: Context, frames: List<File>, output: File): CameraFusionResult = withContext(Dispatchers.Default) {
        require(frames.size == 3 && frames.all { it.isFile && it.length() > 0 })
        val power = context.getSystemService(PowerManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        require(!memory.lowMemory) { "Memori tidak mencukupi." }
        require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
        check(OpenCVLoader.initLocal()) { "OpenCV tidak tersedia." }
        val originals = mutableListOf<Mat>()
        val aligned = mutableListOf<Mat>()
        val fused = Mat(); val bytes = Mat(); val rgba = Mat()
        try {
            for (file in frames) {
                currentCoroutineContext().ensureActive()
                val bitmap = CameraImagePipeline.decodeFullResolution(context,Uri.fromFile(file),bytesPerPixel=128L)
                val source = Mat()
                val color = Mat()
                try {
                    Utils.bitmapToMat(bitmap, source)
                    Imgproc.cvtColor(source, color, Imgproc.COLOR_RGBA2RGB)
                    originals.add(color)
                } catch (failure: Throwable) { color.release(); throw failure }
                finally { source.release(); bitmap.recycle() }
            }
            if (originals.any { it.size() != originals[1].size() }) return@withContext CameraFusionResult(frames[1],1)
            align(originals,aligned)
            if (aligned.size != 3 || aligned.any { it.empty() || it.size() != aligned[1].size() })
                return@withContext CameraFusionResult(frames[1],1)
            currentCoroutineContext().ensureActive()
            require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
            val merger = Photo.createMergeMertens(1f,1f,1f)
            try { merger.process(aligned,fused) } finally { merger.clear() }
            check(!fused.empty())
            fused.convertTo(bytes,CvType.CV_8UC3,255.0)
            Imgproc.cvtColor(bytes,rgba,Imgproc.COLOR_RGB2RGBA)
            currentCoroutineContext().ensureActive()
            val bitmap = Bitmap.createBitmap(rgba.cols(),rgba.rows(),Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(rgba,bitmap)
                output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,96,it)) }
            } finally { bitmap.recycle() }
            CameraFusionResult(frames[1],3)
        } catch (failure: Throwable) { output.delete(); throw failure }
        finally { originals.forEach { it.release() }; aligned.forEach { it.release() }; fused.release(); bytes.release(); rgba.release() }
    }

    /** AlignMTB.process() takes its result list as input in the Java binding, so it never returns the aligned
     * frames. This is the same sequence: shift every frame onto the middle one, then keep the shared area. */
    private fun align(frames: List<Mat>, aligned: MutableList<Mat>) {
        val aligner = Photo.createAlignMTB(4,4,true)
        val pivot = Mat()
        val gray = Mat()
        try {
            Imgproc.cvtColor(frames[1],pivot,Imgproc.COLOR_RGB2GRAY)
            val shifts = frames.mapIndexed { index,frame ->
                if (index == 1) Point(0.0,0.0) else {
                    Imgproc.cvtColor(frame,gray,Imgproc.COLOR_RGB2GRAY)
                    aligner.calculateShift(pivot,gray)
                }
            }
            val left = shifts.maxOf { it.x }.toInt().coerceAtLeast(0)
            val top = shifts.maxOf { it.y }.toInt().coerceAtLeast(0)
            val right = frames[1].cols() + shifts.minOf { it.x }.toInt().coerceAtMost(0)
            val bottom = frames[1].rows() + shifts.minOf { it.y }.toInt().coerceAtMost(0)
            if (right <= left || bottom <= top) return
            frames.forEachIndexed { index,frame ->
                val shifted = Mat()
                try {
                    aligner.shiftMat(frame,shifted,shifts[index])
                    aligned.add(shifted.submat(top,bottom,left,right))
                } finally { shifted.release() }
            }
        } finally { aligner.clear(); pivot.release(); gray.release() }
    }
}
