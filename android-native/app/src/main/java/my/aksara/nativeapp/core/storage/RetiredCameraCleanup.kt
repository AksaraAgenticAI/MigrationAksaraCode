package my.aksara.nativeapp.core.storage

import android.content.Context
import java.io.File

/**
 * One-time upgrade cleanup for the retired Camera Vision: its diagnostic log and capture cache.
 * Reference photos a person saved in Camera Vision are theirs and are never touched.
 */
internal object RetiredCameraCleanup {
    private const val DONE = "retired-camera-vision-v1"

    fun run(context: Context) {
        val app = context.applicationContext
        val marker = app.getSharedPreferences("aksara_upgrade_v1", Context.MODE_PRIVATE)
        if (marker.getBoolean(DONE, false)) return
        for (folder in listOf(app.filesDir, app.cacheDir)) runCatching {
            File(folder, "camera-vision").apply { listFiles()?.filter(File::isFile)?.forEach(File::delete) }.delete()
        }
        marker.edit().putBoolean(DONE, true).apply()
    }
}
