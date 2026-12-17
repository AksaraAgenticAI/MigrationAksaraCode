package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.PowerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.*

internal enum class CameraImageEffect(val label: String) {
    ENHANCE("Enhance"), DOCUMENT("Document"), MONO("Mono"),
    RESTORE("Restore"), PERSPECTIVE("Perspective"), NEURAL("Neural 3x"), ESRGAN("AI Restore"), ESRGAN_UPSCALE("AI 4x"), SUBJECT_BLUR("Subject Blur"), SUBJECT_MONO("Subject Color"), VULKAN_SR("Vulkan 4x"), HALIDE("Halide Detail")
}

internal data class CameraImageMetrics(
    val brightness: Int,
    val contrast: Int,
    val clippedPercent: Int,
    val detail: Int
)

/** CPU-first bounded image operations. These are not neural super-resolution or HDR fusion. */
internal object CameraImageMath {
    fun luma(pixel: Int): Int = (77 * (pixel ushr 16 and 255) + 150 * (pixel ushr 8 and 255) + 29 * (pixel and 255)) ushr 8
    fun histogram(pixels: IntArray): IntArray = IntArray(256).also { h -> pixels.forEach { h[luma(it)]++ } }
    fun percentile(h: IntArray, fraction: Double): Int {
        require(h.size == 256 && fraction in 0.0..1.0)
        val total = h.sum()
        if (total == 0) return 0
        val target = max(1, ceil(total * fraction).toInt())
        var sum = 0
        for (i in h.indices) { sum += h[i]; if (sum >= target) return i }
        return 255
    }
    fun otsu(h: IntArray): Int {
        val total = h.sum().toLong()
        if (total == 0L) return 127
        val sum = h.indices.sumOf { it.toLong() * h[it] }
        var left = 0L
        var weighted = 0L
        var best = -1.0
        var threshold = 127
        for (i in 0..254) {
            left += h[i]
            weighted += i.toLong() * h[i]
            val right = total - left
            if (left == 0L || right == 0L) continue
            val delta = weighted.toDouble() / left - (sum - weighted).toDouble() / right
            val score = left.toDouble() * right * delta * delta
            if (score > best) { best = score; threshold = i }
        }
        return threshold
    }
    fun metrics(pixels: IntArray, width: Int, height: Int): CameraImageMetrics {
        require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong())
        val h = histogram(pixels)
        val mean = h.indices.sumOf { it.toLong() * h[it] }.toDouble() / pixels.size
        val variance = h.indices.sumOf { (it - mean).pow(2) * h[it] } / pixels.size
        val clipped = (h.take(5).sum() + h.takeLast(5).sum()).toDouble() / pixels.size
        var edges = 0L
        var n = 0L
        for (y in 0 until height step 2) for (x in 0 until width - 1 step 2) {
            val p = y * width + x
            edges += abs(luma(pixels[p]) - luma(pixels[p + 1]))
            n++
        }
        return CameraImageMetrics((mean * 100 / 255).roundToInt(),
            (sqrt(variance) * 100 / 127.5).roundToInt(),
            (clipped * 100).roundToInt(), if (n == 0L) 0 else (edges.toDouble() * 100 / n / 255).roundToInt())
    }
    /** Same four-neighbor kernel, with only three source rows resident. */
    fun transformRow(previous:IntArray?,current:IntArray,next:IntArray?,output:IntArray,effect:CameraImageEffect,low:Int,high:Int,threshold:Int){
        require(output.size==current.size && (previous==null||previous.size==current.size) && (next==null||next.size==current.size))
        for(x in current.indices){
            val detail=if(previous!=null&&next!=null&&x>0&&x<current.lastIndex)
                luma(current[x])-(luma(current[x-1])+luma(current[x+1])+luma(previous[x])+luma(next[x]))/4 else 0
            output[x]=transform(current[x],effect,low,high,threshold,detail)
        }
    }
    fun transform(pixel: Int, effect: CameraImageEffect, low: Int, high: Int, threshold: Int, detail: Int = 0): Int {
        val y = luma(pixel)
        fun gray(v: Int): Int = 0xff000000.toInt() or (v shl 16) or (v shl 8) or v
        if (effect == CameraImageEffect.DOCUMENT) return gray(if (y > threshold) 255 else 0)
        if (effect == CameraImageEffect.MONO) return gray(y)
        val range = max(64, high - low)
        val stretch = ((y - low) * 255f / range).coerceIn(0f, 255f)
        val correction = ((stretch - y) * 0.55f + detail.coerceIn(-24, 24) * 0.35f).roundToInt()
        fun channel(shift: Int): Int = ((pixel ushr shift and 255) + correction).coerceIn(0, 255)
        return 0xff000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}

/** Conservative working-set estimates, not device-class or fixed megapixel admission. */
internal object CameraWorkingSet {
    fun bytes(width:Int,height:Int,bytesPerPixel:Long,extra:Long=0):Long {
        require(width in 1..32000&&height in 1..32000&&bytesPerPixel>0&&extra>=0)
        return Math.addExact(Math.multiplyExact(width.toLong()*height,bytesPerPixel),extra)
    }
    fun available(context:Context):Long {
        val mem=ActivityManager.MemoryInfo().also{context.getSystemService(ActivityManager::class.java).getMemoryInfo(it)}
        return if(mem.lowMemory)0 else (mem.availMem-mem.threshold).coerceAtLeast(0)
    }
    fun requireBytes(context:Context,needed:Long){
        require(needed>0&&needed<=available(context)){"Insufficient memory for requested resolution; original preserved"}
        require(context.getSystemService(PowerManager::class.java).currentThermalStatus<PowerManager.THERMAL_STATUS_SEVERE){"Device too hot"}
    }
}
internal object CameraImagePipeline {
    internal fun decode(context: Context, uri: Uri, maxEdge: Int, maxPixels: Long): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            require(w in 1..32000 && h in 1..32000) { "Dimensi imej tidak sah." }
            val factor = minOf(1.0, maxEdge.toDouble() / max(w, h), sqrt(maxPixels.toDouble() / (w.toLong() * h)))
            decoder.setTargetSize(max(1, (w * factor).toInt()), max(1, (h * factor).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    /** Output operations never silently resize. Refuse only when the working set exceeds measured memory. */
    internal fun decodeFullResolution(context:Context,uri:Uri,bytesPerPixel:Long=16L,extra:Long=0,scale:Int=1):Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)){decoder,info,_->
            val w=info.size.width;val h=info.size.height
            require(w in 1..32000&&h in 1..32000){"Invalid image dimensions"}
            require(scale>0&&w.toLong()*scale<=65535&&h.toLong()*scale<=65535){"Output exceeds JPEG dimensions"}
            require(w.toLong()*h*scale*scale<=Int.MAX_VALUE/4L){"Output exceeds bitmap allocation range"}
            CameraWorkingSet.requireBytes(context,CameraWorkingSet.bytes(w,h,bytesPerPixel,extra+w*16L))
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        }

    suspend fun preview(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) { decode(context, uri, 1600, 2_560_000) }
    suspend fun inspect(context: Context, uri: Uri): CameraImageMetrics = withContext(Dispatchers.Default) {
        val bitmap = decode(context, uri, 640, 409_600)
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            CameraImageMath.metrics(pixels, bitmap.width, bitmap.height)
        } finally { bitmap.recycle() }
    }
    suspend fun process(context: Context, uri: Uri, effect: CameraImageEffect, destination: File) = withContext(Dispatchers.Default) {
        val power = context.getSystemService(PowerManager::class.java)
        require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
        val activity = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }
        require(!memory.lowMemory) { "Memori tersedia tidak mencukupi." }
        if (effect == CameraImageEffect.VULKAN_SR || effect == CameraImageEffect.HALIDE) {
            CameraAccelerators.process(context,uri,effect,destination)
            return@withContext
        }
        if (effect == CameraImageEffect.SUBJECT_BLUR || effect == CameraImageEffect.SUBJECT_MONO) {
            CameraSubjectEffects.process(context,uri,effect,destination)
            return@withContext
        }
        if (effect == CameraImageEffect.ESRGAN || effect == CameraImageEffect.ESRGAN_UPSCALE) {
            CameraEsrgan.process(context, uri, destination, effect == CameraImageEffect.ESRGAN_UPSCALE)
            return@withContext
        }
        if (effect == CameraImageEffect.NEURAL) {
            CameraNeuralUpscale.process(context, uri, destination)
            return@withContext
        }
        if (effect == CameraImageEffect.RESTORE || effect == CameraImageEffect.PERSPECTIVE) {
            CameraAdvancedVision.process(context, uri, effect, destination)
            return@withContext
        }
        val bitmap = decodeFullResolution(context, uri)
        try {
            val w = bitmap.width
            val h = bitmap.height
            val histogram=IntArray(256)
            var previous=IntArray(w);var current=IntArray(w);var next=IntArray(w)
            val row=IntArray(w)
            for(y in 0 until h){
                currentCoroutineContext().ensureActive()
                bitmap.getPixels(current,0,w,0,y,w,1)
                for(pixel in current)histogram[CameraImageMath.luma(pixel)]++
            }
            val low = CameraImageMath.percentile(histogram, 0.01)
            val high = CameraImageMath.percentile(histogram, 0.99)
            val threshold = CameraImageMath.otsu(histogram)
            bitmap.getPixels(current,0,w,0,0,w,1)
            if(h>1)bitmap.getPixels(next,0,w,0,1,w,1)
            // Source pixels stay immutable; only the three rows required by the kernel are retained.
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                for (y in 0 until h) {
                    currentCoroutineContext().ensureActive()
                    if (y % 128 == 0) require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
                    CameraImageMath.transformRow(previous.takeIf{y>0},current,next.takeIf{y<h-1},row,effect,low,high,threshold)
                    out.setPixels(row, 0, w, 0, y, w, 1)
                    val reuse=previous;previous=current;current=next;next=reuse
                    if(y+2<h)bitmap.getPixels(next,0,w,0,y+2,w,1)
                }
                destination.outputStream().use { check(out.compress(Bitmap.CompressFormat.JPEG, 96, it)) }
            } finally { out.recycle() }
        } catch (failure: Throwable) { destination.delete(); throw failure }
        finally { bitmap.recycle() }
    }
}
