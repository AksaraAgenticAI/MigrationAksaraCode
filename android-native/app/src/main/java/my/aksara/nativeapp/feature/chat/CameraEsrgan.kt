package my.aksara.nativeapp.feature.chat

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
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
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.*

internal object CameraEsrganMath {
    fun channel(v: Float): Int {
        require(v.isFinite()) { "Nonfinite neural output" }
        return (v.coerceIn(0f,1f)*255f).roundToInt()
    }
    fun index(nhwc: Boolean, side: Int, x: Int, y: Int, c: Int): Int =
        if (nhwc) (y*side+x)*3+c else c*side*side+y*side+x
}

/** Pinned Real-ESRGAN general-x4v3, CPU inference. No invented GPU acceleration. */
internal object CameraEsrgan {
    private const val TILE = 128
    private const val PAD = 16
    private const val CORE = TILE-2*PAD
    private const val OUT = TILE*4
    private const val ASSET = "camera-neural/Real-ESRGAN-General-x4v3.onnx"
    private const val HASH = "bea98dff749104082449888501454b85a05ace135c89249599caec7ef2dace23"
    private fun layout(shape: LongArray, side: Int): Boolean {
        if (shape.contentEquals(longArrayOf(1,3,side.toLong(),side.toLong()))) return false
        if (shape.contentEquals(longArrayOf(1,side.toLong(),side.toLong(),3))) return true
        error("Unsupported ESRGAN tensor shape")
    }
    suspend fun process(context: Context,uri: Uri,destination: File,upscale: Boolean) = withContext(Dispatchers.Default) {
        val power = context.getSystemService(PowerManager::class.java)
        fun guard() {
            require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
            val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            require(!memory.lowMemory && memory.availMem >= 384L*1024*1024) { "Memori tidak mencukupi." }
        }
        guard()
        val model = context.assets.open(ASSET).use { it.readBytes() }
        check(MessageDigest.getInstance("SHA-256").digest(model).joinToString("") { "%02x".format(it.toInt() and 255) } == HASH)
        val source = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder,info,_ ->
            val w = info.size.width; val h = info.size.height
            val limit = if (upscale) 750_000L else 8_000_000L
            require(w in 1..4096 && h in 1..4096 && w.toLong()*h <= limit) {
                if (upscale) "AI 4x memerlukan imej maksimum 0.75 MP." else "AI Restore memerlukan imej maksimum 8 MP."
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        try {
            val w = source.width; val h = source.height; val scale = if (upscale) 4 else 1
            val output = Bitmap.createBitmap(w*scale,h*scale,Bitmap.Config.ARGB_8888)
            try {
                val env = OrtEnvironment.getEnvironment()
                OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(2)
                    env.createSession(model,options).use { session ->
                        val inputName = session.inputNames.single()
                        val shape = (session.inputInfo[inputName]?.info as? TensorInfo)?.shape ?: error("ESRGAN input missing")
                        val nhwc = layout(shape,TILE)
                        val patch = FloatArray(TILE*TILE*3)
                        val sourceRow = IntArray(w)
                        val row = IntArray(CORE*scale)
                        for (y0 in 0 until h step CORE) for (x0 in 0 until w step CORE) {
                            currentCoroutineContext().ensureActive(); guard()
                            for (y in 0 until TILE) {
                                val sy = (y0+y-PAD).coerceIn(0,h-1)
                                source.getPixels(sourceRow,0,w,0,sy,w,1)
                                for (x in 0 until TILE) {
                                    val p = sourceRow[(x0+x-PAD).coerceIn(0,w-1)]
                                    for (c in 0..2) patch[CameraEsrganMath.index(nhwc,TILE,x,y,c)] = (p ushr (16-8*c) and 255)/255f
                                }
                            }
                            OnnxTensor.createTensor(env,FloatBuffer.wrap(patch),shape).use { tensor ->
                                session.run(mapOf(inputName to tensor)).use { result ->
                                    val t = result[0] as? OnnxTensor ?: error("ESRGAN output missing")
                                    val outLayout = layout((t.info as TensorInfo).shape,OUT)
                                    val values = t.floatBuffer
                                    check(values.remaining() == 3*OUT*OUT)
                                    val origin = values.position()
                                    val width = min(CORE,w-x0)*scale
                                    val height = min(CORE,h-y0)*scale
                                    val stride = 4/scale
                                    for (y in 0 until height) {
                                        currentCoroutineContext().ensureActive()
                                        for (x in 0 until width) {
                                            var pixel = 0xff000000.toInt()
                                            for (c in 0..2) {
                                                var sum = 0f
                                                for (dy in 0 until stride) for (dx in 0 until stride) {
                                                    val px = PAD*4+x*stride+dx; val py = PAD*4+y*stride+dy
                                                    sum += values.get(origin+CameraEsrganMath.index(outLayout,OUT,px,py,c))
                                                }
                                                pixel = pixel or (CameraEsrganMath.channel(sum/(stride*stride)) shl (16-c*8))
                                            }
                                            row[x] = pixel
                                        }
                                        output.setPixels(row,0,width,x0*scale,y0*scale+y,width,1)
                                    }
                                }
                            }
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                destination.outputStream().use { check(output.compress(Bitmap.CompressFormat.JPEG,96,it)) }
            } finally { output.recycle() }
        } catch (failure: Throwable) { destination.delete(); throw failure }
        finally { source.recycle() }
    }
}
