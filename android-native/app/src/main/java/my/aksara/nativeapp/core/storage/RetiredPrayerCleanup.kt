package my.aksara.nativeapp.core.storage

import android.app.NotificationManager
import android.content.Context
import androidx.work.WorkManager
import java.io.File

/**
 * One-time upgrade cleanup for the retired prayer notifications: their choices, channels, waiting work and the copies
 * Aksara made of the azan recordings. The person's own audio files are elsewhere and are never touched. The timetable
 * of Today and the widget, and a zone chosen by hand, stay.
 */
internal object RetiredPrayerCleanup {
    private const val DONE = "retired-prayer-alarms-v1"

    fun run(context: Context) {
        val app = context.applicationContext
        val marker = app.getSharedPreferences("aksara_upgrade_v1", Context.MODE_PRIVATE)
        if (marker.getBoolean(DONE, false)) return
        if (!removeRecordings(app.filesDir)) return
        runCatching { WorkManager.getInstance(app).cancelUniqueWork("aksara-prayer-timetable") }
        runCatching { app.deleteSharedPreferences("aksara_prayer_alarms") }
        runCatching {
            val notifications = app.getSystemService(NotificationManager::class.java)
            for (channel in listOf("sound", "silent", "azan")) notifications?.deleteNotificationChannel("aksara_prayer_$channel")
        }
        marker.edit().putBoolean(DONE, true).apply()
    }
    /** False while a copy is still there, so the next start tries again. */
    internal fun removeRecordings(folder: File): Boolean {
        val copies = File(folder, "prayer")
        for (name in listOf("azan", "azan-subuh", "azan.part", "azan-subuh.part")) File(copies, name).delete()
        return !copies.exists() || copies.delete()
    }
}
