package my.aksara.nativeapp.feature.chat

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
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import java.io.File
import kotlin.math.*

/** Foreground estimate from detector bounds + GrabCut. No depth map or identity inference. */
internal object CameraSubjectEffects {
    suspend fun process(context: Context, uri: Uri, effect: CameraImageEffect, destination: File) = withContext(Dispatchers.Default) {
        val power = context.getSystemService(PowerManager::class.java)
        fun guard() { require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "The device is too hot." } }
        guard()
        val subject = CameraObjectVision.detect(context,uri).maxByOrNull { it.confidence }
            ?: error("No subject was detected.")
        currentCoroutineContext().ensureActive()
        check(OpenCVLoader.initLocal()) { "OpenCV is unavailable." }
        val bitmap = CameraImagePipeline.decodeFullResolution(context,uri,bytesPerPixel=96L)
        val mats = mutableListOf<Mat>()
        fun mat() = Mat().also { mats.add(it) }
        try {
            val w = bitmap.width; val h = bitmap.height
            require(w >= 32 && h >= 32)
            val box = subject.bounds
            val x0 = ((box.left-0.04f)*w).roundToInt().coerceIn(1,w-3)
            val y0 = ((box.top-0.04f)*h).roundToInt().coerceIn(1,h-3)
            val x1 = ((box.right+0.04f)*w).roundToInt().coerceIn(x0+2,w-1)
            val y1 = ((box.bottom+0.04f)*h).roundToInt().coerceIn(y0+2,h-1)
            val rgba=mat(); val rgb=mat(); val mask=mat(); val bgModel=mat(); val fgModel=mat()
            val sure=mat(); val probable=mat(); val alpha=mat(); val background=mat()
            Utils.bitmapToMat(bitmap,rgba)
            Imgproc.cvtColor(rgba,rgb,Imgproc.COLOR_RGBA2RGB)
            Imgproc.grabCut(rgb,mask,Rect(x0,y0,x1-x0,y1-y0),bgModel,fgModel,3,Imgproc.GC_INIT_WITH_RECT)
            Core.compare(mask,Scalar(Imgproc.GC_FGD.toDouble()),sure,Core.CMP_EQ)
            Core.compare(mask,Scalar(Imgproc.GC_PR_FGD.toDouble()),probable,Core.CMP_EQ)
            Core.bitwise_or(sure,probable,alpha)
            val area = Core.countNonZero(alpha).toDouble()/(w.toLong()*h)
            require(area in 0.01..0.95) { "Subject segmentation is not reliable enough." }
            Imgproc.GaussianBlur(alpha,alpha,Size(15.0,15.0),0.0)
            guard(); currentCoroutineContext().ensureActive()
            if (effect == CameraImageEffect.SUBJECT_BLUR) {
                Imgproc.GaussianBlur(rgba,background,Size(0.0,0.0),18.0)
            } else {
                val gray=mat()
                Imgproc.cvtColor(rgba,gray,Imgproc.COLOR_RGBA2GRAY)
                Imgproc.cvtColor(gray,background,Imgproc.COLOR_GRAY2RGBA)
            }
            val bg = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            val out = Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
            try {
                Utils.matToBitmap(background,bg)
                val foregroundRow=IntArray(w); val backgroundRow=IntArray(w); val maskRow=ByteArray(w)
                for (y in 0 until h) {
                    currentCoroutineContext().ensureActive()
                    if (y%128==0) guard()
                    bitmap.getPixels(foregroundRow,0,w,0,y,w,1)
                    bg.getPixels(backgroundRow,0,w,0,y,w,1)
                    alpha.get(y,0,maskRow)
                    for (x in 0 until w) foregroundRow[x]=CameraFocusStackMath.mix(backgroundRow[x],foregroundRow[x],(maskRow[x].toInt() and 255)/255f)
                    out.setPixels(foregroundRow,0,w,0,y,w,1)
                }
                destination.outputStream().use { check(out.compress(Bitmap.CompressFormat.JPEG,96,it)) }
            } finally { bg.recycle(); out.recycle() }
        } catch (failure: Throwable) { destination.delete(); throw failure }
        finally { mats.asReversed().forEach { it.release() }; bitmap.recycle() }
    }
}
