package my.aksara.nativeapp.core.apps

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.ApplicationStartInfo
import android.content.Context
import android.os.Build
import java.io.File
import my.aksara.nativeapp.feature.dashboard.DashboardModules

/**
 * Why Aksara or one of its apps closed, and how long it took to open. Android keeps both; they are read when the person
 * opens the page and go nowhere. For a crash Android keeps no cause, so [follow] writes down where in the code it was.
 */
internal object AppExits {
    enum class Why { CRASH, STUCK, MEMORY, RESOURCES, SYSTEM, PERSON, UPDATE }
    data class Exit(val app: String, val why: Why, val at: Long, val where: String? = null)
    data class Opening(val at: Long, val millis: Long)

    private val apps = mapOf("" to "Aksara", ":music" to "music", ":stream" to "streaming", ":browser" to "browser", ":warden" to "firewall", ":concat" to "editor")
    private const val KEEP = 8
    private const val FRAMES = 8

    /** Null for what nobody has to know, such as a process that ended its own work. */
    fun why(reason: Int): Why? = when (reason) {
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> Why.CRASH
        ApplicationExitInfo.REASON_ANR -> Why.STUCK
        ApplicationExitInfo.REASON_LOW_MEMORY -> Why.MEMORY
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> Why.RESOURCES
        ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_DEPENDENCY_DIED -> Why.SYSTEM
        ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> Why.PERSON
        REASON_PACKAGE_UPDATED -> Why.UPDATE
        else -> null
    }
    // Android 14 names it; older ones never report it.
    private const val REASON_PACKAGE_UPDATED = 16

    /** The apps are started ahead of time and let go again, so of theirs only what went wrong is shown. */
    fun shown(process: String, why: Why): String? {
        val app = apps[process] ?: return null
        return app.takeIf { process.isEmpty() || why == Why.CRASH || why == Why.STUCK || why == Why.RESOURCES }
    }

    fun read(context: Context, limit: Int = 12): List<Exit> {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        return manager.getHistoricalProcessExitReasons(null, 0, 0).mapNotNull { info ->
            val why = why(info.reason) ?: return@mapNotNull null
            val id = shown(info.processName.removePrefix(context.packageName), why) ?: return@mapNotNull null
            val app = DashboardModules.all.firstOrNull { it.id == id }?.primary ?: id
            Exit(app, why, info.timestamp, if (why == Why.CRASH) runCatching { note(context, info.pid, info.timestamp) }.getOrNull() else null)
        }.take(limit)
    }

    /** Only openings from nothing up to the first picture, which is what a person waits for. */
    fun openings(context: Context, limit: Int = 5): List<Opening> {
        if (Build.VERSION.SDK_INT < 35) return emptyList()
        val manager = context.getSystemService(ActivityManager::class.java) ?: return emptyList()
        return manager.getHistoricalProcessStartReasons(0).filter {
            it.processName == context.packageName && it.startType == ApplicationStartInfo.START_TYPE_COLD
        }.mapNotNull {
            val times = it.startupTimestamps
            opening(times[ApplicationStartInfo.START_TIMESTAMP_LAUNCH], times[ApplicationStartInfo.START_TIMESTAMP_FIRST_FRAME],
                System.currentTimeMillis(), android.os.SystemClock.elapsedRealtimeNanos())
        }.take(limit)
    }
    /** Both times count from boot in nanoseconds. A record without a picture, or from before the last boot, says nothing. */
    fun opening(launch: Long?, picture: Long?, wall: Long, boot: Long): Opening? {
        if (launch == null || picture == null || launch <= 0L || picture <= launch || picture > boot) return null
        return Opening(wall - (boot - launch) / 1_000_000, (picture - launch) / 1_000_000)
    }

    private fun folder(context: Context) = File(context.noBackupFilesDir, "aksara_crashes")
    private fun note(context: Context, pid: Int, at: Long): String? = folder(context).listFiles().orEmpty()
        .filter { it.name.endsWith("-$pid") }.minByOrNull { kotlin.math.abs(it.lastModified() - at) }
        ?.takeIf { kotlin.math.abs(it.lastModified() - at) < 60_000L }?.readText()

    /** Kinds and places only. The message of an error can carry what somebody wrote. */
    fun describe(failure: Throwable): String = generateSequence(failure) { it.cause }.take(3).joinToString("\n") { cause ->
        val frames = cause.stackTrace
        val own = frames.firstOrNull { it.className.startsWith("my.aksara.") }
        val top = frames.take(FRAMES).let { if (own == null || own in it) it else it + own }
        cause.javaClass.name + top.joinToString("") { "\n  ${it.className}.${it.methodName}:${it.lineNumber}" }
    }

    /** [folders] is Aksara's own context: Mochy's process has folders of its own. Whoever handled a crash before still does. */
    fun follow(folders: Context) {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            runCatching {
                val folder = folder(folders).apply { mkdirs() }
                File(folder, "${System.currentTimeMillis()}-${android.os.Process.myPid()}").writeText(describe(failure))
                folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(KEEP).forEach { it.delete() }
            }
            next?.uncaughtException(thread, failure)
        }
    }
}
