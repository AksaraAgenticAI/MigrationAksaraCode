package my.aksara.nativeapp.feature.chat

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import androidx.annotation.Keep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Serialized native RAW demosaic. The source DNG is never modified. */
@Keep
internal object CameraRawDeveloper {
    private val lock = Mutex()
    private val ready by lazy { runCatching { System.loadLibrary("aksara_camera_raw") }.isSuccess }
    @Keep private external fun decodeNative(path: String, ev: Float, cameraWb: Boolean): IntArray?
    suspend fun develop(context: Context, source: File, output: File, ev: Float, cameraWb: Boolean) =
        withContext(Dispatchers.Default) {
            lock.withLock {
                require(ready) { "LibRaw tidak tersedia pada ABI ini." }
                require(source.isFile && source.extension == "dng" && source.length() in 1L..256L*1024*1024)
                require(source.canonicalFile.parentFile == File(context.cacheDir,"camera-vision").canonicalFile)
                require(output.canonicalFile.parentFile == source.canonicalFile.parentFile && output != source)
                require(ev.isFinite() && ev in -2f..2f)
                val power = context.getSystemService(PowerManager::class.java)
                val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
                require(!memory.lowMemory && memory.availMem >= 768L*1024*1024) { "Memori tidak mencukupi." }
                require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
                try {
                    val data = decodeNative(source.absolutePath,ev,cameraWb) ?: error("RAW development gagal.")
                    currentCoroutineContext().ensureActive()
                    require(power.currentThermalStatus < PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
                    require(data.size >= 3 && data[0] > 0 && data[1] > 0 && data[0].toLong()*data[1] == data.size.toLong()-2)
                    val bitmap = Bitmap.createBitmap(data,2,data[0],data[0],data[1],Bitmap.Config.ARGB_8888)
                    try { output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,96,it)) } }
                    finally { bitmap.recycle() }
                } catch (failure: Throwable) { output.delete(); throw failure }
            }
        }
}
