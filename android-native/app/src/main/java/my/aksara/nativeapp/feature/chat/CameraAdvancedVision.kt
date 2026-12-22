package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo
import java.io.File
import kotlin.math.*

internal data class CameraCorner(val x: Double, val y: Double)
internal object CameraGeometry {
    /** Orders four distinct convex points clockwise, starting near top left; rejects degenerate quadrilaterals. */
    fun order(points: List<CameraCorner>): List<CameraCorner>? {
        if (points.size != 4 || points.distinct().size != 4 || points.any { !it.x.isFinite() || !it.y.isFinite() }) return null
        val cx = points.map { it.x }.average()
        val cy = points.map { it.y }.average()
        val ring = points.sortedBy { atan2(it.y - cy, it.x - cx) }
        val start = ring.indices.minByOrNull { ring[it].x + ring[it].y } ?: return null
        val result = List(4) { ring[(start + it) % 4] }
        val cross = result.indices.map { i ->
            val a = result[i]; val b = result[(i + 1) % 4]; val c = result[(i + 2) % 4]
            (b.x-a.x)*(c.y-b.y)-(b.y-a.y)*(c.x-b.x)
        }
        return result.takeIf { cross.all { it > 1.0 } || cross.all { it < -1.0 } }
    }
}
internal data class CameraBarcode(val format: String, val text: String)

/** Uses bundled libraries only on explicit user action. Barcode content is data, never an automatic URL or command. */
internal object CameraAdvancedVision {
    private val nativeReady by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { OpenCVLoader.initLocal() }
    suspend fun barcode(context: Context, uri: Uri): CameraBarcode? = withContext(Dispatchers.Default) {
        val bitmap = CameraImagePipeline.decode(context, uri, 1800, 3_240_000)
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            val reader = MultiFormatReader()
            try {
                val result = reader.decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true))
                CameraBarcode(result.barcodeFormat.name, result.text.take(8192))
            } catch (_: NotFoundException) { null }
            finally { reader.reset() }
        } finally { bitmap.recycle() }
    }

    suspend fun process(context: Context, uri: Uri, effect: CameraImageEffect, destination: File) = withContext(Dispatchers.Default) {
        require(nativeReady) { "OpenCV is unavailable." }
        val power = context.getSystemService(PowerManager::class.java)
        require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "The device is too hot." }
        val bitmap = CameraImagePipeline.decodeFullResolution(context,uri,bytesPerPixel=64L)
        val rgba = Mat()
        val output = Mat()
        val bgr = Mat()
        try {
            Utils.bitmapToMat(bitmap, rgba)
            currentCoroutineContext().ensureActive()
            when (effect) {
                CameraImageEffect.RESTORE -> {
                    Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                    Photo.fastNlMeansDenoisingColored(bgr, output, 3f, 3f, 7, 21)
                    Imgproc.cvtColor(output, output, Imgproc.COLOR_BGR2RGBA)
                }
                CameraImageEffect.PERSPECTIVE -> rectify(rgba, output)
                else -> error("Unsupported OpenCV operation")
            }
            currentCoroutineContext().ensureActive()
            val result = Bitmap.createBitmap(output.cols(), output.rows(), Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(output, result)
                destination.outputStream().use { check(result.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
            } finally { result.recycle() }
        } catch (failure: Throwable) { destination.delete(); throw failure }
        finally { rgba.release(); output.release(); bgr.release(); bitmap.recycle() }
    }

    private fun rectify(source: Mat, output: Mat) {
        val small = Mat(); val gray = Mat(); val edges = Mat(); val hierarchy = Mat()
        val contours = mutableListOf<MatOfPoint>()
        val factor = minOf(1.0, 960.0 / max(source.cols(), source.rows()))
        try {
            Imgproc.resize(source, small, Size(source.cols()*factor, source.rows()*factor))
            Imgproc.cvtColor(small, gray, Imgproc.COLOR_RGBA2GRAY)
            Imgproc.GaussianBlur(gray, gray, Size(5.0, 5.0), 0.0)
            Imgproc.Canny(gray, edges, 60.0, 180.0)
            Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            var corners: List<CameraCorner>? = null
            for (contour in contours.sortedByDescending { Imgproc.contourArea(it) }.take(30)) {
                if (Imgproc.contourArea(contour) < small.rows().toDouble()*small.cols()*0.15) continue
                val curve = MatOfPoint2f(*contour.toArray()); val approx = MatOfPoint2f()
                try {
                    Imgproc.approxPolyDP(curve, approx, 0.02*Imgproc.arcLength(curve,true), true)
                    val candidate = CameraGeometry.order(approx.toArray().map { CameraCorner(it.x/factor,it.y/factor) })
                    if (candidate != null) { corners = candidate; break }
                } finally { curve.release(); approx.release() }
            }
            val p = corners ?: error("Document edges were not detected.")
            fun distance(a: CameraCorner, b: CameraCorner) = hypot(a.x-b.x,a.y-b.y)
            val w = max(distance(p[0],p[1]),distance(p[2],p[3])).roundToInt().coerceAtLeast(2)
            val h = max(distance(p[0],p[3]),distance(p[1],p[2])).roundToInt().coerceAtLeast(2)
            require(w<=65535&&h<=65535&&w.toLong()*h<=Int.MAX_VALUE/4L){"Output exceeds bitmap dimensions"}
            val src = MatOfPoint2f(*p.map { Point(it.x,it.y) }.toTypedArray())
            val dst = MatOfPoint2f(Point(0.0,0.0),Point(w-1.0,0.0),Point(w-1.0,h-1.0),Point(0.0,h-1.0))
            try {
                val transform = Imgproc.getPerspectiveTransform(src,dst)
                try { Imgproc.warpPerspective(source,output,transform,Size(w.toDouble(),h.toDouble())) }
                finally { transform.release() }
            } finally { src.release(); dst.release() }
        } finally {
            contours.forEach { it.release() }; small.release(); gray.release(); edges.release(); hierarchy.release()
        }
    }
}
