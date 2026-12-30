package my.aksara.nativeapp.feature.chat

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.backgroundUiLabel

/** Visible, user-stoppable runtime lease, separate from the bounded chat request service. */
class AksaraRuntimeService : Service() {
    companion object {
        private const val CHANNEL = "aksara_runtime_continuity"
        private const val ID = 6112
        private const val STOP = "my.aksara.nativeapp.RUNTIME_STOP"
        private var instance: AksaraRuntimeService? = null
        private val lease = CortexRuntimeLease()
        private var pendingStart = false
        internal var stopTerminal: (() -> Unit)? = null

        /** Main-thread snapshots from the real Cortex owner, including its cleanup. */
        internal fun update(context: Context, sessions: Int, operations: Int) {
            if (!lease.update(sessions, operations)) {
                instance?.retire()
                return
            }
            instance?.let { it.refresh(); return }
            if (pendingStart) return
            pendingStart = true
            runCatching { context.startForegroundService(Intent(context, AksaraRuntimeService::class.java)) }
                .onFailure {
                    pendingStart = false
                    android.util.Log.w("AksaraRuntime", "Foreground start unavailable", it)
                }
        }
    }
    private var latestStartId = 0
    private fun retire() {
        if (instance === this) instance = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(latestStartId)
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStartId = startId
        if (intent?.action == STOP) {
            lease.stop()
            stopTerminal?.invoke()
            retire()
            return START_NOT_STICKY
        }
        pendingStart = false
        try {
            UnifiedNotificationEngine.ensureChannel(this,CHANNEL,backgroundUiLabel(this,"Aksara · Runtime","Aksara · Runtime"),NotificationManager.IMPORTANCE_LOW,backgroundUiLabel(this,"Visible background session for Cortex","Sesi latar yang kelihatan untuk Cortex"))
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID, notification())
            instance = this
            // A start promoted to foreground after its holder already finished (for example an installation that
            // failed at once) must not leave a lease nobody holds.
            if (!lease.wanted) retire()
        } catch (e: Exception) {
            android.util.Log.w("AksaraRuntime", "Cannot keep foreground lease", e)
            retire()
        }
        return START_NOT_STICKY
    }
    private fun notification(): Notification {
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java)
            .addFlags(my.aksara.look.AksaraHome.KEEP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, ID + 1, Intent(this, AksaraRuntimeService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val count = lease.sessions
        val state = if (count > 0) backgroundUiLabel(this, "Cortex Engine · $count active "+if(count==1)"session" else "sessions", "Cortex Engine · $count sesi aktif")
            else backgroundUiLabel(this,"Cortex Engine · working","Cortex Engine · sedang bekerja")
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
        super.onDestroy()
    }
}
