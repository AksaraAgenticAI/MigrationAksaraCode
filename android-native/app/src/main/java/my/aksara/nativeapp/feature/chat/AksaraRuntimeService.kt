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
import my.aksara.nativeapp.core.design.backgroundUiLabel

/** Visible, user-stoppable runtime lease, separate from the bounded chat request service. */
class AksaraRuntimeService : Service() {
    companion object {
        private const val CHANNEL = "aksara_runtime_continuity"
        private const val ID = 6112
        private const val STOP = "my.aksara.nativeapp.RUNTIME_STOP"
        @Volatile private var instance: AksaraRuntimeService? = null
        @Volatile private var terminalCount = 0
        /** A release requested before the service reached onStartCommand; honoured there. */
        @Volatile private var releaseRequested = false
        internal var stopTerminal: (() -> Unit)? = null
        internal fun start(context: Context) {
            if (!BuildConfig.CORTEX_PREVIEW) return
            releaseRequested = false
            if (instance != null) return
            runCatching { context.startForegroundService(Intent(context, AksaraRuntimeService::class.java)) }
                .onFailure { android.util.Log.w("AksaraRuntime", "Foreground start unavailable", it) }
        }
        /**
         * End the lease when no session holds it, for example after a failed or cancelled Cortex installation.
         * Call on the main thread. Unlike the Stop action it never stops a session.
         */
        internal fun releaseIfIdle() {
            if (terminalCount > 0) return
            val service = instance ?: run { releaseRequested = true; return }
            releaseRequested = false
            instance = null
            service.stopForeground(STOP_FOREGROUND_REMOVE)
            service.stopSelf()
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
            UnifiedNotificationEngine.ensureChannel(this,CHANNEL,backgroundUiLabel(this,"Aksara · Runtime","Aksara · Runtime"),NotificationManager.IMPORTANCE_LOW,backgroundUiLabel(this,"Visible background session for Cortex","Sesi latar yang kelihatan untuk Cortex"))
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID, notification())
            instance = this
            // A start promoted to foreground after its holder already finished (for example an installation that
            // failed at once) must not leave a lease nobody holds.
            if (releaseRequested && terminalCount == 0) releaseIfIdle()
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
        val count = terminalCount
        val state = if (count > 0) backgroundUiLabel(this, "Cortex Engine · $count active "+if(count==1)"session" else "sessions", "Cortex Engine · $count sesi aktif")
            else backgroundUiLabel(this,"Cortex standby","Cortex sedia")
        return UnifiedNotificationEngine.build(this,CHANNEL,R.drawable.aksara_runtime_status,
            "Aksara · Runtime",state,
            identity=UnifiedNotificationEngine.Identity.AKSARA,kind=UnifiedNotificationEngine.Kind.STATUS,
            ongoing=true,autoCancel=false,open=open,subText=backgroundUiLabel(this,"Background session","Sesi latar"),
            actions=listOf(UnifiedNotificationEngine.Action(my.aksara.nativeapp.R.drawable.aksara_vector_stop,backgroundUiLabel(this,"Stop runtime","Hentikan runtime"),stop)),immediate=true)
    }
    private fun refresh() {
        if (instance === this) runCatching { UnifiedNotificationEngine.notify(this,ID,notification()) }
    }
    override fun onDestroy() {
        if (instance === this) instance = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
