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
import android.os.Process
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.*
import java.io.IOException
import java.util.concurrent.Executors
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
    /** Without microphone, sound and connection, because another app plays. */
    val parked:Boolean=false,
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
    /** Answers of this session that were heard to their end; an interrupted one does not count. */
    val spokenTurns:Int=0,
    val playbackLevel: Float = 0f,
    val latency:VoiceLatency=VoiceLatency(),
    val asrMetrics:VoiceAsrMetrics=VoiceAsrMetrics(null,null,null,null,null,null),
    val trace:VoiceTrace=VoiceTrace()
)

/** What the engine itself observed in this conversation: counts, levels and times. Never words, sound or storage. */
data class VoiceTrace(
    val session:Int=0,val turn:Long=0,val turns:VoiceTurnCounts=VoiceTurnCounts(),
    val phaseChanges:Int=0,val transitions:List<VoiceTransition> = emptyList(),
    val speechProbability:Float=0f,val noiseFloorDb:Float=-60f,
    /** Microphones and recogniser connections open in this process, and recordings Android reports. One each is right. */
    val captures:Int=0,val connections:Int=0,val androidRecordings:Int=0,
    val routeChanges:Int=0,val deviceSampleRate:Int?=null,
    /** The longest the microphone waited to be read, and how often that was longer than its buffer holds. */
    val longestReadGapMs:Long=0,val soundLost:Int=0
)

/** A terminal GLM (or eligible Adaptive fallback) answer with its actual provider/model. */
data class VoiceTurnAnswer(val text:String,val provider:String,val model:String,val partial:Boolean=false,
    val gatewayAdmissionMs:Long?=null,val providerFirstTextMs:Long?=null,val providerCompletionMs:Long?=null,val providerDispatchCount:Int?=null)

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
    private val speechDetector:()->SpeechProbability={
        SileroSpeechDetector(context.assets.open(SileroSpeechDetector.ASSET).use{it.readBytes()})
    },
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
    private val phases=VoicePhaseLog()
    private val echoGuard=EchoGuard()
    private val asrTurns:VoiceTurns=VoiceTurns(object:VoiceTurnPort{
        override fun send(pcm:ByteArray,offset:Int,count:Int)=socket?.sendPcm(pcm,offset,count)==true
        override fun commit():Boolean {
            val id=epoch.get();val socketId=asrGeneration.get()
            scope.launch{
                delay(VoiceTurns.OVERDUE_MS+200)
                synchronized(this@LiveVoiceClient){
                    if(socketActive(id,socketId)&&asrTurnsOverdue())renewAsr(id,"ILMU did not return the transcript.",true)
                }
            }
            return socket?.commit()==true
        }
        override fun clear(){socket?.clear()}
        override fun answering()=this@LiveVoiceClient.answering()
        override fun spokenNow()=if(localSpeaking||echoGuard.recent(clockMs()))state.value.lastSpoken else ""
        override fun language()=spokenLanguage
        override fun hold()=holdAnswer()
        override fun release()=resumeAnswer()
        override fun transcribing()=enter(VoicePhase.THINKING,"Transcribing speech…","speech ended")
        override fun listening(doubt:TranscriptEvidence.Doubt?)=enter(VoicePhase.LISTENING,when(doubt){
            null -> "Listening. You can speak."
            TranscriptEvidence.Doubt.OTHER_LANGUAGE -> "That sounded like another language. Choose it in the voice menu."
            else -> "No speech was recognized."
        },if(doubt==null)"no speech" else "transcript refused: "+doubt.name.lowercase())
        override fun submit(question:String,speechEndMs:Long){
            this@LiveVoiceClient.speechEndMs=speechEndMs
            submitTurn(epoch.get(),question)
        }
    })
    private fun asrTurnsOverdue():Boolean=asrTurns.overdue(clockMs())
    /** The answer waits while the user may be asking something else. */
    @Volatile private var held=false
    /** The answer in the making or in the air, and how much of it was heard. */
    private var answer:HeardAnswer?=null
    @Volatile private var answerHeard=false
    /** The chosen microphone is not in use yet: what is captured meanwhile comes from another one. */
    @Volatile private var routeSettling=false
    private val gateResets=AtomicInteger(0)
    private var routeJob:Job?=null
    private var ownedRoute:AudioDeviceInfo?=null
    @Volatile private var correctionPending=false
    private var socket:IlmuAsrSession?=null
    @Volatile private var spokenLanguage="ms"
    @Volatile private var chosenVoice="voice_1"
    @Volatile private var turnHandler:(suspend (String,List<VoiceContextTurn>,String,(String)->Unit,(String)->Unit)->VoiceTurnAnswer)?=null
    private var turnJob:Job?=null
    private var drainJob:Job?=null
    @Volatile private var turnGeneration=0L
    private var micBytes=0
    private var speechEndMs:Long?=null
    private var gatewayAsrFinalMs:Long?=null
    private data class ActiveTiming(val generation:Int,val trace:VoiceTurnTiming,@Volatile var initialUnderruns:Int?=null)
    @Volatile private var timing:ActiveTiming?=null
    /** The only place that changes the phase, so that what is shown is what the engine does, and why is known. */
    @Synchronized private fun enter(to:VoicePhase,message:String?,why:String,also:(VoiceState)->VoiceState={it}){
        val from=VoicePhase.of(state.value.phase)
        if(!phases.allows(from,to))return
        phases.add(clockMs(),from,to,why)
        mutable.update{current->also(current).let{next->next.copy(phase=to.wire,message=message?:next.message,
            trace=next.trace.copy(session=epoch.get(),turn=turnGeneration,turns=asrTurns.counts,
                phaseChanges=phases.total,transitions=if(from==to)next.trace.transitions else phases.recent()))}}
    }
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
    @Synchronized fun setSpokenLanguage(language:String) {
        val next=language.takeIf{it in setOf("ms","en","zh")}?: "ms"
        if(next==spokenLanguage)return
        spokenLanguage=next
        if(running.get()) reconfigure("Updating speech language…")
    }
    fun setVoice(voice:String){if(voice in IlmuVoiceTransport.VOICES)chosenVoice=voice}
    @Volatile private var speed=1.0
    /** How fast Aksara speaks, from the next part of an answer on. */
    fun setVoiceSpeed(value:Double){if(value.isFinite())speed=value.coerceIn(IlmuVoiceTransport.SPEEDS)}
    private var connectJob: Job? = null
    private var retryJob: Job? = null
    private var microphoneJob: Job? = null
    private var playbackJob: Job? = null
    private var packetQueue = Channel<Pair<Int, ByteArray>>(32)
    private var recorder: AudioRecord? = null
    private var outputTrack: AudioTrack? = null
    private val lips = HeardLips(IlmuVoiceTransport.OUTPUT_HZ)
    /** The mouth of the voice that is heard now (a, i, u, e, o), and how open it is. Any thread; zeros when nothing plays. */
    fun mouth(out: FloatArray): Float = lips.read(outputTrack, out)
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

    private var onTerminal: (() -> Unit)? = null
    @Synchronized fun start(onTerminated: () -> Unit = {}) {
        if (!running.compareAndSet(false, true)) return
        onTerminal = onTerminated
        if(!captureConsent()){
            running.set(false)
            finishLease()
            enter(VoicePhase.ERROR,"ILMU Voice Data is off.","consent"){it.copy(ready=false)}
            return
        }
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            running.set(false)
            finishLease()
            enter(VoicePhase.ERROR,"Microphone permission is needed.","permission"){it.copy(ready=false)}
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
        asrTurns.startOver()
        phases.startOver()
        enter(VoicePhase.CONNECTING,"Connecting to ILMU Voice…","start"){it.copy(startedAt = null, ready = false, trace = VoiceTrace(),
            lastHeard = "", lastSpoken = "", transcriptWarning = "",latency=VoiceLatency(),
            microphoneDevice = "Not verified", outputDevice = "Not verified", routeWarning = "",
            routes = emptyList(), selectedRouteId = null, talkHeld = false, micLevel = 0f,
            echoCancellation = false, noiseSuppression = false, automaticGainControl = false)}
        connect()
    }

    /** Reconfiguration only replaces speech recognition. An admitted GLM/TTS turn stays on its route. */
    @Synchronized private fun reconfigure(reason:String){
        val id=epoch.get()
        retryJob?.cancel()
        closeAsr()
        attempts=0
        mutable.update{it.copy(ready=false,message=reason)}
        if(active(id))openAsr(id)
    }

    @Synchronized private fun connect(){
        if(!running.get())return
        openAsr(epoch.incrementAndGet())
    }

    /** The conversation goes on without microphone, sound and connection until [resume]. */
    @Synchronized fun park(why:String){
        if(!running.get()||state.value.parked)return
        epoch.incrementAndGet()
        // The sound that was lent to a call is given up with the rest; nothing will give it back.
        focusSuspended=false
        retryJob?.cancel();retryJob=null
        tearDownTransport()
        enter(VoicePhase.PAUSED,why,"parked"){it.copy(parked=true,ready=false,talkHeld=false)}
    }
    /** Takes up a conversation that was parked, or one whose recogniser was given up. */
    @Synchronized fun resume(){
        if(!running.get()||focusSuspended)return
        if(state.value.parked){attempts=0;authRetryUsed=false;connect()}
        else if(state.value.phase=="paused"&&state.value.mic&&socket==null&&connectJob?.isActive!=true){
            retryJob?.cancel();attempts=0;authRetryUsed=false;openAsr(epoch.get())
        }
    }

    private fun socketActive(id:Int,socketId:Int)=active(id)&&asrGeneration.get()==socketId
    private fun answering()=turnJob?.isActive==true||completedTurn||queuedPackets.get()>0

    @Synchronized private fun openAsr(id:Int){
        if(!active(id))return
        if(state.value.parked)mutable.update{it.copy(parked=false)}
        val socketId=asrGeneration.incrementAndGet()
        asrTurns.disconnected()
        gateResets.incrementAndGet()
        micBytes=0
        speechEndMs=null;gatewayAsrFinalMs=null
        mutable.update{it.copy(asrMetrics=VoiceAsrMetrics(null,null,null,null,null,null))}
        if(answering())mutable.update{it.copy(ready=false,reconnectAttempt=attempts)}
        else if(state.value.startedAt==null)enter(VoicePhase.CONNECTING,"Connecting to ILMU Voice…","connect"){it.copy(ready=false,reconnectAttempt=attempts)}
        else enter(VoicePhase.RECOVERING,"Reconnecting voice…","connect"){it.copy(ready=false,reconnectAttempt=attempts)}
        connectJob=scope.launch{
            try{
                if(!captureConsent()){endWithError("ILMU Voice Data is off.");return@launch}
                val session=transport.openAsr(spokenLanguage,manual=true,onMetrics={observeAsrMetrics(id,socketId,it)}){consume(it,id,socketId)}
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
                            mutable.update{it.copy(ready=true)}
                            startListening("recogniser ready")
                        }
                    }
                    delay(30_000)
                    if(socketActive(id,socketId)&&state.value.ready)synchronized(this@LiveVoiceClient){attempts=0}
                }catch(e:CancellationException){throw e}
                catch(e:Exception){recover(id,"Audio could not be started: "+(e.message?:"unavailable"),false)}
            }
            // The phone ends every turn itself, so the recogniser only acknowledges and transcribes.
            is IlmuAsrEvent.SpeechStarted, is IlmuAsrEvent.SpeechStopped -> Unit
            is IlmuAsrEvent.Committed -> asrTurns.committed(event.itemId)
            is IlmuAsrEvent.Transcript -> if(!focusSuspended&&!correctionPending)asrTurns.transcript(event.itemId,event.text)
            is IlmuAsrEvent.Failure -> if(event.code=="asr_transcription_failed"||event.code.endsWith("commit_empty")){
                asrTurns.failed(event.itemId)
            }else if(event.code=="asr_http_401"&&!authRetryUsed){
                authRetryUsed=true
                closeAsr()
                retryJob?.cancel()
                if(answering())mutable.update{it.copy(transcriptWarning="Refreshing voice installation identity…")}
                else enter(VoicePhase.RECOVERING,"Refreshing voice installation identity…","identity")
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
        asrTurns.disconnected()
        gateResets.incrementAndGet()
        mutable.update{it.copy(ready=false,capturingAudio=false,micLevel=0f)}
    }

    /** The ASR lifetime is independent of the already-admitted text/audio answer.
     * A PTT/muted idle connection parks, without paying for a replacement or stopping GLM/TTS. */
    @Synchronized private fun renewAsr(id:Int,reason:String,retryable:Boolean){
        if(!active(id))return
        closeAsr()
        retryJob?.cancel()
        val listening=VoiceAudioPolicy.captureAllowed(state.value.mic,state.value.pushToTalk,state.value.talkHeld)&&!focusSuspended
        if(!retryable||!listening||attempts>=3){
            if(answering())mutable.update{it.copy(transcriptWarning=reason)}
            else enter(VoicePhase.PAUSED,if(retryable)"Voice is paused. Enable the microphone or hold to speak." else reason,"recogniser: "+reason)
            return
        }
        val next=++attempts
        if(!answering())enter(VoicePhase.RECOVERING,reason,"recogniser: "+reason){it.copy(reconnectAttempt=next)}
        retryJob=scope.launch{
            delay(VoiceRecoveryPolicy.backoffMs(next,Random.nextLong(0,250)))
            if(active(id))openAsr(id)
        }
    }

    private fun remember(turns:List<VoiceContextTurn>){
        turns.forEach{recentVoiceTurns.addLast(it)}
        while(recentVoiceTurns.size>24)recentVoiceTurns.removeFirst()
        if(turns.isNotEmpty())runCatching{onCompletedTurns(turns)}
    }
    /** An answer that was cut short stays in the conversation as far as it was heard, so that it can be taken up again. */
    private fun keepHeard(){
        val cut=answer?:return
        answer=null
        val head=runCatching{outputTrack?.playbackHeadPosition}.getOrNull()?.toLong()?.and(0xFFFFFFFFL)?:return
        val heard=cut.until(head)?:return
        val whole=cut.saved
        if(whole==null){
            if(heard.isNotBlank())remember(VoiceContextSync.completedTurns(cut.question,heard+HeardAnswer.CUT))
            return
        }
        if(heard.length>=whole.trim().length)return
        val last=recentVoiceTurns.lastOrNull()?.takeIf{it.role=="assistant"&&it.content==whole.trim()}?:return
        recentVoiceTurns.removeLast()
        recentVoiceTurns.addLast(last.copy(heard=heard+HeardAnswer.CUT))
    }
    /** Something of the conversation was deleted: what is kept here could bring it back. */
    @Synchronized fun forgetConversation(){recentVoiceTurns.clear();answer=null;asrTurns.answered()}

    @Synchronized private fun interruptTurn(){
        keepHeard()
        ++turnGeneration
        turnJob?.cancel();turnJob=null
        drainJob?.cancel();drainJob=null
        completedTurn=false
        correctionPending=false
        held=false
        answerHeard=false
        invalidatePlayback()
        runCatching{outputTrack?.pause();outputTrack?.flush();if(!focusSuspended)outputTrack?.play()}
        writtenFrames.set(runCatching{outputTrack?.playbackHeadPosition}.getOrNull()?.toLong()?.and(0xFFFFFFFFL)?:0L)
    }

    /** Speaking over the answer silences it at once. It is given up only when a question was really asked. */
    private fun holdAnswer(){
        if(localSpeaking){interruptTurn();enter(VoicePhase.LISTENING,"Listening to you…","interrupted");return}
        held=true
        runCatching{outputTrack?.pause()}
        enter(VoicePhase.LISTENING,"Listening to you…","interrupted"){it.copy(playbackWriting=false,playbackLevel=0f)}
    }
    private fun resumeAnswer(){
        held=false
        if(!focusSuspended)runCatching{outputTrack?.play()}
        if(!answering()){startListening("nothing was asked");return}
        if(answerHeard||queuedPackets.get()>0)enter(VoicePhase.SPEAKING,"Aksara tengah jawab…","nothing was asked")
        else enter(VoicePhase.THINKING,"Aksara is preparing the reply…","nothing was asked")
    }
    /** Listening is shown once the recogniser and the chosen microphone are both there. */
    @Synchronized private fun startListening(why:String){
        if(!running.get()||answering()||focusSuspended||!state.value.ready)return
        if(routeSettling&&VoiceAudioPolicy.captureAllowed(state.value.mic,state.value.pushToTalk,state.value.talkHeld)){
            mutable.update{it.copy(message="Connecting the headset microphone…")}
            return
        }
        enter(VoicePhase.LISTENING,"Listening. You can speak.",why){it.copy(startedAt=it.startedAt?:System.currentTimeMillis())}
    }

    @Synchronized private fun submitTurn(id:Int,question:String){
        if(!captureConsent())return
        val handler=turnHandler
        if(handler==null){enter(VoicePhase.LISTENING,"The voice chat adapter is unavailable.","no adapter"){it.copy(lastHeard=question)};return}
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
        val heard=HeardAnswer(question,writtenFrames.get(),language)
        answer=heard
        enter(VoicePhase.THINKING,"Aksara is preparing the reply…","question"){it.copy(lastHeard=question,lastSpoken="",transcriptWarning="",latency=activeTiming.trace.snapshot())}
        turnJob=scope.launch{
            fun current()=active(id)&&turnGeneration==generation&&!focusSuspended&&captureConsent()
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
                                // The text keeps its emoji and marks; only the voice goes without them.
                                val said=VoiceTtsText.live(part)
                                heard.part(part)
                                if(said.isEmpty()){heard.partDone();continue}
                                observeTiming(activeTiming){ttsRequest(said.codePointCount(0,said.length))}
                                transport.speak(said,voice,language,speed,onMetrics={metrics->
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
                                        heard.sound(packet.size)
                                        offset=end
                                        if(state.value.phase!="speaking"&&!held)synchronized(this@LiveVoiceClient){if(current()&&!held)enter(VoicePhase.SPEAKING,"Aksara tengah jawab…","first sound")}
                                    }
                                }
                                heard.partDone()
                            }
                            null
                        }catch(_:PlaybackMuted){null}
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){e}
                    }
                    try {
                        val answer=handler(question,history,language,{partial->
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
                            mutable.update{it.copy(lastSpoken=answer.text,transcriptWarning=if(answer.partial)"The answer is incomplete." else "")}
                            if(!answer.partial){
                                val completed=VoiceContextSync.completedTurns(question,answer.text,answer.provider,answer.model)
                                // It is in the history now, so a question that follows is not joined to it.
                                asrTurns.answered()
                                remember(completed)
                                heard.saved=answer.text
                            }
                        }
                        if(!speech.finish(answer.text)){
                            // An incompatible terminal can never cause a paid replay. The text receipt
                            // is still authoritative; already-spoken audio is not manufactured again.
                            synthesis.cancelAndJoin()
                            synchronized(this@LiveVoiceClient){if(current()){
                                this@LiveVoiceClient.answer=null
                                invalidatePlayback()
                                runCatching{outputTrack?.pause();outputTrack?.flush();if(!focusSuspended)outputTrack?.play()}
                                writtenFrames.set(runCatching{outputTrack?.playbackHeadPosition}.getOrDefault(0)?.toLong()?.and(0xFFFFFFFFL)?:0L)
                                mutable.update{it.copy(transcriptWarning="Voice text changed before completion; the final text is kept.")}
                            }}
                        } else {
                            val failed=synthesis.await()
                            if(failed!=null){
                                if(receivedPrimaryAudio||!current()||!state.value.speaker||!localFallbackAllowed())throw failed
                                while(held)delay(20)
                                if(!current())return@coroutineScope
                                localSpeaking=true
                                mutable.update{it.copy(transcriptWarning="ILMU speech unavailable; using installed offline voice.")}
                                try{
                                    if(!OfflineVoicePlayback.speak(context,answer.text,language,state.value.volume,speed){speaking->
                                        synchronized(this@LiveVoiceClient){if(current()){if(speaking)asrTurns.answered();enter(if(speaking)VoicePhase.SPEAKING else VoicePhase.THINKING,null,"offline voice"){it.copy(playbackWriting=speaking)}}}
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
            }catch(e:CancellationException){throw e}
            catch(_:Exception){
                synchronized(this@LiveVoiceClient){
                    if(current()){
                        completedTurn=true
                        asrTurns.answered()
                        mutable.update{it.copy(transcriptWarning="Voice reply interrupted; any completed text is kept.")}
                        finishPlaybackIfReady(id)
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
                    // Heard to its end. One that broke off is kept as far as it was spoken.
                    if(answer?.saved==null)keepHeard() else answer=null
                    asrTurns.answered()
                    if(!focusSuspended&&state.value.phase!="paused"){
                        val done={it:VoiceState->it.copy(spokenTurns=it.spokenTurns+1)}
                        if(!state.value.ready)enter(VoicePhase.PAUSED,"Speech paused. Enable the microphone or hold to speak.","answer heard",done)
                        else if(asrTurns.transcribing)enter(VoicePhase.THINKING,"Transcribing speech…","answer heard",done)
                        else enter(VoicePhase.LISTENING,"Listening.","answer heard",done)
                    }
                }
            }
        }
    }

    @Suppress("MissingPermission")
    @Synchronized private fun prepareAudio(id: Int) {
        if (!active(id) || recorder != null) return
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
                    // Another app plays from now on. Its sound comes first; the conversation waits for its page.
                    AudioManager.AUDIOFOCUS_LOSS -> if(active(id)) park("The sound belongs to another app.")
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if(active(id)) {
                        focusSuspended = true
                        synchronized(this@LiveVoiceClient){interruptTurn();asrTurns.discard();gateResets.incrementAndGet();micBytes=0}
                        runCatching { outputTrack?.pause(); outputTrack?.flush() }
                        enter(VoicePhase.PAUSED,"Audio is paused by a call or another app.","audio focus lost"){it.copy(micLevel=0f,capturingAudio=false)}
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> if(active(id) && focusSuspended) {
                        focusSuspended = false
                        runCatching { outputTrack?.play() }
                        enter(VoicePhase.LISTENING,"Audio restored. You can speak.","audio focus back")
                        // A long call outlasts the recogniser's connection.
                        synchronized(this@LiveVoiceClient){
                            if(socket==null&&connectJob?.isActive!=true&&state.value.mic&&!state.value.pushToTalk){
                                retryJob?.cancel();attempts=0;authRetryUsed=false;openAsr(id)
                            }
                        }
                        refreshAudioRoute()
                    }
                }
            }.build()
        check(manager.requestAudioFocus(focus!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { "Audio focus ditolak." }
        previousMode = manager.mode
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        echoGuard.forget()
        routeSettling = true // Decided by the first route request, right after this.
        route(id,0)
        registerRouteMonitors(id)
        val minInput = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        check(minInput > 0) { "The 16 kHz microphone format is not supported." }
        val input = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            // Sound that is not read in time is lost without a word. Room for a second costs no delay: a read returns
            // as soon as its own few milliseconds are there.
            .setBufferSizeInBytes(maxOf(VoiceAudioPolicy.CAPTURE_BUFFER_BYTES, minInput * 2)).build()
        recorder = input // teardown owns even an uninitialized native handle
        liveCaptures.incrementAndGet()
        check(input.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord failed." }
        preferMatchedMicrophone()
        input.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener{
            // Another microphone took over by itself. Half a sentence from each is not a sentence.
            if(active(id)&&!routeSettling)synchronized(this){asrTurns.cut();gateResets.incrementAndGet()}
            if(active(id))scope.launch{updateObservedRoute(id)}
        },Handler(Looper.getMainLooper()))
        if (AcousticEchoCanceler.isAvailable()) echo = runCatching { AcousticEchoCanceler.create(input.audioSessionId)?.apply { enabled = true } }.getOrNull()
        // Made for the ear of a caller. They thin out the consonants a recogniser needs, and a headset has already done
        // it once. Android turns the suppressor on by itself for calls, so it is taken in order to turn it off.
        if (NoiseSuppressor.isAvailable()) noise = runCatching { NoiseSuppressor.create(input.audioSessionId)?.apply { enabled = false } }.getOrNull()
        if (AutomaticGainControl.isAvailable()) gain = runCatching { AutomaticGainControl.create(input.audioSessionId)?.apply { enabled = false } }.getOrNull()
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
            var refused=0
            for ((packetGeneration, bytes) in transportQueue) {
                if (!active(id)) break
                try {
                    if (packetGeneration == playbackGeneration.get() && state.value.speaker && !focusSuspended) {
                        var offset = 0
                        while (offset < bytes.size && active(id) && packetGeneration == playbackGeneration.get() && state.value.speaker && !focusSuspended) {
                            if(held){delay(20);continue}
                            mutable.update { current ->
                                if(active(id) && packetGeneration==playbackGeneration.get() && current.speaker && !focusSuspended && !held)
                                    current.copy(playbackWriting=true)
                                else current
                            }
                            val first=firstWriteGeneration!=packetGeneration
                            val beforeHead=if(first)runCatching{playback.playbackHeadPosition}.getOrNull() else null
                            if(first)timing?.takeIf{it.generation==packetGeneration}?.initialUnderruns=runCatching{playback.underrunCount}.getOrNull()
                            val count = playback.write(bytes, offset, bytes.size - offset, AudioTrack.WRITE_BLOCKING)
                            // A track that is paused or flushed during the write takes nothing; that is not a failure.
                            if (count < 0 || count == 0 && ++refused >= 50) throw IOException("AudioTrack write: " + count)
                            if(count==0){delay(10);continue}
                            refused=0
                            if(packetGeneration==playbackGeneration.get()){
                                if(first){
                                    firstWriteGeneration=packetGeneration
                                    synchronized(this@LiveVoiceClient){if(packetGeneration==playbackGeneration.get()){answerHeard=true;asrTurns.answered()}}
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
                                lips.push(playback, bytes, offset, count)
                            }
                            if(offset==0) {
                                val level=VoiceAudioPolicy.rms(bytes,count)
                                echoGuard.played(level*state.value.volume,clockMs())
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
        // A thread of its own, ahead of drawing and downloads: a microphone cannot wait its turn.
        val captureThread = Executors.newSingleThreadExecutor { work ->
            Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO); work.run() }, "AksaraVoiceCapture")
        }.asCoroutineDispatcher()
        microphoneJob = scope.launch(captureThread) {
            val frame = ByteArray(1920)
            val bufferMs = input.bufferSizeInFrames / 16L
            var readAt = 0L
            var rejected = 0
            var routeSampled = false
            var levelAt = 0L
            var sentAt = clockMs()
            var gate:SpeechGate? = null
            var detector:SpeechProbability? = null
            var resets = gateResets.get()
            val silence = ByteArray(640)
            try { while (active(id) && isActive) {
                if(!captureConsent()){
                    if(active(id))recover(id,"ILMU Voice Data is off.",false)
                    break
                }
                if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
                    if(active(id))recover(id,"Microphone permission was withdrawn. Allow it again before starting Voice.",false)
                    break
                }
                val selected=state.value
                val shouldCapture=selected.ready&&VoiceAudioPolicy.captureAllowed(selected.mic,selected.pushToTalk,selected.talkHeld)&&
                    !focusSuspended&&!correctionPending
                if(!shouldCapture){
                    readAt=0L
                    if(input.recordingState==AudioRecord.RECORDSTATE_RECORDING)runCatching{input.stop()}
                    mutable.update{if(active(id))it.copy(micLevel=0f,capturingAudio=false)else it}
                    // No periodic 20ms work while parked. State changes wake immediately;
                    // a bounded safety recheck covers permission/consent changed outside this flow.
                    VoiceAudioPolicy.awaitCaptureChange(mutable) {
                        it.ready && VoiceAudioPolicy.captureAllowed(it.mic,it.pushToTalk,it.talkHeld) &&
                            !focusSuspended && !correctionPending
                    }
                    continue
                }
                val frameBytes = VoiceAudioPolicy.captureBytes(runCatching { manager.communicationDevice?.type }.getOrNull())
                if(input.recordingState!=AudioRecord.RECORDSTATE_RECORDING){
                    try{input.startRecording()}catch(_:Exception){if(active(id))recover(id,"Microphone could not be started.",false);break}
                }
                val n = try { input.read(frame, 0, frameBytes, AudioRecord.READ_BLOCKING) }
                    catch(e:SecurityException){if(active(id))recover(id,"Microphone permission is unavailable.",false);break}
                    catch(e:Exception){if(active(id))recover(id,"Microphone disconnected.",true);break}
                if (n < 0) { if (active(id)) recover(id, "AudioRecord read: " + n, true); break }
                val readNow=clockMs()
                val gapMs=if(readAt==0L)0L else readNow-readAt
                readAt=readNow
                if(gapMs>bufferMs||gapMs>state.value.trace.longestReadGapMs)mutable.update{
                    it.copy(trace=it.trace.copy(longestReadGapMs=maxOf(it.trace.longestReadGapMs,gapMs),
                        soundLost=it.trace.soundLost+(if(gapMs>bufferMs)1 else 0)))
                }
                // The headset's microphone takes a moment. Until then this is the phone's, and not what was chosen.
                if(routeSettling&&!selected.pushToTalk){
                    if(state.value.capturingAudio)mutable.update{it.copy(capturingAudio=false,micLevel=0f)}
                    continue
                }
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
                                current.copy(micLevel=level,captureFrameMs=frameBytes/32,trace=current.trace.copy(turns=asrTurns.counts,
                                    speechProbability=gate?.probability?:0f,noiseFloorDb=gate?.noiseFloorDb?:-60f))
                            else current
                        }
                    }
                    val clock=clockMs()
                    val events=if(selected.pushToTalk)emptyList() else {
                        if(gate==null)try{
                            detector=speechDetector()
                            gate=SpeechGate(detector,echoGuard)
                        }catch(e:CancellationException){throw e}
                        catch(_:Throwable){if(active(id))recover(id,"Speech detection could not be started. Hold to speak still works.",false);break}
                        val asked=gateResets.get()
                        if(asked!=resets){resets=asked;gate.reset()}
                        if(localSpeaking)echoGuard.played(.1f*state.value.volume,clock)
                        gate.accept(frame,n-n%2,clock)
                    }
                    // Push to talk sends what is said while the button is held. Otherwise only speech leaves the phone.
                    val sent = synchronized(this@LiveVoiceClient) {
                        val current=state.value
                        if(!active(id)||!current.ready||!VoiceAudioPolicy.captureAllowed(current.mic,current.pushToTalk,current.talkHeld)||
                            focusSuspended||correctionPending||current.pushToTalk!=selected.pushToTalk) null
                        else if(current.pushToTalk)socket?.sendPcm(frame,0,n-n%2)?.also{if(it)micBytes+=n-n%2}==true
                        // What was measured before the connection or the microphone changed belongs to neither.
                        else if(resets!=gateResets.get())null
                        else {
                            if(asrTurns.busy)sentAt=clock
                            var delivered=events.all{asrTurns.heard(it,clock)}
                            // Both the gateway and ILMU close a connection that is silent for long.
                            if(delivered&&!asrTurns.busy&&clock-sentAt>=KEEP_OPEN_MS){
                                sentAt=clock
                                delivered=socket?.sendPcm(silence)==true&&socket?.clear()==true
                            }
                            delivered
                        }
                    }
                    if(sent==null){
                        mutable.update{if(active(id))it.copy(capturingAudio=false,micLevel=0f)else it}
                        continue
                    }
                    mutable.update { current ->
                        val capturing=sent && VoiceAudioPolicy.captureAllowed(current.mic,current.pushToTalk,current.talkHeld) && !focusSuspended && !correctionPending
                        if(!active(id)||current.capturingAudio==capturing)current else current.copy(capturingAudio=capturing)
                    }
                    // A sentence with a piece missing is not transcribed as if it were whole.
                    if (sent) rejected = 0 else if (++rejected >= (if(selected.pushToTalk)3 else 1)) {
                        renewAsr(id,"ILMU is not receiving microphone audio.",true)
                        rejected=0
                    }
                } else if(active(id) && state.value.capturingAudio) {
                    mutable.update { if(active(id))it.copy(capturingAudio=false,micLevel=0f) else it }
                }
            } } finally { detector?.close() }
        }.also{job->job.invokeOnCompletion{captureThread.close()}}
    }

    @Synchronized private fun recover(id: Int, why: String, retryable: Boolean, retryAfterSeconds: Long = 0L) {
        if (!active(id)) return
        if (!retryable) { endWithError(why); return }
        val next = attempts + 1
        if (next > 3) { endWithError("Voice could not be restored after three attempts. " + why); return }
        attempts = next
        val invalidated = epoch.incrementAndGet()
        tearDownTransport()
        enter(VoicePhase.RECOVERING,why,"audio: "+why){it.copy(ready = false, reconnectAttempt = next)}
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
        enter(VoicePhase.ERROR,why,why){it.copy(ready=false,lastHeard=previous.lastHeard,lastSpoken=previous.lastSpoken,
            transcriptWarning=previous.transcriptWarning)}
    }

    @Synchronized private fun tearDownTransport() {
        closeAsr()
        interruptTurn()
        microphoneJob?.cancel(); microphoneJob = null
        runCatching { recorder?.stop() }; recorder?.let { runCatching { it.release() };liveCaptures.decrementAndGet() }; recorder = null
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
        routeJob?.cancel(); routeJob = null
        routeSettling = false
        runCatching { unregisterRouteMonitors() }
        runCatching { restoreRouting() }
        completedTurn = false
        // Only completed turns belong in reconnect context. Never merge an
        // interrupted fragment with speech from the replacement socket.
        correctionPending = false
    }

    /** Call-mode route is duplex. Never force speakerphone while Bluetooth is attached. */
    private fun selectCommunicationRoute():Boolean {
        routeError = ""
        var changed = false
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
            // Asking again for the route in use makes some phones drop and reopen the Bluetooth link.
            if (selected != null && (ownedRoute?.id != selected.id || manager.communicationDevice?.id != selected.id)) {
                changed = true
                if (manager.setCommunicationDevice(selected)) ownedRoute = selected
                else {
                    ownedRoute = null
                    routeError = "Android refused the selected audio route. Check the earphone connection."
                }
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
        return changed
    }

    /**
     * The one owner of route changes. A newer request replaces the one before it, so that a headset that announces
     * itself as several devices is connected once. Until its own microphone delivers, nothing is listened to.
     */
    @Synchronized private fun route(id:Int,afterMs:Long){
        routeJob?.cancel()
        routeJob=scope.launch{
            delay(afterMs)
            val waits=synchronized(this@LiveVoiceClient){
                if(!active(id))return@launch
                val changed=selectCommunicationRoute()
                preferMatchedMicrophone()
                val waits=(changed||routeSettling)&&VoiceAudioRoute.settles(ownedRoute?.type)
                if(changed){
                    echoGuard.forget()
                    asrTurns.cut();gateResets.incrementAndGet()
                    mutable.update{it.copy(trace=it.trace.copy(routeChanges=it.trace.routeChanges+1))}
                }
                routeSettling=waits
                if(!waits&&state.value.phase in setOf("connecting","reconnecting"))startListening("microphone ready")
                waits
            }
            if(waits){
                val from=clockMs()
                var asked=false
                while(active(id)){
                    val waited=clockMs()-from
                    val input=runCatching{recorder?.routedDevice?.type}.getOrNull()
                    if(VoiceAudioRoute.settled(ownedRoute?.type,input,waited))break
                    if(!asked&&waited>=VoiceAudioRoute.SETTLE_MS/2)synchronized(this@LiveVoiceClient){
                        asked=true
                        if(active(id)){selectCommunicationRoute();preferMatchedMicrophone()}
                    }
                    delay(100)
                }
            } else delay(300)
            synchronized(this@LiveVoiceClient){
                if(!active(id))return@launch
                if(routeSettling){routeSettling=false;gateResets.incrementAndGet()}
                if(state.value.phase in setOf("connecting","reconnecting","paused"))startListening("microphone ready")
            }
            updateObservedRoute(id)
            delay(1_200)
            updateObservedRoute(id)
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
        val microphone = inputs.firstOrNull { it.type == micType }
        // A headset that left must not stay the wanted microphone of the next route.
        if (microphone == null) { capture.setPreferredDevice(null); return }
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
        val recordings = runCatching { manager.activeRecordingConfigurations.size }.getOrDefault(0)
        val rate = runCatching { recorder?.activeRecordingConfiguration?.format?.sampleRate }.getOrNull()
        mutable.update { it.copy(microphoneDevice=displayInput,
            outputDevice=displayOutput,routeWarning=warning,selectedRouteId=desiredRouteId,
            routes=available.map { device -> VoiceRouteChoice(device.id,deviceLabel(device),device.type,
                communication?.id == device.id) },
            trace=it.trace.copy(captures=liveCaptures.get(),connections=IlmuAsrSession.live.get(),
                androidRecordings=recordings,deviceSampleRate=rate)) }
    }

    private fun registerRouteMonitors(id: Int) {
        unregisterRouteMonitors()
        val devices = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                onChangedAudioDevices(id)
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                onChangedAudioDevices(id)
            }
        }
        val listener = AudioManager.OnCommunicationDeviceChangedListener {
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

    /** Several devices of one headset appear within a moment of each other. */
    private fun onChangedAudioDevices(id: Int) = route(id,350)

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
        runCatching { manager.clearCommunicationDevice() }
        previousMode?.let { oldMode -> runCatching { manager.mode = oldMode } }
        previousMode = null
        ownedRoute = null
        routeError = ""
    }

    /** Explicit correction is a new text turn, never a replay of recorded audio. */
    @Synchronized fun sendCaptionCorrection(value:String):Boolean {
        val corrected=value.trim()
        if(corrected.isBlank()||corrected.length>32_000||!running.get()||!state.value.ready)return false
        asrTurns.discard();asrTurns.answered();gateResets.incrementAndGet();micBytes=0
        speechEndMs=null;gatewayAsrFinalMs=null
        submitTurn(epoch.get(),corrected)
        correctionPending=true
        mutable.update{it.copy(transcriptWarning="Pembetulan ialah giliran teks baharu, bukan pengubahan rakaman.")}
        return true
    }

    @Synchronized fun selectAudioDevice(deviceId: Int?) {
        desiredRouteId=deviceId
        if(!running.get() || previousMode==null)return
        route(epoch.get(),0)
    }

    @Synchronized fun setPushToTalk(enabled:Boolean) {
        if(state.value.pushToTalk==enabled)return
        asrTurns.cut();gateResets.incrementAndGet()
        if(micBytes>0){socket?.clear();micBytes=0}
        mutable.update{it.copy(pushToTalk=enabled,talkHeld=false,micLevel=0f,capturingAudio=false)}
        // The same connection serves both ways of speaking; one that was parked is opened again.
        if(running.get()&&!enabled&&socket==null&&connectJob?.isActive!=true&&state.value.mic){
            retryJob?.cancel();attempts=0;authRetryUsed=false;openAsr(epoch.get())
        }
    }

    @Synchronized fun setTalkHeld(pressed:Boolean){
        if(!state.value.pushToTalk)return
        val was=state.value.talkHeld
        if(!was&&pressed&&running.get()&&socket==null&&state.value.mic){
            interruptTurn()
            retryJob?.cancel()
            attempts=0
            authRetryUsed=false
            mutable.update{it.copy(talkHeld=true)}
            openAsr(epoch.get())
            return
        }
        if(!was&&pressed&&state.value.mic){
            interruptTurn()
            asrTurns.discard();micBytes=0
            enter(VoicePhase.LISTENING,"You can speak.","talk held")
        }
        mutable.update{it.copy(talkHeld=pressed,micLevel=if(pressed)it.micLevel else 0f,capturingAudio=pressed&&it.capturingAudio)}
        if(was&&!pressed&&micBytes>0){
            if(micBytes>=3_200)asrTurns.released(micBytes/32L,clockMs()) else socket?.clear()
            micBytes=0
        }
    }

    @Synchronized fun setMic(enabled:Boolean){
        mutable.update{it.copy(mic=enabled,micLevel=if(enabled)it.micLevel else 0f,capturingAudio=enabled&&it.capturingAudio)}
        if(!enabled){
            closeAsr()
            retryJob?.cancel()
            if(!answering()&&running.get())enter(VoicePhase.PAUSED,"Microphone muted.","muted")
        }else if(running.get()&&socket==null){retryJob?.cancel();attempts=0;authRetryUsed=false;openAsr(epoch.get())}
    }
    @Synchronized fun setSpeaker(enabled: Boolean) {
        mutable.update { it.copy(speaker=enabled,playbackWriting=enabled&&it.playbackWriting,playbackLevel=if(enabled)it.playbackLevel else 0f) }
        if (!enabled) {
            // From here on the answer is read, not heard.
            answer=null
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

    /** The terminal callback owns the exact admitted UI lease, not a state notification. */
    private fun finishLease() {
        val release = onTerminal
        onTerminal = null
        release?.invoke()
    }

    @Synchronized override fun close() {
        epoch.incrementAndGet()
        running.set(false)
        retryJob?.cancel(); retryJob = null
        tearDownTransport()
        finishLease()
        supervisor.cancel()
        attempts = 0
        recentVoiceTurns.clear()
        asrTurns.startOver()
        desiredRouteId = null
        enter(VoicePhase.IDLE,"Sesi ditamatkan.","closed"){it.copy(startedAt = null, parked = false, ready = false, reconnectAttempt = 0,
            lastHeard = "", lastSpoken = "", transcriptWarning = "",
            microphoneDevice="Not verified",outputDevice="Not verified",routeWarning="",
            routes=emptyList(),selectedRouteId=null,talkHeld=false,micLevel=0f,
            echoCancellation=false,noiseSuppression=false,automaticGainControl=false)}
    }

    private companion object {
        /** Shorter than the gateway's 55 seconds and ILMU's 120. */
        const val KEEP_OPEN_MS=25_000L
        val liveCaptures=AtomicInteger(0)
    }
}
