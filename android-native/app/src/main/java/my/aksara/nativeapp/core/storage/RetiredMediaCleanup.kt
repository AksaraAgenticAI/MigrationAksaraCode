package my.aksara.nativeapp.core.storage

import android.app.NotificationManager
import android.content.Context
import java.io.File

/**
 * One-time upgrade cleanup for the retired Music Player and Video Editor.
 *
 * Removes only app-private state those features owned exclusively: the music preference/discovery caches, the
 * Media3 "Now playing" notification channel created by the retired MediaSessionService, and unfinished
 * temporary editor exports in the app cache. User-owned media (picked audio, imported clips, exported videos in
 * shared storage and saved project files chosen through the system picker) is never touched.
 */
internal object RetiredMediaCleanup {
    private const val DONE = "retired-media-cleanup-v1"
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
        if (marker.getBoolean(DONE, false)) return
        preferenceFiles.forEach { name -> runCatching { app.deleteSharedPreferences(name) } }
        runCatching { app.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(MEDIA_SESSION_CHANNEL) }
        runCatching {
            app.cacheDir.listFiles()?.filter { it.isFile && isRetiredEditorTemp(it.name) }?.forEach(File::delete)
        }
        marker.edit().putBoolean(DONE, true).apply()
    }
}
