package my.aksara.nativeapp.feature.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import my.aksara.engine.voice.LiveVoiceClient
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.network.InstallationToken
import my.aksara.nativeapp.core.network.SharedHttp
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import my.aksara.nativeapp.feature.dive.DiveRuntime

/** Separate, user-started ILMU voice owner for a Dive session. Existing Voice Chat keeps its own lifecycle. */
class DiveVoiceService : Service() {
    companion object {
        private const val CHANNEL = "aksara_dive_voice"
        private const val NOTIFICATION = 6191
        private const val STOP = "my.aksara.nativeapp.DIVE_VOICE_STOP"
        internal val status = MutableStateFlow("idle")
        internal val running = MutableStateFlow(false)

        internal fun start(context: Context): Boolean = try {
            // Called from the visible Settings button. The service promotes itself before opening audio.
            context.startService(Intent(context, DiveVoiceService::class.java)) != null
        } catch (_: Exception) { status.value = "Could not start Dive Voice"; false }

        internal fun stop(context: Context) {
            context.stopService(Intent(context, DiveVoiceService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var client: LiveVoiceClient? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) { DiveRuntime.stop(); stopSelf(startId); return START_NOT_STICKY }
        if (client != null) return START_NOT_STICKY
        // The button is available only while the app is visible; recheck at service admission.
        if (!DiveVoiceGate.admit(DiveRuntime.state.value.session,
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                IlmuVoiceConsent.allowed(this))) {
            status.value = "Dive Voice needs an active Dive session and microphone consent"
            stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Aksara Dive Voice", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(this, NOTIFICATION,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val stop = PendingIntent.getService(this, NOTIFICATION + 1,
                Intent(this, DiveVoiceService::class.java).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val notification = Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.aksara_runtime_status)
                .setContentTitle("Aksara Dive Deeper")
                .setContentText("ILMU Voice is active")
                .setContentIntent(open).setOngoing(true)
                .addAction(Notification.Action.Builder(R.drawable.aksara_vector_stop, "Stop Dive", stop).build())
                .build()
            startForeground(NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)

            val preferences = getSharedPreferences("aksara_voice", MODE_PRIVATE)
            val language = ilmuVoiceLanguage(restoreVoiceSpokenLanguage(preferences.getString("spoken_language", null)))
            val adapter = VoiceChatTurnAdapter(applicationContext)
            val live = LiveVoiceClient(applicationContext, BuildConfig.API_ORIGIN, SharedHttp.base,
                InstallationToken::current,
                { sent -> InstallationToken.invalidate(sent); InstallationToken.refreshAsync() })
            live.setCaptureConsent { IlmuVoiceConsent.allowed(this) }
            live.setLocalFallbackAllowed { SpeechFallbackConsent.allowed(this) }
            live.setTurnHandler { question, recent, turnLanguage, onText, onCommittedText ->
                adapter.answer(question, emptyList(), recent, "cahaya", turnLanguage,
                    false, "", emptyList(), onText, onCommittedText)
            }
            live.setSpokenLanguage(language)
            live.setVoice(selectedIlmuVoice(this))
            live.setPushToTalk(false)
            if (!VoiceCaptureOwner.lease.acquire(live)) {
                live.close(); status.value = "Microphone is in use"; stopSelf(startId)
                return START_NOT_STICKY
            }
            client = live
            live.selectAudioDevice(VoiceAudioPreferences.resolve(this))
            live.start()
            running.value = true
            scope.launch {
                live.state.collect { state ->
                    status.value = state.phase
                    NativeRuntimeBus.publish("voice.live", voiceWorkspacePhase(state))
                }
            }
            scope.launch {
                DiveRuntime.state.collect { state ->
                    if (!DiveVoiceGate.admit(state.session,
                            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                            IlmuVoiceConsent.allowed(this@DiveVoiceService))) stopSelf()
                }
            }
        } catch (_: Exception) {
            status.value = "Dive Voice could not start"
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        client?.let { live -> try { live.close() } finally { VoiceCaptureOwner.lease.release(live) } }
        client = null
        running.value = false
        NativeRuntimeBus.publish("voice.live", "idle")
        if (status.value !in setOf("Microphone is in use", "Dive Voice could not start")) status.value = "idle"
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
