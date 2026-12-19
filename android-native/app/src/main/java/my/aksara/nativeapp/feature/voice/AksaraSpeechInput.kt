package my.aksara.nativeapp.feature.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.os.Build
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import android.app.Application

/** One screen-scoped owner; on-device first. System-service fallback requires explicit, revocable consent.
 * Aksara never uploads raw microphone audio itself; the Android service may use its own network. */
internal object SpeechFallbackConsent {
    private const val KEY="system_speech_fallback_allowed_v1"
    fun allowed(context:Context)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE).getBoolean(KEY,true)
    fun set(context:Context,value:Boolean)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE).edit().putBoolean(KEY,value).apply()
}

internal class AksaraSpeechInput(private val context:Context){
    private val handler=Handler(Looper.getMainLooper())
    private var recognizer:SpeechRecognizer?=null
    private var pcmInput:AndroidSpeechPcmInput?=null
    private var manualWindow=ManualSpeechWindow()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var offlineRecorder:VoiceNoteRecorder?=null
    private var offlineMonitor:Job?=null
    private var offlineJob:Job?=null
    private var offlineLanguage="ms"
    private var probing=false
    private var generation=0L
    private var committed=""
    private var pendingDictationSegment=""
    private var pendingWorkspaceSegment=""
    private var finishOnUtterance=false
    private var recognitionReady by mutableStateOf(false)
    private var continuingDictation by mutableStateOf(false)
    // The shared capture signal must stay idle through support probes and retries.
    val preparingDictation:Boolean get()=(owner=="dictation"||isWorkspaceSpeech(owner))&&!recognitionReady&&!stopping
    val startingDictation:Boolean get()=owner=="dictation"&&preparingDictation&&!continuingDictation
    private var sessionSegments=SpeechSegments()
    private var mixedLanguages=false
    private var attemptLanguage="ms-MY"
    private var attemptSystem=false
    private var attemptReconnects=0
    private var result:((String)->Unit)?=null
    private var timeout:Runnable?=null
    var owner by mutableStateOf<String?>(null);private set
    var partial by mutableStateOf("");private set
    var level by mutableFloatStateOf(0f);private set
    var stopping by mutableStateOf(false);private set
    var error by mutableStateOf<String?>(null);private set

    private data class Recovery(val purpose:String,val language:String,val callback:(String)->Unit)
    private var recovery by mutableStateOf<Recovery?>(null)
    private var localRetry:Pair<String,String>?=null
    val recoveryPurpose:String? get()=recovery?.purpose
    private fun offerSystemRecovery(purpose:String,language:String,onResult:(String)->Unit,automatic:Boolean=true):Boolean{
        if(purpose=="hold"||!runCatching{SpeechRecognizer.isRecognitionAvailable(context)}.getOrDefault(false))return false
        if(automatic&&SpeechFallbackConsent.allowed(context))return startAttempt(purpose,language,true,0,onResult)
        recovery=Recovery(purpose,language,onResult)
        return false
    }
    /** Called only after the Android recognizer has released its microphone lease. */
    private fun offerAdaptiveRecovery(purpose:String,language:String,onResult:(String)->Unit,automatic:Boolean=true):Boolean{
        if(purpose=="hold")return offerSystemRecovery(purpose,language,onResult,automatic)
        if(!automatic){
            if(purpose=="dictation"||purpose=="notes"){
                localRetry=purpose to language.substringBefore('-')
                error="Recognition interrupted; retry to use local fallback"
                return true
            }
            return offerSystemRecovery(purpose,language,onResult,false)
        }
        if(!VoiceCaptureOwner.lease.acquire(this)){error="Microphone is in use";return false}
        val token=++generation
        val app=context.applicationContext as Application
        owner=purpose;probing=true;partial="";level=0f;stopping=false;result=onResult
        val job=scope.launch(start=CoroutineStart.LAZY){
            val ready=try{OfflineSpeechModels.fallbackReady(app)}
                catch(e:CancellationException){throw e}
                catch(_:Exception){false}
            if(generation!=token||owner!=purpose)return@launch
            offlineJob=null
            release()
            if(ready&&startOffline(app,purpose,language,onResult))return@launch
            if(offerSystemRecovery(purpose,language,onResult))return@launch
            if(recovery==null)error="No speech engine available for this language"
            else error="Local speech unavailable; choose system recognition"
        }
        offlineJob=job;job.start()
        return true
    }
    private fun resumeNativeDictation(language:String,system:Boolean,segment:String,reconnects:Int,
                                      onResult:(String)->Unit,reusable:SpeechRecognizer?=null,cleanCompletion:Boolean=false,
                                      terminalFailure:String?=null){
        // A terminal callback ends an attempt, not ownership of the microphone.
        if(reusable!=null)recognizer=null
        release(clearTranscript=false,retainLease=true)
        sessionSegments.add(segment)
        committed=sessionSegments.text()
        val saved=committed
        val released=generation
        if(segment.isNotBlank()&&saved.isNotBlank())onResult(saved)
        if(generation!=released){reusable?.let{runCatching{it.destroy()}};return}
        if(cleanCompletion&&reusable!=null){
            startAttempt("dictation",language,system,0,onResult,reuseSupport=true,nativeContinuation=true,reusable=reusable)
            return
        }
        val delay=SpeechReconnectPolicy.dictationDelay(reconnects)
        val nextFailures=reconnects+1
        if(delay==null){
            reusable?.let{runCatching{it.destroy()}}
            VoiceCaptureOwner.lease.release(this)
            error=terminalFailure?:if(saved.isBlank())"Android speech stopped. Start again." else "Android speech stopped. Captured text is ready."
            return
        }
        // Keep the idle client visible to release() so Done/Cancel also
        // destroys it when pressed during the scheduled continuation.
        recognizer=reusable
        continuingDictation=true
        owner="dictation";probing=true;partial=saved;result=onResult
        val retry=Runnable{
            if(generation==released&&owner=="dictation"){
                timeout=null;owner=null;recognizer=null
                startAttempt("dictation",language,system,nextFailures,onResult,reuseSupport=true,nativeContinuation=true,reusable=reusable)
            }
        }
        timeout=retry
        handler.postDelayed(retry,delay)
    }
    private fun isWorkspaceSpeech(purpose:String?)=purpose=="notes"||purpose=="translation"

    private fun finishWorkspaceSpeech(segment:String,onResult:(String)->Unit,failure:String?=null){
        val text=sessionSegments.preview(segment)
        release()
        error=failure?:if(text.isBlank())"No speech recognized" else null
        if(text.isNotBlank())onResult(text)
    }

    private fun resumeWorkspaceSpeech(purpose:String,language:String,system:Boolean,segment:String,reconnects:Int,
                                      onResult:(String)->Unit,reusable:SpeechRecognizer?=null,cleanCompletion:Boolean=false,
                                      terminalFailure:String="Speech recognition timed out"){
        // Ended utterances can retain a client. A stalled/broken client must be released.
        if(reusable!=null)recognizer=null
        release(clearTranscript=false,retainLease=true)
        sessionSegments.add(segment)
        val saved=sessionSegments.text()
        val released=generation
        if(cleanCompletion&&reusable!=null){
            startAttempt(purpose,language,system,0,onResult,reuseSupport=true,nativeContinuation=true,reusable=reusable)
            return
        }
        val delay=SpeechReconnectPolicy.dictationDelay(reconnects)
        val nextFailures=reconnects+1
        if(delay==null){
            reusable?.let{runCatching{it.destroy()}}
            finishWorkspaceSpeech("",onResult,terminalFailure)
            return
        }
        recognizer=reusable
        owner=purpose;probing=true;partial=saved;result=onResult
        val retry=Runnable{
            if(generation==released&&owner==purpose){
                timeout=null;owner=null;recognizer=null
                startAttempt(purpose,language,system,nextFailures,onResult,reuseSupport=true,nativeContinuation=true,reusable=reusable)
            }
        }
        timeout=retry
        handler.postDelayed(retry,delay)
    }

    fun declineSystemRecognition(purpose:String){
        if(recovery?.purpose==purpose){recovery=null;error="System recognition not selected"}
    }
    fun retryWithSystemRecognition(purpose:String):Boolean{
        val request=recovery?.takeIf{it.purpose==purpose}?:return false
        recovery=null
        SpeechFallbackConsent.set(context,true)
        return start(request.purpose,request.language,allowSystemRecognition=true,finishOnUtterance=finishOnUtterance,onResult=request.callback)
    }
    fun start(purpose:String,language:String="ms-MY",allowSystemRecognition:Boolean=false,
              finishOnUtterance:Boolean=false,onResult:(String)->Unit):Boolean {
        if(owner!=null)return false
        this.finishOnUtterance=purpose=="translation"&&finishOnUtterance
        committed=""
        sessionSegments=SpeechSegments()
        mixedLanguages=false
        manualWindow=ManualSpeechWindow()
        val retry=localRetry
        localRetry=null
        if(!allowSystemRecognition&&retry==(purpose to language.substringBefore('-'))&&context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){
            error=null;recovery=null
            return offerAdaptiveRecovery(purpose,language,onResult)
        }
        return startAttempt(purpose,language,allowSystemRecognition,0,onResult)
    }
    private fun startAttempt(purpose:String,language:String,allowSystemRecognition:Boolean,reconnects:Int,onResult:(String)->Unit,reuseSupport:Boolean=false,
                             nativeContinuation:Boolean=false,reusable:SpeechRecognizer?=null):Boolean{
        fun discardReusable(){reusable?.let{runCatching{it.destroy()}}}
        if(owner!=null){discardReusable();return false}
        error=null;recovery=null
        val workspaceSpeech=isWorkspaceSpeech(purpose)
        val autoTurn=workspaceSpeech&&finishOnUtterance
        fun unavailable(message:String){
            VoiceCaptureOwner.lease.release(this)
            if(workspaceSpeech&&nativeContinuation)finishWorkspaceSpeech("",onResult,message)
            else error=message
        }
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            discardReusable();unavailable("Microphone permission required");return false
        }
        val available=reusable!=null||runCatching{if(allowSystemRecognition)SpeechRecognizer.isRecognitionAvailable(context)
            else SpeechRecognizer.isOnDeviceRecognitionAvailable(context)}.getOrDefault(false)
        if(!available){
            discardReusable()
            if(!nativeContinuation&&!allowSystemRecognition&&offerAdaptiveRecovery(purpose,language,onResult))return true
            unavailable(if(allowSystemRecognition)"System recognition unavailable" else "On-device speech recognition is unavailable on this device")
            return false
        }
        if(!VoiceCaptureOwner.lease.acquire(this)){discardReusable();unavailable("Microphone is in use");return false}
        val token=++generation
        attemptLanguage=language;attemptSystem=allowSystemRecognition;attemptReconnects=reconnects
        continuingDictation=purpose=="dictation"&&nativeContinuation
        owner=purpose;partial=if(purpose=="dictation")committed else if(workspaceSpeech)sessionSegments.text() else "";level=0f;stopping=false;result=onResult
        try{
            val engine=reusable?:if(allowSystemRecognition)SpeechRecognizer.createSpeechRecognizer(context) else SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            recognizer=engine
            val longManualPause=purpose=="dictation"||(workspaceSpeech&&!autoTurn)
            val segmented=Build.VERSION.SDK_INT>=33&&longManualPause
            val transcript=SpeechSegments()
            // Only manual capture owns its endpoint. Auto Conversation and hold
            // must still finish an utterance as before.
            val window=manualWindow
            fun downgradeAudioSource(segment:String){
                if(!window.useCompatibility())return
                if(purpose=="dictation")resumeNativeDictation(language,allowSystemRecognition,segment,reconnects,onResult,
                    reusable=engine,cleanCompletion=true)
                else resumeWorkspaceSpeech(purpose,language,allowSystemRecognition,segment,reconnects,onResult,
                    reusable=engine,cleanCompletion=true)
            }
            val endpoint=SpeechReconnectPolicy.Attempt()
            var awaitingFinal=false
            fun progress(raw:String)=raw.isNotBlank()&&sessionSegments.preview(raw)!=sessionSegments.text()
            fun updateDictationPartial(raw:String){
                pendingDictationSegment=transcript.preview(raw)
                partial=sessionSegments.preview(pendingDictationSegment)
            }
            fun updateWorkspacePartial(raw:String){
                pendingWorkspaceSegment=transcript.preview(raw)
                partial=sessionSegments.preview(pendingWorkspaceSegment)
                if(!stopping&&pendingWorkspaceSegment.isNotBlank()){
                    recognitionReady=true
                    if(!awaitingFinal)armTimeout(token,65_000L)
                }
            }
            fun finishDictation(raw:String){
                val text=sessionSegments.preview(raw)
                release()
                if(text.isNotBlank())onResult(text) else error="No speech recognized"
            }
            fun renew(segment:String){
                val clean=segment.trim()
                if(pcmInput!=null){
                    // A descriptor-backed segmented session should finish only
                    // at EOF. Early terminal callbacks are an OEM compatibility
                    // issue, not normal boundaries to keep reconnecting through.
                    downgradeAudioSource(clean)
                    return
                }
                val advanced=progress(clean)
                val retries=if(advanced)0 else reconnects
                if(purpose=="dictation"){
                    resumeNativeDictation(language,allowSystemRecognition,clean,retries,onResult,
                        reusable=engine,cleanCompletion=advanced)
                    return
                }
                if(workspaceSpeech){
                    if(autoTurn&&clean.isNotBlank()){
                        // Deliver once after releasing input; the UI may now play TTS.
                        finishWorkspaceSpeech(clean,onResult)
                    }else{
                        resumeWorkspaceSpeech(purpose,language,allowSystemRecognition,clean,retries,onResult,
                            reusable=engine,cleanCompletion=advanced)
                    }
                    return
                }
                release(clearTranscript=false)
                if(clean.isNotBlank())onResult(clean)
            }
            engine.setRecognitionListener(object:RecognitionListener{
                private fun current()=generation==token&&owner==purpose
                override fun onReadyForSpeech(params:Bundle?){
                    if(!current())return
                    endpoint.ready()
                    recognitionReady=true
                    if(!stopping&&pcmInput!=null){
                        timeout?.let(handler::removeCallbacks);timeout=null
                    }else if(!stopping&&(purpose=="dictation"||(workspaceSpeech&&!autoTurn)))armTimeout(token,65_000L)
                }
                private var speechStarted=false
                private var receivedSegments=false
                override fun onBeginningOfSpeech(){if(current()&&!stopping){
                    speechStarted=true;recognitionReady=true;awaitingFinal=false
                    endpoint.ready()
                    if(pcmInput==null&&(purpose=="dictation"||(workspaceSpeech&&!autoTurn)))armTimeout(token,65_000L)
                }}
                override fun onRmsChanged(rmsdB:Float){
                    if(!current()||stopping||!rmsdB.isFinite())return
                    level=((rmsdB+2f)/12f).coerceIn(0f,1f)
                    // A segmented service may have no text for minutes. Sample its
                    // heartbeat without posting a timer for every audio frame.
                    if(pcmInput==null&&!awaitingFinal&&(purpose=="dictation"||(workspaceSpeech&&!autoTurn))&&
                        endpoint.heartbeat(SystemClock.elapsedRealtime()))armTimeout(token,65_000L)
                }
                override fun onBufferReceived(buffer:ByteArray?){}
                override fun onEndOfSpeech(){if(current()){
                    level=0f
                    // Segmented services can report a pause before the next segment.
                    if(!segmented&&!stopping){
                        awaitingFinal=true
                        armTimeout(token,8000L)
                    }
                }}
                override fun onPartialResults(results:Bundle?){if(current()){
                    val raw=best(results)
                    if(raw.isBlank())return
                    if(purpose=="dictation"){
                        updateDictationPartial(raw)
                        if(!stopping&&raw.isNotBlank()){
                            recognitionReady=true
                            if(pcmInput==null&&!awaitingFinal)armTimeout(token,65_000L)
                        }
                    }else if(workspaceSpeech)updateWorkspacePartial(raw) else partial=transcript.preview(raw)
                }}
                override fun onSegmentResults(results:Bundle){
                    if(current()&&segmented){
                        val segment=best(results)
                        if(segment.isBlank())return
                        receivedSegments=true
                        transcript.add(segment)
                        if(workspaceSpeech)updateWorkspacePartial("") else {
                            updateDictationPartial("")
                            if(!stopping&&pendingDictationSegment.isNotBlank()){
                                recognitionReady=true
                                if(pcmInput==null)armTimeout(token,65_000L)
                            }
                        }
                    }
                }
                override fun onEndOfSegmentedSession(){
                    if(current()&&segmented){
                        if(workspaceSpeech){
                            val text=pendingWorkspaceSegment.ifBlank{transcript.text()}
                            if(stopping)finishWorkspaceSpeech(text,onResult) else renew(text)
                        }else{
                            val text=pendingDictationSegment.ifBlank{transcript.text()}
                            if(stopping)finishDictation(text) else renew(text)
                        }
                    }
                }
                override fun onResults(results:Bundle?){if(current()){
                    val finalRaw=best(results).trim()
                    val finalText=if(receivedSegments&&finalRaw.isNotBlank())transcript.preview(finalRaw) else finalRaw
                    val text=when(purpose){
                        "dictation"->finalText.ifBlank{pendingDictationSegment}
                        "notes","translation"->finalText.ifBlank{pendingWorkspaceSegment}
                        else->finalText
                    }
                    if(stopping){
                        if(purpose=="dictation")finishDictation(text) else if(workspaceSpeech)finishWorkspaceSpeech(text,onResult) else {release();onResult(text)}
                    }else renew(text)
                }}
                override fun onError(code:Int){if(current()){
                    if(stopping){
                        if(purpose=="dictation")finishDictation(pendingDictationSegment) else if(workspaceSpeech)finishWorkspaceSpeech(pendingWorkspaceSegment,onResult) else release()
                        return
                    }
                    val pending=if(workspaceSpeech)pendingWorkspaceSegment else pendingDictationSegment
                    val reusableSilence=SpeechReconnectPolicy.reusableAfterDictationError(code)
                    if(pcmInput!=null&&window.rejectsDescriptor(code,recognitionReady)){
                        downgradeAudioSource(pending)
                        return
                    }
                    val failure=when(code){
                        SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT->"No speech recognized"
                        SpeechRecognizer.ERROR_SERVER_DISCONNECTED->"Speech service disconnected. Retry or choose system recognition."
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY->"Speech recognizer busy"
                        else->"Speech recognition failed ($code)"
                    }
                    if(purpose=="dictation"&&SpeechReconnectPolicy.dictationRecoverable(code)){
                        resumeNativeDictation(language,allowSystemRecognition,pendingDictationSegment,reconnects,onResult,
                            reusable=engine.takeIf{reusableSilence},terminalFailure=failure)
                        return
                    }
                    if(purpose=="dictation"&&(nativeContinuation||pendingDictationSegment.isNotBlank()||committed.isNotBlank())){
                        // Preserve the draft on a terminal failure without changing engines.
                        resumeNativeDictation(language,allowSystemRecognition,pendingDictationSegment,SpeechReconnectPolicy.DICTATION_RECONNECT_LIMIT,onResult,
                            terminalFailure=failure)
                        return
                    }
                    if(workspaceSpeech&&SpeechReconnectPolicy.dictationRecoverable(code)){
                        resumeWorkspaceSpeech(purpose,language,allowSystemRecognition,pendingWorkspaceSegment,reconnects,onResult,
                            reusable=engine.takeIf{reusableSilence},terminalFailure=failure)
                        return
                    }
                    if(workspaceSpeech&&(nativeContinuation||pendingWorkspaceSegment.isNotBlank()||sessionSegments.text().isNotBlank())){
                        finishWorkspaceSpeech(pendingWorkspaceSegment,onResult,failure)
                        return
                    }
                    val safeToFallback=!speechStarted&&!stopping&&(if(purpose=="dictation")pendingDictationSegment.isBlank()&&committed.isBlank() else partial.isBlank())
                    release(clearTranscript=false)
                    val languageError=code==SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED||code==SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                    // Retry the same language without the region tag, not a different language.
                    if(languageError&&safeToFallback&&!allowSystemRecognition&&language.contains('-')&&purpose!="hold"){
                        startAttempt(purpose,language.substringBefore('-'),allowSystemRecognition,reconnects,onResult)
                        return
                    }
                    if((languageError||code==SpeechRecognizer.ERROR_SERVER_DISCONNECTED||code==SpeechRecognizer.ERROR_CLIENT||(code==SpeechRecognizer.ERROR_NO_MATCH||code==SpeechRecognizer.ERROR_SPEECH_TIMEOUT))&&!allowSystemRecognition&&offerAdaptiveRecovery(purpose,language,onResult,automatic=safeToFallback))return
                    error=when(code){
                        SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT->"No speech recognized"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS->"Microphone permission required"
                        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE->if(allowSystemRecognition)"System language unavailable" else "On-device language model unavailable"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY->"Speech recognizer busy"
                        SpeechRecognizer.ERROR_SERVER_DISCONNECTED->"Speech service disconnected. Retry or choose system recognition."
                        else->"Speech recognition failed ($code)"
                    }
                }}
                override fun onEvent(eventType:Int,params:Bundle?){}
            })
            // Keep Auto Conversation's shorter end-of-turn detection; only
            // manual capture should prefer waiting through longer pauses.
            val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                // Hints only: the installed Android recognition service may ignore these.
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,if(longManualPause)SpeechReconnectPolicy.MANUAL_PAUSE else 2_500L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,if(longManualPause)SpeechReconnectPolicy.MANUAL_PAUSE-800L else 1_800L)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,!allowSystemRecognition)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
            if(segmented)intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
            var started=false
            fun launchRecognition(){
                if(generation!=token||owner!=purpose||started)return
                started=true;probing=false
                if(Build.VERSION.SDK_INT>=34&&mixedLanguages&&purpose=="dictation"&&!allowSystemRecognition){
                    intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                    intent.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,arrayListOf("ms-MY","en-US"))
                }
                val capture=if(window.shouldUseDescriptor(segmented))AndroidSpeechPcmInput.open() else null
                if(longManualPause&&capture==null)window.useCompatibility()
                pcmInput=capture
                val request=if(capture!=null)Intent(intent).also(capture::configure) else intent
                try{
                    // Record first so the pipe has input as soon as the service
                    // opens it. The writer never blocks the UI.
                    capture?.start{incompatible->
                        handler.post{
                            if(generation==token&&pcmInput===capture&&!stopping){
                                val segment=if(workspaceSpeech)pendingWorkspaceSegment else pendingDictationSegment
                                // This is not a terminal callback: retire the busy
                                // client before the one compatibility attempt.
                                if(incompatible)closePcmAndRestartCompatibility(purpose,language,allowSystemRecognition,segment,reconnects,onResult)
                                else if(purpose=="dictation")resumeNativeDictation(language,allowSystemRecognition,segment,reconnects,onResult,
                                    terminalFailure="Android microphone input stopped")
                                else resumeWorkspaceSpeech(purpose,language,allowSystemRecognition,segment,reconnects,onResult,
                                    terminalFailure="Android microphone input stopped")
                            }
                        }
                    }
                    engine.startListening(request)
                    if(generation==token&&(!recognitionReady||capture==null))armTimeout(token,65_000L,finishFirst=purpose=="hold")
                }catch(_:Exception){
                    if(capture!=null&&generation==token){
                        closePcmAndRestartCompatibility(purpose,language,allowSystemRecognition,"",reconnects,onResult)
                        return
                    }
                    if(workspaceSpeech&&nativeContinuation)finishWorkspaceSpeech(pendingWorkspaceSegment,onResult,"Speech recognizer unavailable")
                    else {release();if(!nativeContinuation&&!allowSystemRecognition&&offerAdaptiveRecovery(purpose,language,onResult))return;error="Speech recognizer unavailable"}
                }
            }
            if(Build.VERSION.SDK_INT>=33&&!allowSystemRecognition&&purpose!="hold"&&!reuseSupport){
                // Some OEM services cannot report support; fall back to the existing bounded recognition path.
                probing=true
                val probe=Runnable{launchRecognition()}
                timeout=probe;handler.postDelayed(probe,1500L)
                try{engine.checkRecognitionSupport(intent,context.mainExecutor,object:RecognitionSupportCallback{
                    override fun onSupportResult(support:RecognitionSupport){
                        if(generation!=token||owner!=purpose||started)return
                        handler.removeCallbacks(probe)
                        val matches:(String)->Boolean={SpeechModelReadiness.matches(language,it)}
                        val installed=support.installedOnDeviceLanguages.any(matches)
                        val pending=support.pendingOnDeviceLanguages.any(matches)
                        val downloadable=support.supportedOnDeviceLanguages.any(matches)
                        if(!installed&&(pending||downloadable)){
                            val requested=!pending&&runCatching{engine.triggerModelDownload(intent)}.isSuccess
                            release();if(offerAdaptiveRecovery(purpose,language,onResult))return
                            error=when{pending->"Speech model download pending";requested->"Speech model requested. Retry when Android finishes.";else->"On-device language model unavailable"}
                        }else {
                            // Only enable switching when both exact/base language assets are reported installed.
                            // Never make the alternate language download a prerequisite for single-language dictation.
                            if(Build.VERSION.SDK_INT>=34&&purpose=="dictation"&&SpeechModelReadiness.mixedLanguages(support.installedOnDeviceLanguages)){
                                mixedLanguages=true
                            }
                            launchRecognition()
                        }
                    }
                    override fun onError(error:Int){launchRecognition()}
                })}catch(_:Exception){launchRecognition()}
            }else launchRecognition()
            return true
        }catch(e:Exception){
            if(workspaceSpeech&&nativeContinuation)finishWorkspaceSpeech(pendingWorkspaceSegment,onResult,"Speech recognizer unavailable")
            else {release();if(!nativeContinuation&&!allowSystemRecognition&&offerAdaptiveRecovery(purpose,language,onResult))return true;error="Speech recognizer unavailable"}
            return false
        }
    }
    private fun closePcmAndRestartCompatibility(purpose:String,language:String,system:Boolean,segment:String,reconnects:Int,onResult:(String)->Unit){
        if(!manualWindow.useCompatibility())return
        if(purpose=="dictation")resumeNativeDictation(language,system,segment,reconnects,onResult)
        else resumeWorkspaceSpeech(purpose,language,system,segment,reconnects,onResult)
    }
    private fun startOffline(app:Application,purpose:String,language:String,onResult:(String)->Unit):Boolean{
        val recorder=VoiceNoteRecorder(context)
        recorder.start()
        if(recorder.phase!="recording"){error=recorder.error?:"Could not start offline capture";recorder.cancel();return false}
        val token=++generation
        offlineRecorder=recorder;offlineLanguage=language.substringBefore('-')
        owner=purpose;recognitionReady=true;partial=if(purpose=="dictation")committed else "";level=0f;stopping=false;result=onResult
        offlineMonitor=scope.launch{
            while(generation==token&&owner==purpose&&!stopping){
                level=recorder.level
                if(recorder.phase=="idle"){finishOffline(app);break}
                delay(100L)
            }
        }
        return true
    }
    private fun finishOffline(app:Application){
        val recorder=offlineRecorder?:return
        if(stopping)return
        stopping=true;level=0f
        offlineMonitor?.cancel();offlineMonitor=null
        recorder.finish()
        val file=recorder.file
        if(file==null){val reason=recorder.error?:"No speech recorded";release();error=reason;return}
        val token=generation
        // The Android recognition timer is not a Whisper deadline. Local decoding
        // already bounds PCM chunks and cancellation belongs to this session.
        timeout?.let(handler::removeCallbacks);timeout=null
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{
                val text=OfflineSpeechModels.transcribe(app,file,offlineLanguage,fallbackModel=true)
                if(generation==token){
                    val callback=result
                    val delivered=if(owner=="dictation")sessionSegments.preview(text) else text
                    offlineJob=null;release();callback?.invoke(delivered)
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==token){val purpose=owner;val callback=result;val language=offlineLanguage;offlineJob=null;release();error=e.message?.take(160)?: "Offline speech recognition failed";if(purpose!=null&&callback!=null)offerSystemRecovery(purpose,language,callback,false)}}
        }
        offlineJob=job;job.start()
    }
    private fun best(bundle:Bundle?):String=bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
    private fun armTimeout(token:Long,delay:Long,finishFirst:Boolean=false){
        timeout?.let(handler::removeCallbacks)
        val task=Runnable{if(generation==token&&owner!=null){
            val purpose=owner!!
            val callback=result
            if(!stopping&&purpose=="dictation"&&offlineRecorder==null&&callback!=null){
                resumeNativeDictation(attemptLanguage,attemptSystem,pendingDictationSegment,attemptReconnects,callback,
                    terminalFailure="Speech recognition timed out")
            }else if(isWorkspaceSpeech(purpose)&&offlineRecorder==null&&callback!=null){
                if(stopping)finishWorkspaceSpeech(pendingWorkspaceSegment,callback)
                else resumeWorkspaceSpeech(purpose,attemptLanguage,attemptSystem,pendingWorkspaceSegment,attemptReconnects,callback)
            }else if(finishFirst&&!stopping)finish() else {
                val all=if(purpose=="dictation")sessionSegments.preview(pendingDictationSegment) else committed
                val confirming=stopping;release()
                if(confirming&&purpose=="dictation"){
                    if(all.isNotBlank())callback?.invoke(all) else error="No speech recognized"
                }
                else if(!confirming)error="Speech recognition timed out"
            }
        }}
        timeout=task;handler.postDelayed(task,delay)
    }
    fun finish(){
        if(owner==null||stopping)return
        if(probing||preparingDictation){
            val callback=result
            if(isWorkspaceSpeech(owner)&&callback!=null){
                finishWorkspaceSpeech(pendingWorkspaceSegment,callback)
                return
            }
            val draft=if(owner=="dictation")sessionSegments.preview(pendingDictationSegment) else ""
            release()
            if(draft.isNotBlank())callback?.invoke(draft) else error="Speech recognition not ready"
            return
        }
        if(offlineRecorder!=null){finishOffline(context.applicationContext as Application);return}
        stopping=true;level=0f
        armTimeout(generation,8000L)
        runCatching{
            val capture=pcmInput
            if(capture!=null)capture.finish() else recognizer?.stopListening()
        }.onFailure{
            val callback=result
            if(isWorkspaceSpeech(owner)&&callback!=null)finishWorkspaceSpeech(pendingWorkspaceSegment,callback,"Could not finish recognition")
            else {
                val draft=sessionSegments.preview(pendingDictationSegment)
                release();error="Could not finish recognition"
                if(draft.isNotBlank())callback?.invoke(draft)
            }
        }
    }
    fun cancel(){release();error=null;recovery=null;localRetry=null}
    private fun release(clearTranscript:Boolean=true,retainLease:Boolean=false){
        generation++;probing=false;recognitionReady=false;continuingDictation=false;pendingDictationSegment="";pendingWorkspaceSegment=""
        if(clearTranscript)committed=""
        timeout?.let(handler::removeCallbacks);timeout=null
        offlineMonitor?.cancel();offlineMonitor=null
        offlineJob?.cancel();offlineJob=null
        offlineRecorder?.cancel();offlineRecorder=null
        pcmInput?.close();pcmInput=null
        val engine=recognizer;recognizer=null
        owner=null;partial="";level=0f;stopping=false;result=null
        engine?.let{runCatching{it.cancel()};runCatching{it.destroy()}}
        if(!retainLease)VoiceCaptureOwner.lease.release(this)
    }
}

/** A manual user turn never alternates between descriptor and compatibility. */
internal class ManualSpeechWindow {
    private var compatibility=false
    fun shouldUseDescriptor(segmented:Boolean)=segmented&&!compatibility
    fun rejectsDescriptor(code:Int,ready:Boolean)=
        SpeechReconnectPolicy.reusableAfterDictationError(code)||(!ready&&code==SpeechRecognizer.ERROR_CLIENT)
    fun useCompatibility():Boolean {
        if(compatibility)return false
        compatibility=true
        return true
    }
}

/** Bounded recovery for Android recognition. Never replay a hold or completed audio. */
internal object SpeechReconnectPolicy {
    const val MANUAL_PAUSE=30_000L

    /** Healthy recognizer-owned sessions may emit RMS without text. */
    class Attempt {
        private var ready=false
        private var lastPulse=0L
        fun ready(){ready=true}
        fun heartbeat(now:Long):Boolean {
            if(!ready||now-lastPulse<MANUAL_PAUSE)return false
            lastPulse=now
            return true
        }
    }

    // Silence on the old OEM-owned endpoint must not reset this budget.
    const val DICTATION_RECONNECT_LIMIT=2
    fun dictationDelay(attempts:Int):Long?=when(attempts){
        0->200L
        1->750L
        else->null
    }
    fun reusableAfterDictationError(code:Int):Boolean =
        code==SpeechRecognizer.ERROR_NO_MATCH||code==SpeechRecognizer.ERROR_SPEECH_TIMEOUT
    fun dictationRecoverable(code:Int):Boolean=code in setOf(
        SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED,SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
        SpeechRecognizer.ERROR_AUDIO,SpeechRecognizer.ERROR_CLIENT,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,SpeechRecognizer.ERROR_NETWORK,SpeechRecognizer.ERROR_SERVER
    )
}
