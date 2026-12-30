package my.aksara.engine.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.media.audiofx.AutomaticGainControl
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.*
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

data class VoiceRouteChoice(val id: Int, val name: String, val type: Int, val selected: Boolean)

data class VoiceState(
    val phase: String = "idle",
    val message: String = "Not connected yet.",
    val startedAt: Long? = null,
    val mic: Boolean = true,
    val speaker: Boolean = true,
    val volume: Float = 1f,
    val ready: Boolean = false,
    val reconnectAttempt: Int = 0,
    val lastHeard: String = "",
    val lastSpoken: String = "",
    val transcriptWarning: String = "",
    val microphoneDevice: String = "Not verified",
    val outputDevice: String = "Not verified",
    val routeWarning: String = "",
    val routes: List<VoiceRouteChoice> = emptyList(),
    val selectedRouteId: Int? = null,
    val pushToTalk: Boolean = false,
    val talkHeld: Boolean = false,
    val micLevel: Float = 0f,
    val echoCancellation: Boolean = false,
    val noiseSuppression: Boolean = false,
    val automaticGainControl: Boolean = false,
    val captureFrameMs: Int = 40,
    val capturingAudio: Boolean = false,
    val playbackWriting: Boolean = false,
    val playbackLevel: Float = 0f,
    val oneShotPhase: VoiceOneShotPhase? = null,
    val oneShotPaused: Boolean = false,
    val handsFreeAgentEnabled: Boolean = false,
    val handsFreeAgentProcessing: Boolean = false,
    val latency:VoiceLatency=VoiceLatency(),
    val asrMetrics:VoiceAsrMetrics=VoiceAsrMetrics(null,null,null,null,null,null)
)

/** A terminal GLM (or eligible Adaptive fallback) answer with its actual provider/model. */
data class VoiceTurnAnswer(val text:String,val provider:String,val model:String,val partial:Boolean=false,
    val gatewayAdmissionMs:Long?=null,val providerFirstTextMs:Long?=null,val providerCompletionMs:Long?=null,val providerDispatchCount:Int?=null,
    val retainInConversation:Boolean=true,val parkAgentAfterReceipt:Boolean=false)

/**
 * One voice conversation, an epoch-bound ASR socket and a cancellable GLM→TTS turn.
 * A recovery never replays captured microphone data or submitted model turns.
 * The app supplies the existing native chat pipeline; this engine owns audio and transport.
 */
class LiveVoiceClient(
    private val context: Context,
    origin: String,
    sharedHttp: OkHttpClient? = null,
    private val installationToken:()->String?={null},
    onAuthRejected:(String)->Unit={},
    private val onCompletedTurns:(List<VoiceContextTurn>)->Unit={}
) : AutoCloseable {
    private val transport=IlmuVoiceTransport(origin,sharedHttp,installationToken,onAuthRejected)
    private var supervisor=SupervisorJob()
    private var scope=CoroutineScope(supervisor+Dispatchers.IO)
    private val mutable=MutableStateFlow(VoiceState())
    val state=mutable.asStateFlow()
    private val running=AtomicBoolean(false)
    private val epoch=AtomicInteger(0)
    private val asrGeneration=AtomicInteger(0)
    private val playbackGeneration=AtomicInteger(0)
    private val writtenFrames=AtomicLong(0)
    @Volatile private var queuedPackets=AtomicInteger(0)
    private var attempts=0
    private var authRetryUsed=false
    private var completedTurn=false
    private val recentVoiceTurns=ArrayDeque<VoiceContextTurn>()
    private val asrTurns=VoiceAsrTurnOrder()
    private var correctionPending=false
    private var socket:IlmuAsrSession?=null
    @Volatile private var spokenLanguage="ms"
    @Volatile private var chosenVoice="voice_1"
    @Volatile private var turnHandler:(suspend (String,List<VoiceContextTurn>,String,(String)->Unit,(String)->Unit)->VoiceTurnAnswer)?=null
    private var oneShot:VoiceOneShotInput?=null
    private var handsFreeAgent:VoiceHandsFreeAgentInput?=null
    @Volatile private var activeAgentTicket:Pair<String,String>?=null
    @Volatile private var agentTurnHandler:(suspend (String,String,String?,String,String)->VoiceTurnAnswer)?=null
    @Volatile private var agentInterruptHandler:((String,String)->Unit)?=null
    @Volatile private var agentRoute:VoiceAgentDuplexEvidence?=null
    @Volatile private var agentWorkPhase=VoiceAgentWorkPhase.LISTENING
    @Volatile private var oneShotHandler:(suspend (String,String,String)->VoiceTurnAnswer)?=null
    private var turnJob:Job?=null
    private var drainJob:Job?=null
    @Volatile private var turnGeneration=0L
    private var micBytes=0
    private var speechEndMs:Long?=null
    private var gatewayAsrFinalMs:Long?=null
    private data class ActiveTiming(val generation:Int,val trace:VoiceTurnTiming,@Volatile var initialUnderruns:Int?=null)
    @Volatile private var timing:ActiveTiming?=null
    private fun clockMs()=System.nanoTime()/1_000_000L
    private fun observeTiming(active:ActiveTiming,update:VoiceTurnTiming.()->VoiceLatency) {
        if(timing!==active||playbackGeneration.get()!=active.generation)return
        active.trace.update()
        mutable.update{val report=active.trace.snapshot();if(timing===active&&it.latency!=report)it.copy(latency=report)else it}
    }
    @Synchronized private fun observeAsrMetrics(id:Int,socketId:Int,metrics:VoiceAsrMetrics){
        if(!socketActive(id,socketId))return
        gatewayAsrFinalMs=metrics.finalizationMs?:gatewayAsrFinalMs
        mutable.update { state->
            val old=state.asrMetrics
            state.copy(asrMetrics=VoiceAsrMetrics(metrics.setupMs?:old.setupMs,metrics.admissionMs?:old.admissionMs,
                metrics.finalizationMs?:old.finalizationMs,metrics.commitCount?:old.commitCount,metrics.finalCount?:old.finalCount,
                metrics.pcmFrameCount?:old.pcmFrameCount))
        }
    }
    @Volatile private var captureConsent:()->Boolean={true}
    fun setCaptureConsent(check:()->Boolean){captureConsent=check}
    @Volatile private var localFallbackAllowed:()->Boolean={false}
    fun setLocalFallbackAllowed(check:()->Boolean){localFallbackAllowed=check}
    @Volatile private var localSpeaking=false
    private class PlaybackMuted:IOException("Speaker muted")

    /** Configure the app's real chat adapter before the first capture. */
    fun setTurnHandler(handler:suspend (String,List<VoiceContextTurn>,String,(String)->Unit,(String)->Unit)->VoiceTurnAnswer){turnHandler=handler}
    /** A tagged device callback is reachable only after isolated manual capture or explicit agent-mode VAD. */
    fun setOneShotTurnHandler(handler:suspend (tag:String,question:String,language:String)->VoiceTurnAnswer){oneShotHandler=handler}
    fun setHandsFreeAgentTurnHandler(handler:suspend (modeTag:String,turnId:String,previousTurnId:String?,question:String,language:String)->VoiceTurnAnswer){agentTurnHandler=handler}
    /** The callback must post to the local owner; it must never block the ASR/audio lock. */
    fun setHandsFreeAgentInterruptHandler(handler:(modeTag:String,turnId:String)->Unit){agentInterruptHandler=handler}
    fun isHandsFreeTurnCurrent(modeTag:String,turnId:String):Boolean {
        val current=activeAgentTicket
        return current!=null&&current.first==modeTag&&current.second==turnId
    }

    fun setHandsFreeAgentWorkPhase(phase:VoiceAgentWorkPhase){agentWorkPhase=phase}
    private fun agentPlaybackActive()=state.value.phase=="speaking"||state.value.playbackWriting||queuedPackets.get()>0||localSpeaking
    private fun agentCaptureAllowed(verifyHardware:Boolean):Boolean {
        val playing=agentPlaybackActive()
        // The cached route decides whether to start a native read; before forwarding
        // any PCM during playback (or accepting its VAD start) corroborate CURRENT
        // routed devices and the actual enabled AEC, not a previously verified route.
        val evidence=if(playing&&verifyHardware){
            val communication=runCatching{manager.communicationDevice}.getOrNull()
            VoiceAgentDuplexEvidence(communication?.id,communication?.type,
                runCatching{recorder?.routedDevice?.type}.getOrNull(),
                runCatching{outputTrack?.routedDevice?.type}.getOrNull(),
                runCatching{echo?.enabled==true}.getOrDefault(false))
        }else agentRoute
        return VoiceAgentBargeInPolicy.allows(
            if(playing)VoiceAgentWorkPhase.SPEAKING else agentWorkPhase,playing,localSpeaking,evidence)
    }
    private fun updateAgentCaptureGate(verifyHardware:Boolean=false):Boolean {
        val agent=handsFreeAgent?:return true
        if(agent.parkAfterReceipt)return false
        val allowed=agentCaptureAllowed(verifyHardware)
        if(allowed)agent.unblockCapture()
        else if(agent.blockCapture()){
            socket?.clear()
            asrTurns.discardPending()
            micBytes=0
        }
        return allowed
    }

    /**
     * The app must obtain explicit user opt-in. A fresh VAD socket is required, and mode
     * switching during ordinary answer playback is refused to avoid treating our audio as a goal.
     */
    @Synchronized fun enableHandsFreeAgentInput(tag:String):Boolean {
        if(tag.isBlank()||oneShot!=null||handsFreeAgent!=null||agentTurnHandler==null||agentInterruptHandler==null||
            !running.get()||!state.value.mic||!captureConsent()||focusSuspended||answering()||
            state.value.phase in setOf("thinking","speaking"))return false
        interruptTurn()
        handsFreeAgent=VoiceHandsFreeAgentInput(tag,state.value.pushToTalk)
        activeAgentTicket=null
        mutable.update{it.copy(pushToTalk=false,talkHeld=false,handsFreeAgentEnabled=true,
            handsFreeAgentProcessing=false,micLevel=0f,capturingAudio=false)}
        reconfigure("Preparing hands-free device agent…")
        return true
    }

    @Synchronized fun disableHandsFreeAgentInput(tag:String) {
        val input=handsFreeAgent?.takeIf{it.tag==tag}?:return
        // Interrupted speech/task must not become an ordinary chat turn. An idle mode
        // change is an explicit request to return to conversation, on a new socket.
        clearHandsFreeAgent(reconnect=true,cancelAnswer=true,interrupted=input.inProgress)
    }

    /** Deliberate interruption of an agent turn: invalidate old playback/task tag, then prepare
     * a new PTT socket. Do not briefly restore ordinary VAD while the user speaks a correction. */
    @Synchronized fun interruptHandsFreeAgentForOneShot(agentTag:String,manualTag:String):Boolean {
        val previous=handsFreeAgent?.takeIf{it.tag==agentTag}?:return false
        if(manualTag.isBlank()||oneShot!=null||!running.get()||!state.value.mic||!captureConsent()||focusSuspended)return false
        handsFreeAgent=null
        activeAgentTicket=null
        interruptTurn()
        val input=VoiceOneShotInput(manualTag,previous.previousPushToTalk)
        oneShot=input
        mutable.update{it.copy(pushToTalk=true,talkHeld=false,oneShotPhase=input.phase,
            handsFreeAgentEnabled=false,handsFreeAgentProcessing=false,micLevel=0f,capturingAudio=false,
            lastHeard="",lastSpoken="")}
        reconfigure("Preparing voice correction…")
        return true
    }

    @Synchronized fun prepareOneShotInput(tag:String):Boolean {
        if(tag.isBlank()||oneShot!=null||handsFreeAgent!=null||oneShotHandler==null||!running.get()||!state.value.mic||!captureConsent()||focusSuspended)return false
        interruptTurn()
        val input=VoiceOneShotInput(tag,state.value.pushToTalk)
        oneShot=input
        mutable.update{it.copy(pushToTalk=true,talkHeld=false,oneShotPhase=input.phase,micLevel=0f,capturingAudio=false)}
        // Fresh socket generation; old VAD finals and already-admitted voice turns cannot become device tasks.
        reconfigure("Preparing manual voice input…")
        return true
    }

    @Synchronized fun beginOneShotInput(tag:String):Boolean {
        val input=oneShot?.takeIf{it.tag==tag}?:return false
        if(!state.value.ready||socket==null||!state.value.mic||focusSuspended||!captureConsent()||!input.begin())return false
        // The new manual socket has received no PCM while prepared. No inherited buffer exists.
        interruptTurn()
        asrTurns.discardPending()
        micBytes=0
        mutable.update{it.copy(talkHeld=true,phase="listening",message="Hold to speak.",oneShotPhase=input.phase)}
        return true
    }

    @Synchronized fun commitOneShotInput(tag:String):Boolean {
        val input=oneShot?.takeIf{it.tag==tag}?:return false
        if(input.phase!=VoiceOneShotPhase.HOLDING)return false
        // No short/empty gesture can claim a task. The same synchronized gate owns the release and final.
        if(!state.value.ready||!captureConsent()||!setTalkHeldInternal(false)||!input.commit()){
            clearOneShot(reconnect=true,cancelAnswer=true)
            return false
        }
        mutable.update{it.copy(oneShotPhase=input.phase)}
        return true
    }

    @Synchronized fun cancelOneShotInput(tag:String) {
        if(oneShot?.tag==tag)clearOneShot(reconnect=true,cancelAnswer=true)
    }

    /** Interrupted input is parked, not replayed as a subsequent ordinary voice turn. */
    @Synchronized private fun clearOneShot(reconnect:Boolean,cancelAnswer:Boolean,interrupted:Boolean=cancelAnswer){
        val input=oneShot?:return
        oneShot=null
        restoreVoiceInput(input.previousPushToTalk,reconnect,cancelAnswer,interrupted)
    }

    @Synchronized private fun clearHandsFreeAgent(reconnect:Boolean,cancelAnswer:Boolean,interrupted:Boolean=cancelAnswer) {
        val input=handsFreeAgent?:return
        handsFreeAgent=null
        activeAgentTicket=null
        restoreVoiceInput(input.previousPushToTalk,reconnect,cancelAnswer,interrupted)
    }

    @Synchronized private fun interruptDeviceInput(reconnect:Boolean,cancelAnswer:Boolean,interrupted:Boolean=cancelAnswer) {
        if(oneShot!=null)clearOneShot(reconnect,cancelAnswer,interrupted)
        else if(handsFreeAgent!=null)clearHandsFreeAgent(reconnect,cancelAnswer,interrupted)
    }

    private fun deviceTagIsCurrent(tag:String)=oneShot?.tag==tag||handsFreeAgent?.tag==tag

    private fun restoreVoiceInput(previousPushToTalk:Boolean,reconnect:Boolean,cancelAnswer:Boolean,interrupted:Boolean) {
        if(cancelAnswer)interruptTurn()
        val park=interrupted&&running.get()
        if(park){
            retryJob?.cancel();retryJob=null
            closeAsr()
        }
        mutable.update{it.copy(pushToTalk=previousPushToTalk,talkHeld=false,oneShotPhase=null,
            mic=!park,oneShotPaused=park,handsFreeAgentEnabled=false,handsFreeAgentProcessing=false,micLevel=0f,capturingAudio=false,lastHeard="",lastSpoken="",
            phase=if(park)"paused" else it.phase,message=if(park)"Device voice input ended. Resume voice explicitly." else it.message)}
        if(reconnect&&!park&&running.get())reconfigure("Returning to voice conversation…")
    }

    @Synchronized fun resumeAfterOneShotInput():Boolean {
        if(!state.value.oneShotPaused||!running.get()||!captureConsent()||focusSuspended)return false
        mutable.update{it.copy(oneShotPaused=false)}
        setMic(true)
        return true
    }

    @Synchronized fun setSpokenLanguage(language:String) {
        val next=language.takeIf{it in setOf("ms","en","zh")}?: "ms"
        if(next==spokenLanguage)return
        spokenLanguage=next
        interruptDeviceInput(reconnect=false,cancelAnswer=true)
        if(running.get()&&!state.value.oneShotPaused) reconfigure("Updating speech language…")
    }
    fun setVoice(voice:String){if(voice in IlmuVoiceTransport.VOICES)chosenVoice=voice}
    private var connectJob: Job? = null
    private var retryJob: Job? = null
    private var microphoneJob: Job? = null
    private var playbackJob: Job? = null
    private var packetQueue = Channel<Pair<Int, ByteArray>>(32)
    private var recorder: AudioRecord? = null
    private var outputTrack: AudioTrack? = null
    private val lips = VoiceLips(IlmuVoiceTransport.OUTPUT_HZ)
    /** The mouth of the voice that is heard now (a, i, u, e, o), and how open it is. Any thread; zeros when nothing plays. */
    fun mouth(out: FloatArray): Float {
        val head = runCatching { outputTrack?.playbackHeadPosition }.getOrNull() ?: run { out.fill(0f, 0, 5); return 0f }
        return lips.read(head.toLong() and 0xFFFFFFFFL, out)
    }
    private var echo: AcousticEchoCanceler? = null
    private var noise: NoiseSuppressor? = null
    private var gain: AutomaticGainControl? = null
    private val manager = requireNotNull(context.getSystemService(AudioManager::class.java)) { "Audio service unavailable." }
    private var focus: AudioFocusRequest? = null
    private var previousMode: Int? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var communicationListener: AudioManager.OnCommunicationDeviceChangedListener? = null
    private var routeError = ""
    private var desiredRouteId: Int? = null
    @Volatile private var focusSuspended = false

    private fun active(id: Int) = running.get() && epoch.get() == id

    @Synchronized fun start() {
        if (!running.compareAndSet(false, true)) return
        if(!captureConsent()){
            running.set(false)
            mutable.update{it.copy(phase="error",message="ILMU Voice Data is off.",ready=false)}
            return
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            running.set(false)
            mutable.value = mutable.value.copy(phase = "error", message = "Microphone permission is needed.", ready = false)
            return
        }
        if (!supervisor.isActive) {
            supervisor = SupervisorJob()
            scope = CoroutineScope(supervisor + Dispatchers.IO)
        }
        attempts = 0
        authRetryUsed=false
        focusSuspended = false
        recentVoiceTurns.clear()
        asrTurns.reset()
        mutable.value = mutable.value.copy(phase = "connecting", message = "Connecting to ILMU Voice…", startedAt = null, ready = false,
            lastHeard = "", lastSpoken = "", transcriptWarning = "",latency=VoiceLatency(),
            microphoneDevice = "Not verified", outputDevice = "Not verified", routeWarning = "",
            routes = emptyList(), selectedRouteId = null, talkHeld = false, micLevel = 0f,
            echoCancellation = false, noiseSuppression = false, automaticGainControl = false)
        connect()
    }

    /** Reconfiguration only replaces speech recognition. An admitted GLM/TTS turn stays on its route. */
    @Synchronized private fun reconfigure(reason:String){
        val id=epoch.get()
        // A pending retry from the previous VAD/manual mode must not open an extra socket later.
        retryJob?.cancel();retryJob=null
        closeAsr()
        attempts=0
        mutable.update{it.copy(ready=false,message=reason)}
        if(active(id))openAsr(id)
    }

    @Synchronized private fun connect(){
        if(!running.get())return
        openAsr(epoch.incrementAndGet())
    }

    private fun socketActive(id:Int,socketId:Int)=active(id)&&asrGeneration.get()==socketId
    private fun answering()=turnJob?.isActive==true||completedTurn||queuedPackets.get()>0

    @Synchronized private fun openAsr(id:Int){
        if(!active(id))return
        val socketId=asrGeneration.incrementAndGet()
        handsFreeAgent?.newSocket()
        asrTurns.reset()
        micBytes=0
        speechEndMs=null;gatewayAsrFinalMs=null
        mutable.update{it.copy(asrMetrics=VoiceAsrMetrics(null,null,null,null,null,null))}
        mutable.update{if(answering())it.copy(ready=false,reconnectAttempt=attempts)
            else it.copy(phase=if(it.startedAt==null)"connecting" else "reconnecting",
                message=if(it.startedAt==null)"Connecting to ILMU Voice…" else "Reconnecting voice…",
                ready=false,reconnectAttempt=attempts)}
        connectJob=scope.launch{
            try{
                if(!captureConsent()){endWithError("ILMU Voice Data is off.");return@launch}
                val session=transport.openAsr(spokenLanguage,state.value.pushToTalk,onMetrics={observeAsrMetrics(id,socketId,it)}){consume(it,id,socketId)}
                synchronized(this@LiveVoiceClient){
                    if(socketActive(id,socketId))socket=session else session.close()
                }
                delay(25_000)
                if(socketActive(id,socketId)&&!state.value.ready)renewAsr(id,"ILMU speech setup was not acknowledged.",true)
            }catch(e:CancellationException){throw e}
            catch(_:Exception){if(socketActive(id,socketId))renewAsr(id,"ILMU speech connection unavailable.",true)}
        }
    }
    @Synchronized private fun consume(event:IlmuAsrEvent,id:Int,socketId:Int){
        if(!socketActive(id,socketId))return
        when(event){
            IlmuAsrEvent.Ready -> if(!state.value.ready)scope.launch{
                try{
                    prepareAudio(id)
                    synchronized(this@LiveVoiceClient){
                        if(socketActive(id,socketId)){
                            oneShot?.ready()
                            mutable.update{if(answering())it.copy(ready=true,oneShotPhase=oneShot?.phase)
                                else it.copy(phase="listening",message="Listening. You can speak.",
                                    startedAt=it.startedAt?:System.currentTimeMillis(),ready=true,oneShotPhase=oneShot?.phase)}
                        }
                    }
                    delay(30_000)
                    if(socketActive(id,socketId)&&state.value.ready)synchronized(this@LiveVoiceClient){attempts=0}
                }catch(e:CancellationException){throw e}
                catch(e:Exception){recover(id,"Audio could not be started: "+(e.message?:"unavailable"),false)}
            }
            is IlmuAsrEvent.SpeechStarted -> if(oneShot==null&&state.value.ready&&state.value.mic&&!focusSuspended&&!correctionPending){
                val agent=handsFreeAgent
                if(agent!=null){
                    if(!updateAgentCaptureGate(verifyHardware=true)){
                        agent.retireSpeech(event.itemId)
                        return
                    }
                    if(!agent.speechStarted(event.itemId,agentPlaybackActive()))return
                    // Invalidate the engine token before the cancellation callback. The app
                    // posts exact owner revocation to Main before the old coroutine is cancelled.
                    agent.revokeActiveTurn()?.let{previous->
                        activeAgentTicket=null
                        agentInterruptHandler?.invoke(agent.tag,previous)
                        interruptTurn()
                        mutable.update{it.copy(handsFreeAgentProcessing=false)}
                    }
                }else interruptTurn()
                asrTurns.expect(event.itemId)
                speechEndMs=null;gatewayAsrFinalMs=null
                mutable.update{it.copy(phase="listening",message="Listening to you…")}
            }
            is IlmuAsrEvent.SpeechStopped, is IlmuAsrEvent.Committed -> {
                val isolated=oneShot
                if(isolated!=null&&(event !is IlmuAsrEvent.Committed||!isolated.acknowledge(event.itemId)))return
                val agent=handsFreeAgent
                val eventItem=when(event){is IlmuAsrEvent.SpeechStopped->event.itemId;is IlmuAsrEvent.Committed->event.itemId;else->return}
                if(agent!=null&&(!updateAgentCaptureGate(verifyHardware=true)||!agent.allowsFinal(eventItem)))return
                if(event is IlmuAsrEvent.SpeechStopped){asrTurns.expect(event.itemId);speechEndMs=clockMs()}
                if(event is IlmuAsrEvent.Committed){asrTurns.expect(event.itemId,event.previousItemId);if(speechEndMs==null)speechEndMs=clockMs()}
                micBytes=0
                if(!focusSuspended&&!correctionPending&&state.value.mic&&!answering())
                    mutable.update{it.copy(phase="thinking",message="Transcribing speech…")}
            }
            is IlmuAsrEvent.Transcript -> if(state.value.ready&&state.value.mic&&!focusSuspended&&!correctionPending){
                val isolated=oneShot
                val agent=handsFreeAgent
                if(isolated==null&&agent==null){
                    asrTurns.complete(event.itemId,event.text)?.let{transcript->
                        if(transcript.isNotBlank())submitTurn(id,transcript)
                        else if(!answering())mutable.update{it.copy(phase="listening",message="No speech was recognized.")}
                    }
                }else if(isolated!=null&&isolated.allowsFinal(event.itemId)){
                    asrTurns.complete(event.itemId,event.text)?.let{transcript->submitRecognizedTurn(id,transcript)}
                }else if(agent?.allowsFinal(event.itemId)==true&&updateAgentCaptureGate(verifyHardware=true)){
                    asrTurns.complete(event.itemId,event.text)?.let{transcript->submitHandsFreeDeviceTurn(id,transcript)}
                }
            }
            is IlmuAsrEvent.Failure -> if(event.code=="asr_transcription_failed"){
                if(oneShot!=null||handsFreeAgent!=null)interruptDeviceInput(reconnect=false,cancelAnswer=true)
                else event.itemId?.let{asrTurns.complete(it,"")}?.takeIf{it.isNotBlank()}?.let{submitTurn(id,it)}
                if(!answering()&&!state.value.oneShotPaused)mutable.update{it.copy(phase="listening",message="Speech could not be recognized. Please speak again.")}
            }else if(event.code=="asr_http_401"&&!authRetryUsed){
                authRetryUsed=true
                interruptDeviceInput(reconnect=false,cancelAnswer=true)
                if(state.value.oneShotPaused)return
                closeAsr()
                retryJob?.cancel()
                mutable.update{if(answering())it.copy(transcriptWarning="Refreshing voice installation identity…")else
                    it.copy(phase="reconnecting",message="Refreshing voice installation identity…")}
                retryJob=scope.launch{
                    val refreshed=withTimeoutOrNull(20_000L){
                        while(installationToken()==null){delay(250)}
                        true
                    }==true
                    if(active(id)){
                        if(refreshed)openAsr(id)
                        else renewAsr(id,"Installation identity unavailable. Try Voice Chat again after reconnecting.",false)
                    }
                }
            }else renewAsr(id,"ILMU voice unavailable ("+event.code+").",event.retryable||event.code=="voice_idle")
            is IlmuAsrEvent.Closed -> renewAsr(id,"ILMU speech session ended.",event.code in setOf(1000,1001,1006,1011,1012,1013))
        }
    }

    @Synchronized private fun closeAsr(){
        asrGeneration.incrementAndGet()
        connectJob?.cancel();connectJob=null
        socket?.close();socket=null
        micBytes=0
        asrTurns.reset()
        mutable.update{it.copy(ready=false,capturingAudio=false,micLevel=0f)}
    }

    /** The ASR lifetime is independent of the already-admitted text/audio answer.
     * A PTT/muted idle connection parks, without paying for a replacement or stopping GLM/TTS. */
    @Synchronized private fun renewAsr(id:Int,reason:String,retryable:Boolean){
        if(!active(id))return
        interruptDeviceInput(reconnect=false,cancelAnswer=true)
        closeAsr()
        retryJob?.cancel()
        if(state.value.oneShotPaused)return
        val listening=VoiceAudioPolicy.captureAllowed(state.value.mic,state.value.pushToTalk,state.value.talkHeld)&&!focusSuspended
        if(!retryable||!listening||attempts>=3){
            mutable.update{current->if(answering())current.copy(transcriptWarning=reason)
                else current.copy(phase="paused",message=if(retryable)"Voice is paused. Enable the microphone or hold to speak." else reason)}
            return
        }
        val next=++attempts
        if(!answering())mutable.update{it.copy(phase="reconnecting",message=reason,reconnectAttempt=next)}
        retryJob=scope.launch{
            delay(VoiceRecoveryPolicy.backoffMs(next,Random.nextLong(0,250)))
            if(active(id))openAsr(id)
        }
    }

    @Synchronized private fun interruptTurn(){
        ++turnGeneration
        turnJob?.cancel();turnJob=null
        drainJob?.cancel();drainJob=null
        completedTurn=false
        correctionPending=false
        invalidatePlayback()
        runCatching{outputTrack?.pause();outputTrack?.flush();if(!focusSuspended)outputTrack?.play()}
        writtenFrames.set(runCatching{outputTrack?.playbackHeadPosition}.getOrNull()?.toLong()?.and(0xFFFFFFFFL)?:0L)
    }

    @Synchronized private fun submitRecognizedTurn(id:Int,question:String){
        val input=oneShot?:return
        if(input.phase!=VoiceOneShotPhase.TRANSCRIBING)return
        if(question.isBlank()){
            clearOneShot(reconnect=true,cancelAnswer=true)
            return
        }
        if(!input.claim())return
        mutable.update{it.copy(oneShotPhase=input.phase)}
        // Once accepted, stop this input socket entirely while planning, confirming and speaking the receipt.
        closeAsr()
        submitTurn(id,question,input.tag)
    }

    @Synchronized private fun submitHandsFreeDeviceTurn(id:Int,question:String) {
        val input=handsFreeAgent?:return
        if(question.isBlank()||input.isPlaybackEcho(question)){
            input.rejectStarted()
            mutable.update{it.copy(phase="listening",message="Listening for your device instruction.")}
            return
        }
        val token=input.claimTurnId()?:return
        activeAgentTicket=input.tag to token
        mutable.update{it.copy(handsFreeAgentProcessing=true)}
        // Retain the current authorized VAD socket, but retire the consumed utterance IDs.
        // A genuinely new start+final can now interrupt planning, acting, verifying or safe playback.
        val previous=input.takeInterruptedTurn()
        input.openInterruptionWindow()
        submitTurn(id,question,input.tag,token,previous)
    }

    @Synchronized private fun submitTurn(id:Int,question:String,oneShotTag:String?=null,agentTurnId:String?=null,previousAgentTurnId:String?=null){
        if(!captureConsent()){
            if(oneShotTag!=null&&deviceTagIsCurrent(oneShotTag))interruptDeviceInput(reconnect=false,cancelAnswer=true)
            return
        }
        val handler=turnHandler
        val isolated=oneShotHandler
        val agent=agentTurnHandler
        if((oneShotTag==null&&handler==null)||(oneShotTag!=null&&agentTurnId==null&&isolated==null)||
            (agentTurnId!=null&&agent==null)){
            if(oneShotTag!=null&&deviceTagIsCurrent(oneShotTag))interruptDeviceInput(reconnect=false,cancelAnswer=true)
            else mutable.update{it.copy(phase="listening",lastHeard=question,message="The voice chat adapter is unavailable.")}
            return
        }
        val speechEnd=speechEndMs
        val gatewayFinal=gatewayAsrFinalMs
        speechEndMs=null;gatewayAsrFinalMs=null
        interruptTurn()
        val generation=turnGeneration
        val audioGeneration=playbackGeneration.get()
        val activeTiming=ActiveTiming(audioGeneration,VoiceTurnTiming(clockMs(),speechEnd,gatewayAsrFinalMs=gatewayFinal))
        timing=activeTiming
        val history=recentVoiceTurns.toList()
        val voice=chosenVoice
        // One language/voice snapshot for this admitted turn, even if the menu changes while GLM is working.
        val language=spokenLanguage
        val overlapAllowed=state.value.speaker&&state.value.volume>0f
        mutable.update{it.copy(phase="thinking",message="Aksara is preparing the reply…",lastHeard=question,lastSpoken="",transcriptWarning="",latency=activeTiming.trace.snapshot())}
        turnJob=scope.launch{
            fun current()=active(id)&&turnGeneration==generation&&!focusSuspended&&captureConsent()&&
                (agentTurnId==null||isHandsFreeTurnCurrent(checkNotNull(oneShotTag),agentTurnId))
            try{
                coroutineScope {
                    val speech=CommittedVoiceSpeech(language)
                    var receivedPrimaryAudio=false
                    // A single synthesis worker may overlap *committed* model text. It never blocks
                    // inference on the audio queue and never issues concurrent/replayed TTS parts.
                    val synthesis=async {
                        try {
                            while(true){
                                val part=speech.next{queuedPackets.get()}?:break
                                ensureActive()
                                if(!current()||!state.value.speaker||state.value.volume<=0f||playbackGeneration.get()!=audioGeneration)break
                                observeTiming(activeTiming){ttsRequest(part.codePointCount(0,part.length))}
                                transport.speak(part,voice,language,onMetrics={metrics->
                                    observeTiming(activeTiming){gateway(metrics.admissionMs,metrics.upstreamFirstPcmMs,metrics.upstreamHeaderMs,metrics.completionMs)}
                                }){bytes->
                                    var offset=0
                                    while(offset<bytes.size){
                                        ensureActive()
                                        if(!current())throw CancellationException("Voice turn ended")
                                        if(!state.value.speaker||state.value.volume<=0f||playbackGeneration.get()!=audioGeneration)throw PlaybackMuted()
                                        if(!receivedPrimaryAudio)observeTiming(activeTiming){pcm()}
                                        receivedPrimaryAudio=true
                                        val end=minOf(offset+1_920,bytes.size)
                                        val packet=bytes.copyOfRange(offset,end)
                                        val queue=packetQueue
                                        val count=queuedPackets
                                        count.incrementAndGet()
                                        try{queue.send(audioGeneration to packet)}catch(e:Exception){count.decrementAndGet();throw e}
                                        offset=end
                                        synchronized(this@LiveVoiceClient){if(current())mutable.update{if(it.phase=="speaking")it else it.copy(phase="speaking",message="Aksara tengah jawab…")}}
                                    }
                                }
                            }
                            null
                        }catch(_:PlaybackMuted){null}
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){e}
                    }
                    try {
                        ensureActive()
                        if(!current())return@coroutineScope
                        val answer=if(agentTurnId!=null)checkNotNull(agent)(checkNotNull(oneShotTag),agentTurnId,previousAgentTurnId,question,language)
                        else if(oneShotTag!=null)checkNotNull(isolated)(oneShotTag,question,language)
                        else checkNotNull(handler)(question,history,language,{partial->
                            if(partial.isNotBlank())observeTiming(activeTiming){modelText()}
                            synchronized(this@LiveVoiceClient){if(current())mutable.update{it.copy(lastSpoken=partial)}}
                        },{delta->
                            if(current()&&overlapAllowed&&playbackGeneration.get()==audioGeneration){
                                if(delta.isNotBlank())observeTiming(activeTiming){modelText()}
                                speech.append(delta)
                            }
                        })
                        ensureActive()
                        observeTiming(activeTiming){modelComplete()}
                        observeTiming(activeTiming){modelGateway(answer)}
                        synchronized(this@LiveVoiceClient){
                            if(!current())return@coroutineScope
                            if(answer.text.isBlank())throw IOException("The model returned no answer.")
                            if(agentTurnId!=null){
                                handsFreeAgent?.recordSpokenReceipt(answer.text)
                                if(answer.parkAgentAfterReceipt){
                                    handsFreeAgent?.parkAfterReceipt=true
                                    handsFreeAgent?.blockCapture()
                                    closeAsr()
                                }
                            }
                            mutable.update{it.copy(lastSpoken=answer.text,transcriptWarning=if(answer.partial)"The answer is incomplete." else "")}
                            if(!answer.partial&&answer.retainInConversation){
                                val completed=VoiceContextSync.completedTurns(question,answer.text,answer.provider,answer.model)
                                completed.forEach{recentVoiceTurns.addLast(it)}
                                while(recentVoiceTurns.size>24)recentVoiceTurns.removeFirst()
                                if(completed.isNotEmpty())runCatching{onCompletedTurns(completed)}
                            }
                        }
                        if(!speech.finish(answer.text)){
                            // An incompatible terminal can never cause a paid replay. The text receipt
                            // is still authoritative; already-spoken audio is not manufactured again.
                            synthesis.cancelAndJoin()
                            synchronized(this@LiveVoiceClient){if(current()){
                                invalidatePlayback()
                                runCatching{outputTrack?.pause();outputTrack?.flush();if(!focusSuspended)outputTrack?.play()}
                                writtenFrames.set(runCatching{outputTrack?.playbackHeadPosition}.getOrDefault(0)?.toLong()?.and(0xFFFFFFFFL)?:0L)
                                mutable.update{it.copy(transcriptWarning="Voice text changed before completion; the final text is kept.")}
                            }}
                        } else {
                            val failed=synthesis.await()
                            if(failed!=null){
                                if(receivedPrimaryAudio||!current()||!state.value.speaker||!localFallbackAllowed())throw failed
                                localSpeaking=true
                                mutable.update{it.copy(transcriptWarning="ILMU speech unavailable; using installed offline voice.")}
                                try{
                                    if(!OfflineVoicePlayback.speak(context,answer.text,language,state.value.volume){speaking->
                                        synchronized(this@LiveVoiceClient){if(current())mutable.update{it.copy(phase=if(speaking)"speaking" else "thinking",playbackWriting=speaking)}}
                                    })throw failed
                                }finally{localSpeaking=false}
                            }
                        }
                        synchronized(this@LiveVoiceClient){
                            if(!current())return@coroutineScope
                            completedTurn=true
                            finishPlaybackIfReady(id)
                        }
                    }finally{speech.close();synthesis.cancel()}
                }
            }catch(e:CancellationException){
                synchronized(this@LiveVoiceClient){
                    if(oneShotTag!=null&&deviceTagIsCurrent(oneShotTag)&&
                        (agentTurnId==null||isHandsFreeTurnCurrent(oneShotTag,agentTurnId)))
                        interruptDeviceInput(reconnect=false,cancelAnswer=false,interrupted=true)
                }
                throw e
            }
            catch(_:Exception){
                synchronized(this@LiveVoiceClient){
                    if(current()){
                        if(oneShotTag!=null){
                            interruptDeviceInput(reconnect=false,cancelAnswer=false,interrupted=true)
                            invalidatePlayback()
                            runCatching{outputTrack?.pause();outputTrack?.flush();if(!focusSuspended)outputTrack?.play()}
                        }else{
                            completedTurn=true
                            mutable.update{it.copy(transcriptWarning="Voice reply interrupted; any completed text is kept.")}
                            finishPlaybackIfReady(id)
                        }
                    }
                }
            }
        }
    }

    private fun invalidatePlayback() {
        playbackGeneration.incrementAndGet()
        mutable.update { it.copy(playbackWriting=false,playbackLevel=0f) }
    }

    @Synchronized private fun finishPlaybackIfReady(id:Int){
        if(!active(id)||!completedTurn||queuedPackets.get()!=0||drainJob?.isActive==true)return
        val generation=playbackGeneration.get()
        drainJob=scope.launch{
            // A write finishing is not the same as its samples being heard. Wait for the native head.
            while(active(id)&&playbackGeneration.get()==generation&&state.value.speaker&&!focusSuspended){
                val head=runCatching{outputTrack?.playbackHeadPosition}.getOrNull()?.toLong()?.and(0xFFFFFFFFL)?:break
                if(head>=writtenFrames.get())break
                delay(20)
            }
            synchronized(this@LiveVoiceClient){
                if(active(id)&&playbackGeneration.get()==generation&&completedTurn&&queuedPackets.get()==0){
                    timing?.takeIf{it.generation==generation}?.let{observed->
                        val baseline=observed.initialUnderruns
                        val now=runCatching{outputTrack?.underrunCount}.getOrNull()
                        if(baseline!=null&&now!=null)observeTiming(observed){underruns(now-baseline)}
                    }
                    completedTurn=false
                    correctionPending=false
                    if(oneShot?.phase==VoiceOneShotPhase.ANSWERING)clearOneShot(reconnect=true,cancelAnswer=false)
                    else if(handsFreeAgent?.claimed==true){
                        val agent=checkNotNull(handsFreeAgent)
                        activeAgentTicket=null
                        if(agent.parkAfterReceipt)clearHandsFreeAgent(reconnect=false,cancelAnswer=false,interrupted=true)
                        else {
                            agent.nextUtterance()
                            mutable.update{it.copy(handsFreeAgentProcessing=false,lastHeard="",lastSpoken="",
                                phase=if(it.ready)"listening" else "reconnecting",message="Listening for the next device task…")}
                            if(!state.value.ready)reconfigure("Listening for the next device task…")
                        }
                    }
                    else mutable.update{current->if(!focusSuspended&&current.phase!="paused")
                        current.copy(phase=if(current.ready)"listening" else "paused",
                            message=if(current.ready)"Listening." else "Speech paused. Enable the microphone or hold to speak.") else current}
                }
            }
        }
    }

    @Suppress("MissingPermission")
    @Synchronized private fun prepareAudio(id: Int) {
        if (!active(id) || recorder != null) return
        agentRoute=null
        val transportQueue = Channel<Pair<Int, ByteArray>>(32)
        val transportQueuedPackets = AtomicInteger(0)
        packetQueue = transportQueue
        queuedPackets = transportQueuedPackets
        completedTurn = false
        invalidatePlayback()
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setOnAudioFocusChangeListener { change ->
                when(change) {
                    AudioManager.AUDIOFOCUS_LOSS ->
                        recover(id, "Android ended audio focus.", false)
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if(active(id)) {
                        focusSuspended = true
                        synchronized(this@LiveVoiceClient){
                            interruptDeviceInput(reconnect=false,cancelAnswer=true)
                            interruptTurn();socket?.clear();asrTurns.discardPending();micBytes=0
                        }
                        runCatching { outputTrack?.pause(); outputTrack?.flush() }
                        mutable.value = mutable.value.copy(phase="paused",
                            message="Audio is paused by a call or another app.",micLevel=0f,capturingAudio=false)
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> if(active(id) && focusSuspended) {
                        focusSuspended = false
                        runCatching { outputTrack?.play() }
                        mutable.value = if(state.value.oneShotPaused)mutable.value.copy(phase="paused",
                            message="Manual input ended. Resume voice explicitly.") else mutable.value.copy(phase="listening",
                            message="Audio restored. You can speak.")
                        refreshAudioRoute()
                    }
                }
            }.build()
        check(manager.requestAudioFocus(focus!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Audio focus ditolak." }
        previousMode = manager.mode
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        selectCommunicationRoute()
        registerRouteMonitors(id)
        val minInput = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minInput > 0) { "The 16 kHz microphone format is not supported." }
        val input = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(maxOf(3200, minInput * 2)).build()
        recorder = input // teardown owns even an uninitialized native handle
        check(input.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord failed." }
        preferMatchedMicrophone()
        if (AcousticEchoCanceler.isAvailable()) echo = runCatching { AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true } }.getOrNull()
        if (NoiseSuppressor.isAvailable()) noise = runCatching { NoiseSuppressor.create(input.audioSessionId)?.apply { enabled = true } }.getOrNull()
        if (AutomaticGainControl.isAvailable()) gain = runCatching {
            AutomaticGainControl.create(input.audioSessionId)?.also { effect ->
                try { effect.enabled = true } catch (e: Exception) { effect.release(); throw e }
            }
        }.getOrNull()
        mutable.value = mutable.value.copy(echoCancellation = echo?.enabled == true,
            noiseSuppression = noise?.enabled == true, automaticGainControl = gain?.enabled == true)
        val minOutput = AudioTrack.getMinBufferSize(IlmuVoiceTransport.OUTPUT_HZ, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minOutput > 0) { "48 kHz PCM is not supported." }
        val playbackAttrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val playback = AudioTrack.Builder().setAudioAttributes(playbackAttrs)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(IlmuVoiceTransport.OUTPUT_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(9600, minOutput * 2)).setTransferMode(AudioTrack.MODE_STREAM).build()
        outputTrack = playback // teardown owns even an uninitialized native handle
        writtenFrames.set(0L)
        check(playback.state == AudioTrack.STATE_INITIALIZED) { "AudioTrack failed." }
        playback.setVolume(if (state.value.speaker) state.value.volume else 0f)
        playback.play()
        playbackJob = scope.launch {
            var routeSeenAt:Long?=null
            var firstWriteGeneration:Int?=null
            for ((packetGeneration, bytes) in transportQueue) {
                if (!active(id)) break
                try {
                    if (packetGeneration == playbackGeneration.get() && state.value.speaker && !focusSuspended) {
                        var offset = 0
                        while (offset < bytes.size && active(id) && packetGeneration == playbackGeneration.get() && state.value.speaker && !focusSuspended) {
                            mutable.update { current ->
                                if(active(id) && packetGeneration==playbackGeneration.get() && current.speaker && !focusSuspended)
                                    current.copy(playbackWriting=true)
                                else current
                            }
                            val first=firstWriteGeneration!=packetGeneration
                            val beforeHead=if(first)runCatching{playback.playbackHeadPosition}.getOrNull() else null
                            if(first)timing?.takeIf{it.generation==packetGeneration}?.initialUnderruns=runCatching{playback.underrunCount}.getOrNull()
                            val count = playback.write(bytes, offset, bytes.size - offset, AudioTrack.WRITE_BLOCKING)
                            if (count <= 0) throw IOException("AudioTrack write: " + count)
                            if(packetGeneration==playbackGeneration.get()){
                                if(first){
                                    firstWriteGeneration=packetGeneration
                                    val observed=timing?.takeIf{it.generation==packetGeneration}
                                    if(observed!=null){
                                        observeTiming(observed){nativeWrite()}
                                        // Native play-head advance is a playback proxy, not a measurement of acoustic
                                        // output through a Bluetooth device. A diagnostic timeout never stops playback.
                                        if(beforeHead!=null)scope.launch{
                                            withTimeoutOrNull(2_000L){
                                                while(active(id)&&timing===observed&&playbackGeneration.get()==packetGeneration){
                                                    val head=runCatching{playback.playbackHeadPosition}.getOrNull()?:break
                                                    if(head!=beforeHead){observeTiming(observed){playback()};break}
                                                    delay(10)
                                                }
                                            }
                                        }
                                    }
                                }
                                writtenFrames.addAndGet(count.toLong()/2)
                                lips.push(bytes, offset, count, runCatching { playback.playbackHeadPosition }.getOrDefault(0).toLong() and 0xFFFFFFFFL, playback.bufferSizeInFrames)
                            }
                            if(offset==0) {
                                val level=VoiceAudioPolicy.rms(bytes,count)
                                mutable.update { current ->
                                    if(active(id) && packetGeneration==playbackGeneration.get() && current.speaker && !focusSuspended)
                                        current.copy(playbackLevel=level)
                                    else current
                                }
                            }
                            offset += count
                            if(offset==count){
                                val now=clockMs()
                                if(first||VoiceAudioPolicy.shouldObservePlaybackRoute(routeSeenAt,now)){
                                    routeSeenAt=now;updateObservedRoute(id)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (active(id)) recover(id, "Main balik audio terhenti.", true)
                    break
                } finally {
                    mutable.update { current ->
                        if(active(id) && packetGeneration==playbackGeneration.get())
                            current.copy(playbackWriting=false,playbackLevel=0f)
                        else current
                    }
                    transportQueuedPackets.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
                    finishPlaybackIfReady(id)
                }
            }
        }
        scope.launch {
            delay(300)
            if (active(id)) updateObservedRoute(id)
            delay(1100) // Bluetooth hands-free negotiation is not instantaneous.
            if (active(id)) updateObservedRoute(id)
            delay(1600)
            if (active(id)) {
                // One explicit retry after the accessory finishes call-mode negotiation.
                selectCommunicationRoute()
                preferMatchedMicrophone()
                updateObservedRoute(id)
            }
        }
        microphoneJob = scope.launch {
            val frame = ByteArray(1920)
            var rejected = 0
            var routeSampled = false
            var levelAt = 0L
            while (active(id) && isActive) {
                val frameBytes = VoiceAudioPolicy.captureBytes(runCatching { manager.communicationDevice?.type }.getOrNull())
                if(!captureConsent()){
                    if(active(id))recover(id,"ILMU Voice Data is off.",false)
                    break
                }
                if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
                    if(active(id))recover(id,"Microphone permission was withdrawn. Allow it again before starting Voice.",false)
                    break
                }
                // Bind a blocking AudioRecord read to the ASR generation that admitted it.
                // A frame begun in VAD mode must not be forwarded to a fresh isolated manual socket.
                val sourceGeneration:Int
                val shouldCapture:Boolean
                synchronized(this@LiveVoiceClient){
                    sourceGeneration=asrGeneration.get()
                    val selected=state.value
                    shouldCapture=selected.ready&&VoiceAudioPolicy.captureAllowed(selected.mic,selected.pushToTalk,selected.talkHeld)&&
                        !focusSuspended&&!correctionPending&&updateAgentCaptureGate()
                }
                if(!shouldCapture){
                    if(input.recordingState==AudioRecord.RECORDSTATE_RECORDING)runCatching{input.stop()}
                    mutable.update{if(active(id))it.copy(micLevel=0f,capturingAudio=false)else it}
                    delay(20)
                    continue
                }
                if(input.recordingState!=AudioRecord.RECORDSTATE_RECORDING){
                    try{input.startRecording()}catch(_:Exception){if(active(id))recover(id,"Microphone could not be started.",false);break}
                }
                val n = try { input.read(frame, 0, frameBytes, AudioRecord.READ_BLOCKING) }
                    catch(e:SecurityException){if(active(id))recover(id,"Microphone permission is unavailable.",false);break}
                    catch(e:Exception){if(active(id))recover(id,"Microphone disconnected.",true);break}
                if(sourceGeneration!=asrGeneration.get())continue
                if (n < 0) { if (active(id)) recover(id, "AudioRecord read: " + n, true); break }
                if (n > 0 && !routeSampled) {
                    routeSampled = true
                    updateObservedRoute(id)
                }
                val permitted = VoiceAudioPolicy.captureAllowed(state.value.mic,state.value.pushToTalk,state.value.talkHeld)
                if (n > 0 && permitted && !focusSuspended && !correctionPending) {
                    val now = System.currentTimeMillis()
                    if(now-levelAt>=160){
                        levelAt=now
                        val level=VoiceAudioPolicy.rms(frame,n)
                        mutable.update { current ->
                            if(active(id) && VoiceAudioPolicy.captureAllowed(current.mic,current.pushToTalk,current.talkHeld) &&
                                !focusSuspended && !correctionPending)
                                current.copy(micLevel=level,captureFrameMs=frameBytes/32)
                            else current
                        }
                    }
                    // On an open loudspeaker without AEC, avoid transcribing our own playback;
                    // push-to-talk still offers explicit interruption. Headsets remain duplex.
                    val sent = synchronized(this@LiveVoiceClient) {
                        val current=state.value
                        val feedbackRisk=runCatching{manager.communicationDevice?.type}.getOrNull()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER&&
                            !current.echoCancellation&&current.phase=="speaking"&&!current.pushToTalk
                        if(!active(id)||sourceGeneration!=asrGeneration.get()||!captureConsent()||!current.ready||!VoiceAudioPolicy.captureAllowed(current.mic,current.pushToTalk,current.talkHeld)||
                            focusSuspended||correctionPending||feedbackRisk||!updateAgentCaptureGate(verifyHardware=true)) null
                        else socket?.sendPcm(frame,0,n-n%2)?.also{if(it){micBytes+=n-n%2;handsFreeAgent?.audioForwarded()}}==true
                    }
                    if(sent==null){
                        mutable.update{if(active(id))it.copy(capturingAudio=false,micLevel=0f)else it}
                        continue
                    }
                    mutable.update { current ->
                        val capturing=sent && VoiceAudioPolicy.captureAllowed(current.mic,current.pushToTalk,current.talkHeld) && !focusSuspended && !correctionPending
                        if(!active(id)||current.capturingAudio==capturing)current else current.copy(capturingAudio=capturing)
                    }
                    if (sent) rejected = 0 else if (++rejected >= 3) {
                        renewAsr(id,"ILMU is not receiving microphone audio.",true)
                        rejected=0
                    }
                } else if(active(id) && state.value.capturingAudio) {
                    mutable.update { if(active(id))it.copy(capturingAudio=false,micLevel=0f) else it }
                }
            }
        }
    }

    @Synchronized private fun recover(id: Int, why: String, retryable: Boolean, retryAfterSeconds: Long = 0L) {
        if (!active(id)) return
        if (!retryable) { endWithError(why); return }
        val next = attempts + 1
        if (next > 3) { endWithError("Voice could not be restored after three attempts. " + why); return }
        attempts = next
        val invalidated = epoch.incrementAndGet()
        interruptDeviceInput(reconnect=false,cancelAnswer=true)
        tearDownTransport()
        if(state.value.oneShotPaused){
            mutable.update{it.copy(phase="paused",message="Manual input ended. Resume voice explicitly.",ready=false)}
            return
        }
        mutable.value = mutable.value.copy(phase = "reconnecting", message = why, ready = false, reconnectAttempt = next)
        val base = VoiceRecoveryPolicy.backoffMs(next, Random.nextLong(0, 250))
        // Honor server Retry-After; never switch credentials to bypass quota.
        val delayMs = maxOf(base, retryAfterSeconds.coerceAtLeast(0L).coerceAtMost(86_400L) * 1000L)
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(delayMs)
            if (running.get() && epoch.get() == invalidated) connect()
        }
    }

    @Synchronized private fun endWithError(why: String) {
        val previous=state.value
        close()
        mutable.value = mutable.value.copy(phase="error",message=why,ready=false,lastHeard=previous.lastHeard,lastSpoken=previous.lastSpoken,
            transcriptWarning=previous.transcriptWarning)
    }

    @Synchronized private fun tearDownTransport() {
        closeAsr()
        interruptTurn()
        microphoneJob?.cancel(); microphoneJob = null
        runCatching { recorder?.stop() }; runCatching { recorder?.release() }; recorder = null
        runCatching { echo?.release() }; echo = null
        runCatching { noise?.release() }; noise = null
        runCatching { gain?.release() }; gain = null
        mutable.value = mutable.value.copy(echoCancellation=false,noiseSuppression=false,automaticGainControl=false,micLevel=0f,capturingAudio=false)
        invalidatePlayback()
        packetQueue.close()
        playbackJob?.cancel(); playbackJob = null
        runCatching { outputTrack?.pause(); outputTrack?.flush(); outputTrack?.stop() }
        runCatching { outputTrack?.release() }; outputTrack = null
        queuedPackets.set(0)
        runCatching { focus?.let { manager.abandonAudioFocusRequest(it) } }; focus = null
        focusSuspended = false
        runCatching { unregisterRouteMonitors() }
        runCatching { restoreRouting() }
        completedTurn = false
        // Only completed turns belong in reconnect context. Never merge an
        // interrupted fragment with speech from the replacement socket.
        correctionPending = false
    }

    /** Call-mode route is duplex. Never force speakerphone while Bluetooth is attached. */
    private fun selectCommunicationRoute() {
        routeError = ""
        try {
            val options = manager.availableCommunicationDevices
            val explicit = desiredRouteId?.let { wanted -> options.firstOrNull { it.id == wanted } }
            if(desiredRouteId != null && explicit == null){
                desiredRouteId = null
                routeError = "The selected device disconnected; Android chose an available route."
            }
            val selectedType = VoiceAudioRoute.chooseType(options.map { it.type },
                manager.communicationDevice?.type)
            val selected = explicit ?: selectedType?.let { target ->
                options.firstOrNull { it.type == target &&
                    it.id == manager.communicationDevice?.id }
                    ?: options.firstOrNull { it.type == target }
            }
            if (selected != null && !manager.setCommunicationDevice(selected)) {
                routeError = "Android refused the selected audio route. Check the earphone connection."
            }
            if (selectedType == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                val mediaOnlyBluetooth = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                if (mediaOnlyBluetooth) {
                    routeError = "Bluetooth media is connected, but its call or microphone mode is unavailable."
                }
            }
        } catch (e: SecurityException) {
            routeError = "Bluetooth permission is needed to use the earphone microphone."
        } catch (e: Exception) {
            routeError = "Android could not select the audio route: " + (e.message ?: "unavailable").take(75)
        }
    }

    /**
     * setCommunicationDevice requests a duplex route; AudioRecord's real routedDevice
     * is still authoritative. Prefer the accessory input explicitly where Android
     * exposes one, especially for Bluetooth HFP/LE after a route change.
     */
    private fun preferMatchedMicrophone() {
        val capture = recorder ?: return
        val outputType = runCatching { manager.communicationDevice?.type }.getOrNull()
        val inputs = runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()
        }.getOrDefault(emptyList())
        val micType = VoiceAudioRoute.preferredMicrophoneType(outputType, inputs.map { it.type })
        val microphone = inputs.firstOrNull { it.type == micType } ?: return
        if (!capture.setPreferredDevice(microphone)) {
            routeError = "Android refused the accessory's microphone. Check the microphone in use below."
        }
    }

    private fun deviceLabel(device: AudioDeviceInfo?): String {
        if (device == null) return "Not verified"
        val typeLabel = VoiceAudioRoute.label(device.type)
        val name = runCatching { device.productName?.toString().orEmpty() }.getOrDefault("")
            .take(28).trim()
        return if (name.isBlank() || name.equals(typeLabel, true)) typeLabel else typeLabel + " · " + name
    }

    private fun updateObservedRoute(id: Int) {
        if (!active(id)) return
        val input = runCatching { recorder?.routedDevice }.getOrNull()
        val output = runCatching { outputTrack?.routedDevice }.getOrNull()
        val communication = runCatching { manager.communicationDevice }.getOrNull()
        val previous=agentRoute
        agentRoute=VoiceAgentDuplexEvidence(communication?.id,communication?.type,
            input?.type?:previous?.takeIf{it.communicationId==communication?.id}?.inputType,
            output?.type,runCatching{echo?.enabled==true}.getOrDefault(false))
        val displayOutput = if (output != null) deviceLabel(output) else
            communication?.let { deviceLabel(it) + " (not verified)" } ?: "Not verified"
        val displayInput = deviceLabel(input)
        val warning = when {
            routeError.isNotBlank() -> routeError
            VoiceAudioRoute.observedWarning(communication?.type, input?.type, output?.type) != null ->
                VoiceAudioRoute.observedWarning(communication?.type, input?.type, output?.type).orEmpty()
            else -> ""
        }
        val available=runCatching { manager.availableCommunicationDevices }.getOrDefault(emptyList())
        mutable.value = mutable.value.copy(microphoneDevice=displayInput,
            outputDevice=displayOutput,routeWarning=warning,selectedRouteId=desiredRouteId,
            routes=available.map { device -> VoiceRouteChoice(device.id,deviceLabel(device),device.type,
                communication?.id == device.id) })
    }

    private fun registerRouteMonitors(id: Int) {
        unregisterRouteMonitors()
        val devices = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                agentRoute=null
                onChangedAudioDevices(id)
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                agentRoute=null
                onChangedAudioDevices(id)
            }
        }
        val listener = AudioManager.OnCommunicationDeviceChangedListener {
            agentRoute=null
            scope.launch {
                delay(250)
                if (active(id)) updateObservedRoute(id)
            }
        }
        audioDeviceCallback = devices
        communicationListener = listener
        manager.registerAudioDeviceCallback(devices,Handler(Looper.getMainLooper()))
        manager.addOnCommunicationDeviceChangedListener(context.mainExecutor,listener)
    }

    private fun onChangedAudioDevices(id: Int) {
        scope.launch {
            delay(350)
            if (!active(id)) return@launch
            selectCommunicationRoute()
            preferMatchedMicrophone()
            delay(450)
            if (active(id)) updateObservedRoute(id)
        }
    }

    private fun unregisterRouteMonitors() {
        audioDeviceCallback?.let { runCatching { manager.unregisterAudioDeviceCallback(it) } }
        communicationListener?.let { runCatching { manager.removeOnCommunicationDeviceChangedListener(it) } }
        audioDeviceCallback=null
        communicationListener=null
    }

    @Synchronized fun refreshAudioRoute() {
        if (!running.get() || previousMode == null) return
        val id=epoch.get()
        onChangedAudioDevices(id)
    }

    private fun restoreRouting() {
        // Bluetooth permission or audio service state may change while Voice is active.
        // A failed device-clear must not skip restoration of the previous audio mode,
        // or crash the Activity when Android invokes ON_STOP / disposal cleanup.
        // A never-started or rejected mic contender has no route ownership to restore.
        previousMode?.let { oldMode ->
            runCatching { manager.clearCommunicationDevice() }
            runCatching { manager.mode = oldMode }
        }
        previousMode = null
        routeError = ""
    }

    /** Explicit correction is a new text turn, never a replay of recorded audio. */
    @Synchronized fun sendCaptionCorrection(value:String):Boolean {
        val corrected=value.trim()
        if(oneShot!=null||handsFreeAgent!=null||corrected.isBlank()||corrected.length>32_000||!running.get()||!state.value.ready)return false
        socket?.clear();asrTurns.discardPending();micBytes=0
        speechEndMs=null;gatewayAsrFinalMs=null
        submitTurn(epoch.get(),corrected)
        correctionPending=true
        mutable.update{it.copy(transcriptWarning="Pembetulan ialah giliran teks baharu, bukan pengubahan rakaman.")}
        return true
    }

    @Synchronized fun selectAudioDevice(deviceId: Int?) {
        agentRoute=null
        desiredRouteId=deviceId
        if(!running.get() || previousMode==null)return
        val id=epoch.get()
        selectCommunicationRoute()
        preferMatchedMicrophone()
        scope.launch { delay(400);if(active(id))updateObservedRoute(id) }
    }

    @Synchronized fun setPushToTalk(enabled:Boolean) {
        if(oneShot!=null||handsFreeAgent!=null||state.value.oneShotPaused)return
        if(state.value.pushToTalk==enabled)return
        mutable.update{it.copy(pushToTalk=enabled,talkHeld=false,micLevel=0f,capturingAudio=false)}
        if(running.get())reconfigure("Updating microphone mode…")
    }

    @Synchronized fun setTalkHeld(pressed:Boolean){
        if(oneShot==null&&handsFreeAgent==null)setTalkHeldInternal(pressed)
    }

    private fun setTalkHeldInternal(pressed:Boolean):Boolean {
        if(!state.value.pushToTalk)return false
        val was=state.value.talkHeld
        if(!was&&pressed&&running.get()&&socket==null&&state.value.mic){
            interruptTurn()
            retryJob?.cancel()
            attempts=0
            authRetryUsed=false
            mutable.update{it.copy(talkHeld=true)}
            openAsr(epoch.get())
            return false
        }
        if(!was&&pressed&&state.value.mic){
            interruptTurn()
            socket?.clear();asrTurns.discardPending();micBytes=0
            mutable.update{it.copy(phase="listening",message="You can speak.")}
        }
        mutable.update{it.copy(talkHeld=pressed,micLevel=if(pressed)it.micLevel else 0f,capturingAudio=pressed&&it.capturingAudio)}
        var committed=false
        if(was&&!pressed&&micBytes>0){
            if(micBytes>=3_200){speechEndMs=clockMs();committed=socket?.commit()==true} else socket?.clear()
            micBytes=0
        }
        return committed
    }

    @Synchronized fun setMic(enabled:Boolean){
        if(enabled&&state.value.oneShotPaused)return
        if(!enabled)interruptDeviceInput(reconnect=false,cancelAnswer=true)
        mutable.update{it.copy(mic=enabled,micLevel=if(enabled)it.micLevel else 0f,capturingAudio=enabled&&it.capturingAudio)}
        if(!enabled){
            socket?.clear();asrTurns.discardPending();micBytes=0
            closeAsr()
            retryJob?.cancel()
            if(!answering()&&running.get())mutable.update{it.copy(phase="paused",message="Microphone muted.")}
        }else if(running.get()&&socket==null){retryJob?.cancel();attempts=0;authRetryUsed=false;openAsr(epoch.get())}
    }
    @Synchronized fun setSpeaker(enabled: Boolean) {
        mutable.update { it.copy(speaker=enabled,playbackWriting=enabled&&it.playbackWriting,playbackLevel=if(enabled)it.playbackLevel else 0f) }
        if (!enabled) {
            val wasLocal=localSpeaking
            if(wasLocal){turnJob?.cancel();localSpeaking=false;completedTurn=true}
            invalidatePlayback()
            runCatching { outputTrack?.pause(); outputTrack?.flush(); outputTrack?.play() }
            drainJob?.cancel();drainJob=null
            if(completedTurn)finishPlaybackIfReady(epoch.get())
        }
        runCatching { outputTrack?.setVolume(if (enabled) state.value.volume else 0f) }
    }
    @Synchronized fun setVolume(volume: Float) {
        mutable.update { it.copy(volume=volume.coerceIn(0f,1f)) }
        if(state.value.volume==0f&&localSpeaking){
            turnJob?.cancel();localSpeaking=false;completedTurn=true
            invalidatePlayback();drainJob?.cancel();drainJob=null;finishPlaybackIfReady(epoch.get())
        }
        runCatching { outputTrack?.setVolume(if (state.value.speaker) state.value.volume else 0f) }
    }

    @Synchronized override fun close() {
        val parked=state.value.oneShotPaused
        epoch.incrementAndGet()
        running.set(false)
        interruptDeviceInput(reconnect=false,cancelAnswer=true)
        retryJob?.cancel(); retryJob = null
        tearDownTransport()
        supervisor.cancel()
        attempts = 0
        recentVoiceTurns.clear()
        asrTurns.reset()
        desiredRouteId = null
        mutable.value = mutable.value.copy(phase = "idle", message = "Sesi ditamatkan.",
            startedAt = null, ready = false, reconnectAttempt = 0,
            lastHeard = "", lastSpoken = "", transcriptWarning = "",
            microphoneDevice="Not verified",outputDevice="Not verified",routeWarning="",
            routes=emptyList(),selectedRouteId=null,talkHeld=false,micLevel=0f,
            mic=if(parked)true else mutable.value.mic,oneShotPhase=null,oneShotPaused=false,
            handsFreeAgentEnabled=false,handsFreeAgentProcessing=false,
            echoCancellation=false,noiseSuppression=false,automaticGainControl=false)
    }
}
