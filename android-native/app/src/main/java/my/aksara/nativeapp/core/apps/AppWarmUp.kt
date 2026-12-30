package my.aksara.nativeapp.core.apps

import android.app.ActivityManager
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.MessageQueue
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import my.aksara.look.AksaraWallpaper
import my.aksara.nativeapp.feature.dashboard.DashboardModules
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

// Internal, non-exported service protocol: no app data leaves the device.
private const val WARM_REQUEST = 1
private const val WARM_READY = 2
private const val WARM_FAILED = 3

/**
 * Warm only recently opened module processes, while the foreground workspace
 * is idle. A requested module launch never awaits this speculative pass.
 */
internal object AppWarmUp {
    private val services = mapOf<String, Class<out WarmUpService>>(
        "music" to WarmMusic::class.java, "streaming" to WarmStream::class.java, "browser" to WarmBrowser::class.java,
        "firewall" to WarmWarden::class.java, "editor" to WarmEditor::class.java,
    )
    private const val AT_ONCE = 3
    private const val HOLD_MS = 8_000L
    private const val BETWEEN_MS = 700L
    private const val ROOM = 900L * 1024 * 1024
    private val pass = Mutex()
    private var interactionAt = 0L
    private var retryAfter = 0L

    private fun prefs(context: Context) = context.getSharedPreferences("aksara_apps_v1", Context.MODE_PRIVATE)

    /** Only what the person has opened is ever started for them: the last three, the latest first. */
    fun opened(context: Context, id: String) {
        if (id !in services) return
        prefs(context).edit().putString("recent", next(prefs(context).getString("recent", null), id)).apply()
    }
    fun next(recent: String?, id: String): String = (listOf(id) + recent.orEmpty().split(',').filter { it.isNotEmpty() && it != id }).take(AT_ONCE).joinToString(",")

    /** MainActivity invokes this for real input; never delay the input itself. */
    fun interacted() { interactionAt = SystemClock.elapsedRealtime() }

    /** One owner and one outstanding binding. Wait for the remote class warm-up
     * result, not an arbitrary 700 ms guess at process-start completion. */
    suspend fun start(context: Context) = withContext(Dispatchers.Main.immediate) {
        if (!pass.tryLock()) return@withContext
        try {
            val app = context.applicationContext
            if (SystemClock.elapsedRealtime() < retryAfter) return@withContext
            val recent = withContext(Dispatchers.IO) { prefs(app).getString("recent", null).orEmpty().split(',') }
            serialWarmPass(recent.distinct().mapNotNull(services::get), before = {
                // Under continuous interaction this optional work waits, not the user's request.
                do {
                    val remaining = BETWEEN_MS - (SystemClock.elapsedRealtime() - interactionAt)
                    if (remaining > 0L) delay(remaining)
                    awaitQueueIdle()
                } while (SystemClock.elapsedRealtime() - interactionAt < BETWEEN_MS)
                withContext(Dispatchers.IO) { roomy(app) }
            }, warm = { service ->
                warmOne(app, service).also { if (it) delay(BETWEEN_MS) }
            })
        } finally { pass.unlock() }
    }

    private suspend fun awaitQueueIdle() = suspendCancellableCoroutine<Unit> { waiting ->
        val queue = Looper.myQueue()
        val idle = MessageQueue.IdleHandler { if (waiting.isActive) waiting.resume(Unit); false }
        queue.addIdleHandler(idle)
        waiting.invokeOnCancellation { Handler(Looper.getMainLooper()).post { queue.removeIdleHandler(idle) } }
    }

    private suspend fun warmOne(app: Context, service: Class<out WarmUpService>): Boolean {
        val result = CompletableDeferred<Boolean>()
        val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
            when (message.what) {
                WARM_READY -> result.complete(true)
                WARM_FAILED -> result.complete(false)
                else -> return@Handler false
            }
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                runCatching { Messenger(binder).send(Message.obtain(null, WARM_REQUEST).apply { replyTo = reply }) }
                    .onFailure { result.complete(false) }
            }
            override fun onServiceDisconnected(name: ComponentName) { result.complete(false) }
            override fun onNullBinding(name: ComponentName) { result.complete(false) }
            override fun onBindingDied(name: ComponentName) { result.complete(false) }
        }
        // Waived priority: Android can reclaim a speculative process if needed.
        val bound = runCatching {
            app.bindService(Intent(app, service), connection, Context.BIND_AUTO_CREATE or Context.BIND_WAIVE_PRIORITY or Context.BIND_NOT_FOREGROUND)
        }.getOrDefault(false)
        if (!bound) return false
        var ready = false
        try {
            ready = withTimeoutOrNull(HOLD_MS) { result.await() } == true
            return ready
        } finally {
            // A timed-out/cancelled process could still have a class initializer
            // running; stop this pass and avoid another speculative bind immediately.
            if (!ready) retryAfter = SystemClock.elapsedRealtime() + HOLD_MS
            runCatching { app.unbindService(connection) }
        }
    }

    private fun roomy(context: Context): Boolean {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return false
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        return !manager.isLowRamDevice && !memory.lowMemory && memory.availMem > ROOM && NativeResourceGovernor.allowEffects(context)
    }
}

/** Each remote process acknowledges completion of its one class warm-up. */
internal abstract class WarmUpService(private val module: String) : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var pendingIdle: MessageQueue.IdleHandler? = null
    private var working = false
    private var destroyed = false
    private var ready: Boolean? = null
    private var artworkReady = false
    private var classReady: Boolean? = null
    private val waiters = mutableListOf<Messenger>()
    private val endpoint = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what != WARM_REQUEST || message.replyTo == null) return@Handler false
        val caller = message.replyTo
        val known = ready
        if (known != null) acknowledge(caller, known)
        else {
            waiters.add(caller)
            if (!working) {
                working = true
                pendingIdle = MessageQueue.IdleHandler {
                    pendingIdle = null
                    // Wallpaper already queues its own worker and must hold
                    // its normal UI ownership; never decode on this thread.
                    val screen = runCatching {
                        AksaraWallpaper.read()
                        AksaraWallpaper.afterPendingArtwork {
                            artworkReady = true
                            maybeComplete()
                        }
                        requireNotNull(DashboardModules.all.first { it.id == module }.activity)
                    }.getOrNull()
                    if (screen == null) complete(false)
                    else Thread({
                        val success = runCatching {
                            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                            Class.forName(screen, true, classLoader)
                        }.isSuccess
                        main.post { classReady = success; maybeComplete() }
                    }, "aksara-warm-up").start()
                    false
                }
                Looper.myQueue().addIdleHandler(pendingIdle!!)
            }
        }
        true
    })
    private fun maybeComplete() {
        if (classReady == false) complete(false)
        else if (classReady == true && artworkReady) complete(true)
    }
    private fun complete(success: Boolean) {
        if (destroyed || ready != null) return
        ready = success
        waiters.forEach { acknowledge(it, success) }
        waiters.clear()
    }
    private fun acknowledge(caller: Messenger, success: Boolean) {
        runCatching { caller.send(Message.obtain(null, if (success) WARM_READY else WARM_FAILED)) }
    }
    override fun onBind(intent: Intent?): IBinder = endpoint.binder
    override fun onDestroy() {
        destroyed = true
        pendingIdle?.let { Looper.myQueue().removeIdleHandler(it) }
        pendingIdle = null
        waiters.clear()
        super.onDestroy()
    }
}
internal class WarmMusic : WarmUpService("music")
internal class WarmStream : WarmUpService("streaming")
internal class WarmBrowser : WarmUpService("browser")
internal class WarmWarden : WarmUpService("firewall")
internal class WarmEditor : WarmUpService("editor")
