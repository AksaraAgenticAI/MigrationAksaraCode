package my.aksara.nativeapp.core.apps

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import java.io.File

/**
 * When a window of Aksara was last in front, whichever of its processes it belongs to. Someone who listens to music in
 * Mochy has not left Aksara, so the Vault stays open; someone who put the phone away has, and it locks.
 */
internal object AppPresence {
    const val LOCK_AFTER_MS = 60_000L
    private const val FILE = "aksara_presence"

    /** [seen]: a window was in front. [left]: somebody came back after being away for too long. Both count from boot. */
    data class Record(val seen: Long, val left: Long)

    fun resumed(before: Record?, now: Long): Record =
        Record(now, if (before == null || now - before.seen !in 0 until LOCK_AFTER_MS) now else before.left)
    fun paused(before: Record?, now: Long): Record = Record(now, before?.left ?: now)
    /** Without a record of the whole time since [stoppedAt] nobody can say that the person stayed, so it locks. */
    fun away(record: Record?, stoppedAt: Long, now: Long): Boolean = when {
        now - stoppedAt < LOCK_AFTER_MS -> false
        record == null || record.seen > now || record.left > now -> true
        else -> now - record.seen >= LOCK_AFTER_MS || record.left > stoppedAt
    }

    private fun file(context: Context) = File(context.noBackupFilesDir, FILE)
    fun read(context: Context): Record? = runCatching {
        val (seen, left) = file(context).readText().split(' ').map(String::toLong)
        Record(seen, left)
    }.getOrNull()
    private fun write(context: Context, record: Record) {
        val target = file(context)
        // Renamed into place: a reader in another process never sees half of it. No record means that it locks.
        runCatching {
            val next = File(target.path + android.os.Process.myPid())
            next.writeText("${record.seen} ${record.left}")
            check(next.renameTo(target))
        }.onFailure { target.delete() }
    }

    /** [folders] is Aksara's own context: Mochy's process has folders of its own. */
    fun follow(application: Application, folders: Context) = application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) = write(folders, resumed(read(folders), SystemClock.elapsedRealtime()))
        override fun onActivityPaused(activity: Activity) = write(folders, paused(read(folders), SystemClock.elapsedRealtime()))
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
}
