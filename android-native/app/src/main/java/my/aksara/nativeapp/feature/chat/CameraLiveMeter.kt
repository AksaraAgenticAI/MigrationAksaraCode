package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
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

/** Meter at 2 Hz; optional object inference at most every 1.5 seconds. No retained frames or upload. */
internal class CameraLiveMeter(context: Context, private val onSample: (CameraLiveQuality) -> Unit,
    private val onObjects: ((List<String>) -> Unit)? = null, private val onVisionError: ((Throwable) -> Unit)? = null,
    private val onFocus: ((CameraFocusKey?) -> Unit)? = null,
    private val focusActive:()->Boolean={true},private val onDepthError:((Throwable)->Unit)?=null,
    private val depthActive: () -> Boolean = { false }, private val onDepthFrame: ((Bitmap) -> Unit)? = null,
    private val faceActive:()->Boolean={false},private val onFace:((CameraFaceRegion?)->Unit)?=null
) : ImageAnalysis.Analyzer, AutoCloseable {
    private val app = context.applicationContext
    private var detector: ObjectDetector? = null
    private var objectFailed = false
    private var lastObjectSample = 0L
    private var lastDepthSample=0L
    private var lastFaceSample=0L
    private val tracks = CameraRegionTracker()
    private var targetId:Int?=null
    @Volatile private var stopped = false
    fun stop() { stopped = true }
    override fun close() { stopped = true; detector?.close(); detector = null }
    private val power = context.applicationContext.getSystemService(PowerManager::class.java)
    private var lastSample = 0L
    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            if (stopped || now - lastSample < 500 || power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) return
            lastSample = now
            val plane = image.planes.firstOrNull() ?: return
            val rect = image.cropRect
            CameraLiveMath.sample(plane.buffer, plane.rowStride, plane.pixelStride,
                rect.left, rect.top, rect.width(), rect.height())?.let(onSample)
            if(faceActive()&&onFace!=null&&!stopped&&now-lastFaceSample>=750L){
                lastFaceSample=now
                try{
                    val frame=image.toBitmap()
                    try{
                        val rotation=image.imageInfo.rotationDegrees
                        val upright=if(rotation==0)frame else Bitmap.createBitmap(frame,0,0,frame.width,frame.height,Matrix().apply{postRotate(rotation.toFloat())},true)
                        try{if(!stopped)onFace.invoke(CameraDirector.detect(upright,now*1000L))}finally{if(upright!==frame)upright.recycle()}
                    }finally{frame.recycle()}
                }catch(_:Exception){if(!stopped)onFace.invoke(null)}
            }
            val depth=depthActive()
            if(depth && onDepthFrame!=null && !stopped && now-lastDepthSample>=750L){
                lastDepthSample=now
                try{
                    val frame=image.toBitmap()
                    var upright:Bitmap?=null
                    try{
                        val rotation=image.imageInfo.rotationDegrees
                        upright=if(rotation==0)frame else Bitmap.createBitmap(frame,0,0,frame.width,frame.height,Matrix().apply{postRotate(rotation.toFloat())},true)
                        val source=requireNotNull(upright)
                        val sample=Bitmap.createScaledBitmap(source,518,518,true)
                        val owned=if(sample===source)requireNotNull(sample.copy(Bitmap.Config.ARGB_8888,false)) else sample
                        if(stopped || !depthActive())owned.recycle() else onDepthFrame.invoke(owned)
                    }finally{if(upright!=null&&upright!==frame)upright.recycle();frame.recycle()}
                }catch(failure:Exception){if(!stopped)onDepthError?.invoke(failure)}
                catch(failure:LinkageError){if(!stopped)onDepthError?.invoke(failure)}
            }
            if ((onObjects != null || onFocus!=null && focusActive() && !depth) && !objectFailed && !stopped && now-lastObjectSample >= (if(onFocus!=null)750L else 1500L)) {
                lastObjectSample = now
                try {
                    val active = detector ?: CameraObjectVision.open(app).also { detector = it }
                    val source = image.toBitmap()
                    try {
                        val rotation = image.imageInfo.rotationDegrees
                        val upright = if (rotation == 0) source else Bitmap.createBitmap(source,0,0,source.width,source.height,
                            Matrix().apply { postRotate(rotation.toFloat()) },true)
                        try {
                            val input = BitmapImageBuilder(upright).build()
                            try {
                                val detections = active.detect(input).detections().mapNotNull { d ->
                                    val cat = d.categories().maxByOrNull { it.score() } ?: return@mapNotNull null
                                    val b = d.boundingBox()
                                    val box = CameraTrackBox(b.left/upright.width,b.top/upright.height,b.right/upright.width,b.bottom/upright.height)
                                    if (!box.valid) null else CameraTrackDetection(cat.categoryName(),box,cat.score())
                                }
                                val current=tracks.update(detections)
                                val labels = current.take(5).map { it.label + " #" + it.id }
                                if (!stopped) {
                                    onObjects?.invoke(labels)
                                    if(onFocus!=null&&focusActive()){
                                        val target=current.firstOrNull{it.id==targetId}?:current.firstOrNull()
                                        targetId=target?.id
                                        onFocus.invoke(target?.box?.let{box->
                                            CameraFocusKey(now*1000L,((box.left+box.right)/2).coerceIn(0f,1f),(1f-(box.top+box.bottom)/2).coerceIn(0f,1f),
                                                ((box.right-box.left)*.7f).coerceIn(.06f,.9f),((box.bottom-box.top)*.7f).coerceIn(.06f,.9f))
                                        })
                                    }
                                }
                            } finally { input.close() }
                        } finally { if (upright !== source) upright.recycle() }
                    } finally { source.recycle() }
                } catch (failure: Exception) {
                    objectFailed = true
                    if (!stopped) onVisionError?.invoke(failure)
                } catch (failure: LinkageError) {
                    objectFailed = true
                    if (!stopped) onVisionError?.invoke(failure)
                }
            }
        } finally { image.close() }
    }
}
