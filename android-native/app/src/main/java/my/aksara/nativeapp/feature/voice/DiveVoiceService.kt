package my.aksara.nativeapp.feature.voice

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import my.aksara.engine.voice.LiveVoiceClient
import my.aksara.engine.voice.VoiceOneShotPhase
import my.aksara.engine.voice.VoiceTurnAnswer
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.MainActivity
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.network.InstallationToken
import my.aksara.nativeapp.core.network.NativeCognitivePlan
import my.aksara.nativeapp.core.network.SharedHttp
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import my.aksara.nativeapp.feature.dive.DiveAdaptivePlanner
import my.aksara.nativeapp.feature.dive.DiveRuntime
import java.util.UUID

/** One mic foreground service for the explicit, process-local Dive session. */
class DiveVoiceService : Service() {
    companion object {
        private const val CHANNEL = "aksara_dive_voice"
        private const val NOTIFICATION = 6191
        private const val START = "my.aksara.nativeapp.DIVE_VOICE_START"
        private const val STOP = "my.aksara.nativeapp.DIVE_VOICE_STOP"
        private const val TICKET = "voice_ticket"
        private const val GENERATION = "dive_generation"
        private const val BUS = "dive.voice"
        private val admission = DiveVoiceAdmission()
        private val statusMutable = MutableStateFlow("idle")
        private val runningMutable = MutableStateFlow(false)
        private val taskInputMutable = MutableStateFlow("idle")
        internal val status = statusMutable.asStateFlow()
        internal val running = runningMutable.asStateFlow()
        internal val taskInput = taskInputMutable.asStateFlow()
        private var instance: DiveVoiceService? = null // main-thread ownership only

        private fun microphone(context: Context): Boolean =
            context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        private fun unlocked(context: Context): Boolean =
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == false &&
                context.getSystemService(PowerManager::class.java)?.isInteractive == true

        private tailrec fun activity(context: Context): ComponentActivity? = when (context) {
            is ComponentActivity -> context
            is ContextWrapper -> if (context.baseContext === context) null else activity(context.baseContext)
            else -> null
        }

        private fun intent(context: Context, action: String, ticket: DiveVoiceAdmission.Ticket) =
            Intent(context, DiveVoiceService::class.java).setAction(action)
                .putExtra(TICKET, ticket.id).putExtra(GENERATION, ticket.generation)

        private fun ticket(intent: Intent?): DiveVoiceAdmission.Ticket? =
            intent?.getStringExtra(TICKET)?.takeIf { it.isNotBlank() }?.let {
                DiveVoiceAdmission.Ticket(it, intent.getLongExtra(GENERATION, -1L))
            }

        /** No background/overlay start: Android microphone FGS requires the owner-visible Activity. */
        internal fun start(context: Context): Boolean {
            if (Looper.myLooper() != Looper.getMainLooper() || admission.current() != null) return false
            val host = activity(context)
            val visible = host != null && !host.isFinishing && !host.isDestroyed &&
                host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && unlocked(context)
            val request = admission.reserve(DiveRuntime.state.value.session, microphone(context),
                IlmuVoiceConsent.allowed(context), visible) ?: run {
                statusMutable.value = "Open Aksara with an active Dive session and microphone consent"
                return false
            }
            runningMutable.value = true // includes the single reserved service launch
            statusMutable.value = "connecting"
            return try {
                // The visible Activity starts the service; it promotes itself before creating the microphone.
                if (checkNotNull(host).startService(intent(host, START, request)) == null) error("Service unavailable")
                true
            } catch (_: Exception) {
                if (admission.finish(request)) {
                    runningMutable.value = false
                    statusMutable.value = "Could not start Dive Voice"
                }
                false
            }
        }

        /** Invalidate before crossing threads. A late PCM, ASR or Start callback cannot revive the ticket. */
        internal fun stop(context: Context) {
            val request = admission.current() ?: return
            if (!admission.revoke(request)) return
            val finish: () -> Unit = {
                if (admission.current() == request) {
                    val service = instance
                    if (service?.owner == request) service.terminate(request)
                    else {
                        // Stop before onStartCommand: the queued Intent no longer has a valid ticket.
                        runCatching { context.applicationContext.stopService(Intent(context, DiveVoiceService::class.java)) }
                        if (admission.finish(request)) {
                            statusMutable.value = "idle"
                            runningMutable.value = false
                            taskInputMutable.value = "idle"
                        }
                    }
                }
            }
            if (Looper.myLooper() == Looper.getMainLooper()) finish()
            else Handler(Looper.getMainLooper()).post { finish() }
        }

        // These operate the already-authorized mic service only. No foreground service starts from an overlay.
        internal fun prepareDeviceTaskInput(context: Context): Boolean =
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.prepareDeviceInput() == true else false

        internal fun beginDeviceTaskUtterance(context: Context): Boolean =
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.beginDeviceInput() == true else false

        internal fun endDeviceTaskUtterance(context: Context) {
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.commitDeviceInput()
        }

        internal fun cancelDeviceTaskUtterance(context: Context) {
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.cancelDeviceInput()
        }

        internal fun resumeVoiceConversation(context: Context): Boolean =
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.resumeConversation() == true else false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var owner: DiveVoiceAdmission.Ticket? = null
    @Volatile private var taskTag: String? = null
    private var client: LiveVoiceClient? = null
    @Volatile private var captureAllowed = true
    private var terminating = false
    private var finalStatus = "idle"
    private var lastBus = "idle"
    private var notifiedPaused = false
    private var preferences: SharedPreferences? = null
    private var screenReceiverRegistered = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        val current = owner
        if (current != null && !IlmuVoiceConsent.allowed(this)) terminate(current, "ILMU Voice Data is off")
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) owner?.let { current ->
                captureAllowed = false
                if (admission.authorizes(current, DiveRuntime.state.value.session)) DiveRuntime.stop()
                terminate(current)
            }
        }
    }

    private fun authorized(ticket: DiveVoiceAdmission.Ticket): Boolean =
        captureAllowed && admission.authorizes(ticket, DiveRuntime.state.value.session) &&
            IlmuVoiceConsent.allowed(this) && microphone(this)

    private fun turnAllowed(ticket: DiveVoiceAdmission.Ticket): Boolean = authorized(ticket) && unlocked(this)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request = ticket(intent)
        if (intent?.action == STOP) {
            if (request != null && owner == request && admission.current() == request) {
                // Only this notification's own session can be stopped.
                if (admission.authorizes(request, DiveRuntime.state.value.session)) DiveRuntime.stop()
                terminate(request)
            } else if (owner == null && admission.current() == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (owner != null) return START_NOT_STICKY
        if (intent?.action != START || request == null || !unlocked(this) ||
            !admission.consume(request, DiveRuntime.state.value.session, microphone(this), IlmuVoiceConsent.allowed(this))) {
            if (request != null && admission.finish(request)) {
                runningMutable.value = false
                statusMutable.value = "Dive Voice admission expired"
            }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        owner = request
        instance = this
        try {
            startForeground(NOTIFICATION, notification(request), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            val prefs = getSharedPreferences("aksara_voice", MODE_PRIVATE)
            preferences = prefs
            prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
            val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, filter)
            screenReceiverRegistered = true

            val adapter = VoiceChatTurnAdapter(applicationContext)
            val planner by lazy { DiveAdaptivePlanner(applicationContext) }
            val live = LiveVoiceClient(applicationContext, BuildConfig.API_ORIGIN, SharedHttp.base,
                InstallationToken::current,
                { sent -> InstallationToken.invalidate(sent); InstallationToken.refreshAsync() })
            client = live
            if (!VoiceCaptureOwner.lease.acquire(live)) {
                terminate(request, "Microphone is in use")
                return START_NOT_STICKY
            }
            live.setCaptureConsent { authorized(request) }
            live.setLocalFallbackAllowed { authorized(request) && SpeechFallbackConsent.allowed(this) }
            live.setTurnHandler { question, recent, turnLanguage, onText, onCommittedText ->
                if (!turnAllowed(request)) throw CancellationException("Dive Voice ended")
                adapter.answer(question, emptyList(), recent, NativeCognitivePlan.savedMode(applicationContext), turnLanguage,
                    false, "", emptyList(), onText, onCommittedText)
            }
            live.setOneShotTurnHandler { tag, question, language ->
                currentCoroutineContext().ensureActive()
                if (taskTag != tag || !turnAllowed(request)) throw CancellationException("Dive voice task expired")
                // The engine tag is produced only by an explicit manual hold/release on a fresh socket.
                // No ordinary chat fallback/second model request if the armed task is refused or interrupted.
                val result = DiveRuntime.runArmedVoiceTask(question, planner, request.generation)
                currentCoroutineContext().ensureActive()
                if (taskTag != tag || !turnAllowed(request)) throw CancellationException("Dive Voice ended")
                val receipt = DiveVoiceReceipt.describe(result != null, result?.successful == true,
                    result?.cancelled == true, result?.acceptedSteps ?: 0, result?.verifiedSteps ?: 0, language)
                VoiceTurnAnswer(receipt, "aksara_local", "dive-action-receipt",
                    retainInConversation = false)
            }
            live.setSpokenLanguage(ilmuVoiceLanguage(restoreVoiceSpokenLanguage(prefs.getString("spoken_language", null))))
            live.setVoice(selectedIlmuVoice(this))
            live.setPushToTalk(false)
            live.selectAudioDevice(VoiceAudioPreferences.resolve(this))
            if (!turnAllowed(request)) {
                terminate(request, "Dive Voice admission expired")
                return START_NOT_STICKY
            }
            live.start()
            scope.launch {
                live.state.collect {
                    if (terminating) return@collect
                    val voiceState = live.state.value
                    if (!authorized(request)) {
                        terminate(request)
                        return@collect
                    }
                    if (voiceState.phase == "error") {
                        terminate(request, "Dive Voice unavailable")
                        return@collect
                    }
                    updateTaskInput(voiceState.oneShotPhase, voiceState.oneShotPaused)
                    if (notifiedPaused != voiceState.oneShotPaused) {
                        notifiedPaused = voiceState.oneShotPaused
                        runCatching { getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION, notification(request, notifiedPaused)) }
                    }
                    statusMutable.value = voiceState.phase
                    val phase = voiceWorkspacePhase(voiceState)
                    // StateFlow also carries audio levels; do not fill the runtime bus on each mic frame.
                    if (phase != lastBus) {
                        lastBus = phase
                        NativeRuntimeBus.publish(BUS, phase)
                    }
                }
            }
            scope.launch {
                DiveRuntime.state.collect {
                    if (!authorized(request)) terminate(request)
                }
            }
        } catch (_: Exception) {
            terminate(request, "Dive Voice could not start")
        }
        return START_NOT_STICKY
    }

    private fun notification(request: DiveVoiceAdmission.Ticket, parked: Boolean = false): Notification {
        val manager = requireNotNull(getSystemService(NotificationManager::class.java)) { "Notification service unavailable" }
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Aksara Dive Voice", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, NOTIFICATION,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Distinct data URI gives each immutable Stop PendingIntent its own identity, even across process recreation.
        val stop = PendingIntent.getService(this, NOTIFICATION + 1,
            intent(this, STOP, request).setData(Uri.parse("aksara-dive-stop:" + request.id)),
            PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.aksara_runtime_status)
            .setContentTitle("Aksara Dive Deeper")
            .setContentText(if (parked) "ILMU Voice paused. Resume in Aksara." else "ILMU Voice is active")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(R.drawable.aksara_vector_stop, "Stop Dive", stop).build())
            .build()
    }

    private fun updateTaskInput(phase: VoiceOneShotPhase?, parked: Boolean) {
        if (phase == null) {
            if (taskTag != null) {
                taskTag = null
                owner?.let { request ->
                    if (parked) DiveRuntime.cancelVoiceTask(request.generation)
                    else DiveRuntime.disarmVoiceTask(request.generation)
                }
            }
            taskInputMutable.value = if (parked) "paused" else "idle"
        } else taskInputMutable.value = when (phase) {
            VoiceOneShotPhase.PREPARING -> "preparing"
            VoiceOneShotPhase.READY -> "ready"
            VoiceOneShotPhase.HOLDING -> "held"
            VoiceOneShotPhase.TRANSCRIBING -> "transcribing"
            VoiceOneShotPhase.ANSWERING -> "running"
        }
    }

    private fun prepareDeviceInput(): Boolean {
        val current = owner ?: return false
        val live = client ?: return false
        if (!turnAllowed(current) || terminating || taskTag != null || DiveRuntime.state.value.session.taskRunning) return false
        val tag = UUID.randomUUID().toString()
        if (!live.prepareOneShotInput(tag)) return false
        taskTag = tag
        updateTaskInput(live.state.value.oneShotPhase, live.state.value.oneShotPaused)
        return true
    }

    private fun beginDeviceInput(): Boolean {
        val current = owner ?: return false
        val live = client ?: return false
        val tag = taskTag ?: return false
        if (!turnAllowed(current) || live.state.value.oneShotPhase != VoiceOneShotPhase.READY) return false
        if (!DiveRuntime.armVoiceTask(current.generation)) return false
        if (!live.beginOneShotInput(tag)) {
            DiveRuntime.disarmVoiceTask(current.generation)
            return false
        }
        updateTaskInput(live.state.value.oneShotPhase, live.state.value.oneShotPaused)
        return true
    }

    private fun commitDeviceInput() {
        val current = owner ?: return
        val live = client ?: return
        val tag = taskTag ?: return
        if (live.state.value.oneShotPhase != VoiceOneShotPhase.HOLDING) return
        if (!turnAllowed(current) || !live.commitOneShotInput(tag)) cancelDeviceInput()
        else updateTaskInput(live.state.value.oneShotPhase, live.state.value.oneShotPaused)
    }

    private fun cancelDeviceInput() {
        val tag = taskTag
        taskTag = null
        tag?.let { client?.cancelOneShotInput(it) }
        owner?.let { DiveRuntime.cancelVoiceTask(it.generation) }
        taskInputMutable.value = if (client?.state?.value?.oneShotPaused == true) "paused" else "idle"
    }

    private fun resumeConversation(): Boolean {
        val request = owner ?: return false
        val live = client ?: return false
        if (!turnAllowed(request) || !live.resumeAfterOneShotInput()) return false
        updateTaskInput(live.state.value.oneShotPhase, live.state.value.oneShotPaused)
        return true
    }

    /** Main-thread synchronous close; invalidating the ticket alone would leave native audio draining. */
    private fun terminate(request: DiveVoiceAdmission.Ticket, reason: String = "idle") {
        if (owner != request || terminating) return
        admission.revoke(request)
        captureAllowed = false
        terminating = true
        finalStatus = reason
        statusMutable.value = if (reason == "idle") "stopping" else reason
        // Close the underlying native mic, ASR socket, admitted GLM call, TTS request and queued audio.
        // Do not restore/reconnect ordinary ASR while stopping.
        taskTag = null
        DiveRuntime.cancelVoiceTask(request.generation)
        taskInputMutable.value = "idle"
        releaseAudio()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseAudio() {
        scope.cancel()
        preferences?.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        preferences = null
        if (screenReceiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            screenReceiverRegistered = false
        }
        client?.let { live ->
            try { runCatching { live.close() } }
            finally { VoiceCaptureOwner.lease.release(live) }
        }
        client = null
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        owner?.let { request ->
            if (admission.authorizes(request, DiveRuntime.state.value.session)) DiveRuntime.stop()
            terminate(request)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        captureAllowed = false
        scope.cancel()
        owner?.let { request ->
            admission.revoke(request)
            DiveRuntime.cancelVoiceTask(request.generation)
            releaseAudio()
            if (admission.finish(request)) {
                runningMutable.value = false
                taskInputMutable.value = "idle"
                NativeRuntimeBus.publish(BUS, "idle")
                statusMutable.value = finalStatus
            }
        }
        if (instance === this) instance = null
        owner = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
