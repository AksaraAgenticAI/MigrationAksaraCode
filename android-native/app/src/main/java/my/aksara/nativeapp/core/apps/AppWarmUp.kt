package my.aksara.nativeapp.core.apps

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Looper
import my.aksara.look.AksaraWallpaper
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import kotlinx.coroutines.delay

/**
 * Weather and Poems open at once because Aksara's own process is already running. Mochy, Stream, Browser, Warden and
 * Editor have a process each, and starting it was most of the wait. This starts it before the card is touched.
 */
internal object AppWarmUp {
    /** One service in each app's process. It does nothing but let Android start that process. */
    private val services = mapOf<String, Class<out WarmUpService>>(
        "music" to WarmMusic::class.java, "streaming" to WarmStream::class.java, "browser" to WarmBrowser::class.java,
        "firewall" to WarmWarden::class.java, "editor" to WarmEditor::class.java,
    )
    private const val AT_ONCE = 3
    private const val HOLD_MS = 8_000L
    private const val BETWEEN_MS = 700L
    private const val ROOM = 900L * 1024 * 1024

    private fun prefs(context: Context) = context.getSharedPreferences("aksara_apps_v1", Context.MODE_PRIVATE)

    /** Only what the person has opened is ever started for them: the last three, the latest first. */
    fun opened(context: Context, id: String) {
        if (id !in services) return
        prefs(context).edit().putString("recent", next(prefs(context).getString("recent", null), id)).apply()
    }
    fun next(recent: String?, id: String): String = (listOf(id) + recent.orEmpty().split(',').filter { it.isNotEmpty() && it != id }).take(AT_ONCE).joinToString(",")

    /** One after another, so that no two of them share the processor with what is on screen. */
    suspend fun start(context: Context) {
        val app = context.applicationContext
        for (id in prefs(app).getString("recent", null).orEmpty().split(',')) {
            val service = services[id] ?: continue
            if (!roomy(app)) return
            val connection = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, service: IBinder) = Unit
                override fun onServiceDisconnected(name: ComponentName) = Unit
            }
            // Waived priority: Android may take the process back whenever it needs the memory.
            val bound = runCatching {
                app.bindService(Intent(app, service), connection, Context.BIND_AUTO_CREATE or Context.BIND_WAIVE_PRIORITY or Context.BIND_NOT_FOREGROUND)
            }.getOrDefault(false)
            android.os.Handler(Looper.getMainLooper()).postDelayed({ runCatching { app.unbindService(connection) } }, if (bound) HOLD_MS else 0)
            delay(BETWEEN_MS)
        }
    }

    private fun roomy(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return !manager.isLowRamDevice && !memory.lowMemory && memory.availMem > ROOM
    }
}

/** By now AksaraApplication has set the app up in this process. What its first screen needs is read when the thread is free. */
internal abstract class WarmUpService(private val module: String) : Service() {
    override fun onCreate() {
        super.onCreate()
        Looper.myQueue().addIdleHandler {
            AksaraWallpaper.read()
            val screen = DashboardModules.all.first { it.id == module }.activity!!
            Thread({ runCatching { Class.forName(screen, true, classLoader) } }, "aksara-warm-up").start()
            false
        }
    }
    override fun onBind(intent: Intent?): IBinder = Binder()
}
internal class WarmMusic : WarmUpService("music")
internal class WarmStream : WarmUpService("streaming")
internal class WarmBrowser : WarmUpService("browser")
internal class WarmWarden : WarmUpService("firewall")
internal class WarmEditor : WarmUpService("editor")
