package my.aksara.nativeapp.feature.chat

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.R

/** Visible, user-stoppable runtime lease, separate from the bounded chat request service. */
class AksaraRuntimeService : Service() {
    companion object {
        private const val CHANNEL = "aksara_runtime_continuity"
        private const val ID = 6112
        private const val STOP = "my.aksara.nativeapp.RUNTIME_STOP"
        @Volatile private var instance: AksaraRuntimeService? = null
        @Volatile private var terminalCount = 0
        internal var stopTerminal: (() -> Unit)? = null
        internal fun start(context: Context) {
            if (!BuildConfig.CORTEX_PREVIEW || instance != null) return
            runCatching { context.startForegroundService(Intent(context, AksaraRuntimeService::class.java)) }
                .onFailure { android.util.Log.w("AksaraRuntime", "Foreground start unavailable", it) }
        }
        internal fun updateTerminal(active: Boolean) = updateTerminalCount(if(active) 1 else 0)
        internal fun updateTerminalCount(count: Int) {
            terminalCount = count.coerceAtLeast(0)
            instance?.let { service -> Handler(Looper.getMainLooper()).post { service.refresh() } }
        }
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            stopTerminal?.invoke()
            terminalCount = 0
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Aksara AI · Runtime", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Visible background session for Aksara Linux"
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                setShowBadge(false)
            })
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID, notification())
            instance = this
        } catch (e: Exception) {
            android.util.Log.w("AksaraRuntime", "Cannot keep foreground lease", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, ID + 1, Intent(this, AksaraRuntimeService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val state = if (terminalCount > 0) "Cortex Engine · $terminalCount sesi aktif" else "Adaptive AI · Cortex standby"
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.aksara_runtime_status)
            .setColor(0xFFD9B579.toInt())
            .setContentTitle("Aksara A.I. · Runtime")
            .setContentText(state)
            .setSubText("Background session")
            .setStyle(Notification.BigTextStyle().bigText("$state\nRuntime tersedia. Android boleh menghentikan proses jika sumber terhad."))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "Stop runtime", stop).build()).build()
    }
    private fun refresh() {
        if (instance === this) runCatching { getSystemService(NotificationManager::class.java).notify(ID, notification()) }
    }
    override fun onDestroy() {
        if (instance === this) instance = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
