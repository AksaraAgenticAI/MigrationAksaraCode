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
import kotlinx.coroutines.withContext
import my.aksara.engine.voice.LiveVoiceClient
import my.aksara.engine.voice.VoiceAgentWorkPhase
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
import my.aksara.nativeapp.feature.dive.DiveObjectiveStatus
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
        private const val AGENT_BUS = "dive.voice.mode"
        private val admission = DiveVoiceAdmission()
        private val statusMutable = MutableStateFlow("idle")
        private val runningMutable = MutableStateFlow(false)
        private val taskInputMutable = MutableStateFlow("idle")
        private val agentModeMutable = MutableStateFlow(false)
        private val agentProcessingMutable = MutableStateFlow(false)
        private val agentBargeInMutable = MutableStateFlow(false)
        internal val handsFreeAgentBargeInAvailable = agentBargeInMutable.asStateFlow()
        internal val handsFreeAgentMode = agentModeMutable.asStateFlow()
        internal val handsFreeAgentProcessing = agentProcessingMutable.asStateFlow()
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

        /** Explicit local opt-in from visible Dive settings/Island, never from a model or background launch. */
        internal fun enableHandsFreeAgentMode(context: Context): Boolean =
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.enableAgentMode() == true else false

        internal fun disableHandsFreeAgentMode(context: Context) {
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.disableAgentMode()
        }

        internal fun interruptAgentWithVoice(context: Context): Boolean =
            if (Looper.myLooper() == Looper.getMainLooper()) instance?.interruptAgentForCorrection() == true else false
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var owner: DiveVoiceAdmission.Ticket? = null
    @Volatile private var taskTag: String? = null
    private var taskFollowUp: Boolean = false // main-thread guarded, explicit interruption only
    @Volatile private var agentTag: String? = null
    private var client: LiveVoiceClient? = null
    @Volatile private var captureAllowed = true
    private var terminating = false
    private var finalStatus = "idle"
    private var lastBus = "idle"
    private var notifiedPaused = false
    private var notifiedAgent = false
    private var modeTransition = false // main-thread; ignore intermediate engine snapshots during an explicit switch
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
                val result = withContext(Dispatchers.Main.immediate) {
                    currentCoroutineContext().ensureActive()
                    if (taskTag != tag || !turnAllowed(request)) throw CancellationException("Dive voice task expired")
                    DiveRuntime.runArmedVoiceTask(question, planner, request.generation,
                        followUp = taskFollowUp, voiceTurnId = tag)
                }
                currentCoroutineContext().ensureActive()
                if (taskTag != tag || !turnAllowed(request)) throw CancellationException("Dive Voice ended")
                val receipt = DiveVoiceReceipt.describe(result != null, result?.successful == true,
                    result?.cancelled == true, result?.acceptedSteps ?: 0, result?.verifiedSteps ?: 0, language, result?.objective?.status ?: DiveObjectiveStatus.NOT_ASSESSED)
                VoiceTurnAnswer(receipt, "aksara_local", "dive-action-receipt", retainInConversation = false)
            }
            live.setHandsFreeAgentInterruptHandler { modeTag, previousTurnId ->
                // The engine invokes this before cancelling its old audio/answer. Do not block
                // the media lock; serialize the exact old controller token on the UI owner.
                scope.launch {
                    if (agentTag == modeTag && authorized(request))
                        DiveRuntime.interruptVoiceTask(request.generation, previousTurnId)
                }
            }
            live.setHandsFreeAgentTurnHandler { modeTag, turnId, previousTurnId, question, language ->
                currentCoroutineContext().ensureActive()
                var blockedByReview = false
                val result = withContext(Dispatchers.Main.immediate) {
                    currentCoroutineContext().ensureActive()
                    if (agentTag != modeTag || !turnAllowed(request) || !live.isHandsFreeTurnCurrent(modeTag, turnId))
                        throw CancellationException("Dive agent utterance expired")
                    // The final repeats the exact old-token revoke if its speech-start callback
                    // was still queued. It cannot cancel a later voice owner or a typed task.
                    val interrupted = previousTurnId?.let { DiveRuntime.interruptVoiceTask(request.generation, it) }
                    if (interrupted?.unverifiedEffects?.let { it > 0 } == true ||
                        DiveRuntime.state.value.reviewRequired) {
                        blockedByReview = true
                        return@withContext null
                    }
                    if (!DiveRuntime.armVoiceTask(request.generation)) return@withContext null
                    DiveRuntime.runArmedVoiceTask(question, planner, request.generation,
                        followUp = true, voiceTurnId = turnId)
                }
                currentCoroutineContext().ensureActive()
                if (agentTag != modeTag || !turnAllowed(request) || !live.isHandsFreeTurnCurrent(modeTag, turnId))
                    throw CancellationException("Dive agent utterance superseded")
                val review = blockedByReview || DiveRuntime.state.value.reviewRequired
                val receipt = if (review) when (language) {
                    "en" -> "A previous device action requires your review. I have not started another task."
                    "zh" -> "之前的设备操作需要你检查。我没有开始新的任务。"
                    else -> "Tindakan peranti sebelumnya perlu kau semak. Aku belum memulakan tugasan baharu."
                } else DiveVoiceReceipt.describe(result != null, result?.successful == true,
                    result?.cancelled == true, result?.acceptedSteps ?: 0, result?.verifiedSteps ?: 0, language, result?.objective?.status ?: DiveObjectiveStatus.NOT_ASSESSED)
                VoiceTurnAnswer(receipt, "aksara_local", "dive-action-receipt",
                    retainInConversation = false, parkAgentAfterReceipt = review)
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
                    if (!modeTransition) {
                        updateTaskInput(voiceState.oneShotPhase, voiceState.oneShotPaused)
                        updateAgentMode(voiceState.handsFreeAgentEnabled, voiceState.handsFreeAgentProcessing)
                    }
                    if (notifiedPaused != voiceState.oneShotPaused || notifiedAgent != voiceState.handsFreeAgentEnabled) {
                        notifiedPaused = voiceState.oneShotPaused
                        notifiedAgent = voiceState.handsFreeAgentEnabled
                        runCatching { getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION, notification(request, notifiedPaused, notifiedAgent)) }
                    }
                    agentBargeInMutable.value = voiceState.handsFreeAgentEnabled && voiceState.capturingAudio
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
                DiveRuntime.state.collect { snapshot ->
                    if (!authorized(request)) terminate(request)
                    else live.setHandsFreeAgentWorkPhase(when (snapshot.session.phase.name) {
                        "PLANNING" -> VoiceAgentWorkPhase.PLANNING
                        "EXECUTING" -> VoiceAgentWorkPhase.ACTING
                        "VERIFYING" -> VoiceAgentWorkPhase.VERIFYING
                        "AWAITING_CONFIRMATION" -> VoiceAgentWorkPhase.APPROVAL
                        "PAUSED" -> VoiceAgentWorkPhase.PAUSED
                        else -> VoiceAgentWorkPhase.LISTENING
                    })
                }
            }
        } catch (_: Exception) {
            terminate(request, "Dive Voice could not start")
        }
        return START_NOT_STICKY
    }

    private fun notification(request: DiveVoiceAdmission.Ticket, parked: Boolean = false, agent: Boolean = false): Notification {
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
            .setContentText(when {
                parked -> "ILMU Voice paused. Resume in Aksara."
                agent -> "Hands-free ILMU device agent is active"
                else -> "ILMU Voice is active"
            })
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(R.drawable.aksara_vector_stop, "Stop Dive", stop).build())
            .build()
    }

    private fun updateTaskInput(phase: VoiceOneShotPhase?, parked: Boolean) {
        if (phase == null) {
            if (taskTag != null) {
                taskTag = null
                taskFollowUp = false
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

    private fun updateAgentMode(enabled: Boolean, processing: Boolean = false) {
        if (!enabled && agentTag != null) {
            agentTag = null
            owner?.let { DiveRuntime.cancelVoiceTask(it.generation) }
        }
        val active = enabled && agentTag != null
        agentProcessingMutable.value = active && processing
        if (!active) agentBargeInMutable.value = false
        if (agentModeMutable.value != active) {
            agentModeMutable.value = active
            NativeRuntimeBus.publish(AGENT_BUS, if (active) "active" else "idle")
        }
    }

    private fun enableAgentMode(): Boolean {
        val request = owner ?: return false
        val live = client ?: return false
        if (!turnAllowed(request) || terminating || taskTag != null || agentTag != null ||
            DiveRuntime.state.value.session.taskRunning) return false
        val tag = UUID.randomUUID().toString()
        modeTransition = true
        val enabled = try {
            agentTag = tag
            live.enableHandsFreeAgentInput(tag)
        } finally { modeTransition = false }
        if (!enabled) agentTag = null
        updateAgentMode(live.state.value.handsFreeAgentEnabled, live.state.value.handsFreeAgentProcessing)
        return enabled
    }

    private fun disableAgentMode() {
        val tag = agentTag ?: return
        // Revoke before cancellation or returning to ordinary voice. A pending engine callback
        // cannot claim another task after this local mode change.
        agentTag = null
        client?.disableHandsFreeAgentInput(tag)
        owner?.let { DiveRuntime.cancelVoiceTask(it.generation) }
        updateAgentMode(false)
    }

    private fun interruptAgentForCorrection(): Boolean {
        val request = owner ?: return false
        val live = client ?: return false
        val previous = agentTag ?: return false
        if (!turnAllowed(request) || terminating) return false
        val next = UUID.randomUUID().toString()
        // Invalidate the previous callback before cancelling its task, and prepare manual
        // capture without exposing interim ambient speech to the ordinary chat adapter.
        modeTransition = true
        val prepared = try {
            agentTag = null
            taskTag = next
            taskFollowUp = true
            // Install the new engine tag before cancelling controller work, so the old
            // answer's cancellation handler cannot accidentally park the new manual socket.
            val accepted = live.interruptHandsFreeAgentForOneShot(previous, next)
            DiveRuntime.cancelVoiceTask(request.generation)
            if (!accepted) {
                taskTag = null
                taskFollowUp = false
                live.disableHandsFreeAgentInput(previous)
            }
            accepted
        } finally { modeTransition = false }
        updateAgentMode(false)
        updateTaskInput(live.state.value.oneShotPhase, live.state.value.oneShotPaused)
        return prepared
    }

    private fun prepareDeviceInput(): Boolean {
        val current = owner ?: return false
        val live = client ?: return false
        if (!turnAllowed(current) || terminating || taskTag != null || agentTag != null ||
            DiveRuntime.state.value.session.taskRunning) return false
        val tag = UUID.randomUUID().toString()
        if (!live.prepareOneShotInput(tag)) return false
        taskTag = tag
        taskFollowUp = false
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
        taskFollowUp = false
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
        taskFollowUp = false
        agentTag = null
        updateAgentMode(false)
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
            taskTag = null
            taskFollowUp = false
            agentTag = null
            updateAgentMode(false)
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
