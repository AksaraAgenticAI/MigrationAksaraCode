package my.aksara.nativeapp.feature.chat

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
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

internal object CameraNeuralMath {
    fun replaceLuma(pixel: Int, predicted: Float): Int {
        require(predicted.isFinite())
        val delta = (predicted.coerceIn(0f,1f)*255f - CameraImageMath.luma(pixel)).roundToInt()
        fun channel(shift: Int) = ((pixel ushr shift and 255)+delta).coerceIn(0,255)
        return 0xff000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }
}

/**
 * ONNX Model Zoo ESPCN-style luminance model, 3x. No new runtime, no network access.
 * 224x224 tiles with 16-pixel context and cropped output borders.
 * Deliberately rejects large originals rather than downsampling and claiming extra resolution.
 */
internal object CameraNeuralUpscale {
    private const val TILE = 224
    private const val BORDER = 16
    private const val CORE = TILE - BORDER * 2
    private const val SCALE = 3
    private const val HASH = "85f36ff88cc504a24af5e0602148bc56a8aa09a58eca8c0da2756f3e8186035e"
    suspend fun process(context: Context, uri: Uri, destination: File) = withContext(Dispatchers.Default) {
        val power = context.getSystemService(PowerManager::class.java)
        fun thermal() { require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." } }
        thermal()
        val data = context.assets.open("camera-neural/super-resolution-10.onnx").use { it.readBytes() }
        val sha = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it.toInt() and 255) }
        check(sha == HASH) { "Camera neural model checksum mismatch." }
        val source = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            require(w in 1..1024 && h in 1..1024 && w.toLong()*h <= 800_000) {
                "Neural 3x memerlukan imej resolusi rendah, maksimum 1024 piksel dan 0.8 MP."
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val w = source.width
        val h = source.height
        val ow = w*SCALE
        val oh = h*SCALE
        try {
            val pixels = IntArray(w*h)
            source.getPixels(pixels,0,w,0,0,w,h)
            // Use platform filtered scaling for chroma; the ONNX graph predicts luminance.
            val output = Bitmap.createScaledBitmap(source,ow,oh,true).let { scaled ->
                if (scaled.isMutable) scaled else {
                    try { scaled.copy(Bitmap.Config.ARGB_8888,true) ?: error("Bitmap allocation failed") }
                    finally { if (scaled !== source) scaled.recycle() }
                }
            }
            try {
                val environment = OrtEnvironment.getEnvironment()
                OrtSession.SessionOptions().use { options ->
                    options.setIntraOpNumThreads(2)
                    environment.createSession(data, options).use { session ->
                        val input = session.inputNames.single()
                        val row = IntArray(CORE*SCALE)
                        val patch = FloatArray(TILE*TILE)
                        for (y0 in 0 until h step CORE) for (x0 in 0 until w step CORE) {
                            currentCoroutineContext().ensureActive()
                            thermal()
                            for (y in 0 until TILE) for (x in 0 until TILE) {
                                val sy = (y0+y-BORDER).coerceIn(0,h-1)
                                val sx = (x0+x-BORDER).coerceIn(0,w-1)
                                patch[y*TILE+x] = CameraImageMath.luma(pixels[sy*w+sx])/255f
                            }
                            OnnxTensor.createTensor(environment,FloatBuffer.wrap(patch),longArrayOf(1,1,TILE.toLong(),TILE.toLong())).use { tensor ->
                                session.run(mapOf(input to tensor)).use { result ->
                                    val prediction = result[0] as? OnnxTensor ?: error("Invalid neural output")
                                    val values = prediction.floatBuffer
                                    val outTile = TILE*SCALE
                                    check(values.remaining() == outTile*outTile) { "Unexpected neural output shape." }
                                    val origin = values.position()
                                    val width = min(CORE,w-x0)*SCALE
                                    val height = min(CORE,h-y0)*SCALE
                                    for (y in 0 until height) {
                                        currentCoroutineContext().ensureActive()
                                        val oy = y0*SCALE+y
                                        val ox = x0*SCALE
                                        output.getPixels(row,0,width,ox,oy,width,1)
                                        for (x in 0 until width) {
                                            val v = values.get(origin+(y+BORDER*SCALE)*outTile+x+BORDER*SCALE)
                                            row[x] = CameraNeuralMath.replaceLuma(row[x],v)
                                        }
                                        output.setPixels(row,0,width,ox,oy,width,1)
                                    }
                                }
                            }
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                destination.outputStream().use { check(output.compress(Bitmap.CompressFormat.JPEG,96,it)) }
            } finally { if (output !== source) output.recycle() }
        } catch (failure: Throwable) { destination.delete(); throw failure }
        finally { source.recycle() }
    }
}
