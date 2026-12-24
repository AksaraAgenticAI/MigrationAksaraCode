package my.aksara.nativeapp.core.storage

import android.app.NotificationManager
import android.content.Context
import java.io.File

/**
 * One-time upgrade cleanup for the retired Music Player, Video Editor and Camera Vision.
 *
 * Removes only app-private state those features owned exclusively: the music preference/discovery caches, the
 * Media3 "Now playing" notification channel created by the retired MediaSessionService, and unfinished
 * temporary editor exports in the app cache, and Camera Vision's diagnostic log and capture cache. User-owned media (picked audio, imported clips, exported videos in
 * shared storage, saved project files chosen through the system picker, reference photos saved in Camera Vision) is
 * never touched.
 */
internal object RetiredMediaCleanup {
    private const val DONE = "retired-media-cleanup-v1"
    private const val CAMERA_DONE = "retired-camera-vision-v1"
    internal val preferenceFiles = listOf("aksara_music_preferences", "aksara_music_discovery_v3")
    /** Media3 DefaultMediaNotificationProvider channel id used only by the retired music session. */
    internal const val MEDIA_SESSION_CHANNEL = "default_channel_id"

    /** Retired editor temporary exports in cacheDir ("aksara-edit-<epoch>.mp4"). */
    internal fun isRetiredEditorTemp(name: String): Boolean =
        name.startsWith("aksara-edit-") && name.endsWith(".mp4") &&
            name.removePrefix("aksara-edit-").removeSuffix(".mp4").all(Char::isDigit)

    fun run(context: Context) {
        val app = context.applicationContext
        val marker = app.getSharedPreferences("aksara_upgrade_v1", Context.MODE_PRIVATE)
        if (!marker.getBoolean(CAMERA_DONE, false)) {
            for (folder in listOf(app.filesDir, app.cacheDir)) runCatching {
                File(folder, "camera-vision").apply { listFiles()?.filter(File::isFile)?.forEach(File::delete) }.delete()
            }
            marker.edit().putBoolean(CAMERA_DONE, true).apply()
        }
        if (marker.getBoolean(DONE, false)) return
        preferenceFiles.forEach { name -> runCatching { app.deleteSharedPreferences(name) } }
        runCatching { app.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(MEDIA_SESSION_CHANNEL) }
        runCatching {
            app.cacheDir.listFiles()?.filter { it.isFile && isRetiredEditorTemp(it.name) }?.forEach(File::delete)
        }
        marker.edit().putBoolean(DONE, true).apply()
    }
}
