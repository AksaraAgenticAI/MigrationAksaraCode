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
import android.util.Log
import my.aksara.nativeapp.core.network.RuntimeTelemetry
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.*
import kotlinx.coroutines.*

/** One screen-scoped owner. Explicit ILMU selection allows cloud PCM only during capture.
 * Sherpa and Android remain local choices; system fallback has its separate, revocable permission. */
internal object SpeechFallbackConsent {
    private const val KEY="system_speech_fallback_allowed_v1"
    fun allowed(context:Context)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE).getBoolean(KEY,true)
    fun set(context:Context,value:Boolean)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE).edit().putBoolean(KEY,value).apply()
}

internal class AksaraSpeechInput(private val context:Context){
    private val handler=Handler(Looper.getMainLooper())
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var ilmuCapture:IlmuMicCapture?=null
    private var ilmuJob:Job?=null
    private var sherpaCapture:SherpaMicCapture?=null
    private var sherpaJob:Job?=null
    // Android Speech: one app-owned capture for the whole session; recognisers come and go on top of it.
    private var recognizer:SpeechRecognizer?=null
    private var pcm:PcmCapture?=null
    private var sink:PcmCapture.Sink?=null
    private var recognitionSession=0L
    private var lastSpeechEnd:Long?=null
    private var sessionStartedAt=0L
    private var failures=0
    private var languageRetried=false
    private var pendingText=""
    private var sessionOpen=false
    private var heardService=false
    private var captureStartedAt=0L
    /** Speech heard, and audio handed over, when the last words arrived. */
    private var voicedAtText=0L
    private var audioAtText:Long?=null
    private var lastTextAt=0L
    private var pendingFallbackReason=""
    private var strikes=0
    private var purposeCallback:((String)->Unit)?=null
    private var probing=false
    private var generation=0L
    private var finishOnUtterance=false
    private var recognitionReady by mutableStateOf(false)
    // The shared capture signal must stay idle through support probes and restarts.
    val preparingDictation:Boolean get()=(owner=="dictation"||isWorkspaceSpeech(owner))&&!recognitionReady&&!stopping
    val startingDictation:Boolean get()=owner=="dictation"&&preparingDictation
    private var sessionSegments=SpeechSegments()
    private var mixedLanguages=false
    private var attemptLanguage="ms-MY"
    private var attemptSystem=false
    private var result:((String)->Unit)?=null
    private var timeout:Runnable?=null
    var owner by mutableStateOf<String?>(null);private set
    var partial by mutableStateOf("");private set
    var level by mutableFloatStateOf(0f);private set
    var stopping by mutableStateOf(false);private set
    var error by mutableStateOf<String?>(null);private set

    private data class Recovery(val purpose:String,val language:String,val callback:(String)->Unit,val cloud:Boolean=false)
    private var recovery by mutableStateOf<Recovery?>(null)
    val recoveryPurpose:String? get()=recovery?.purpose
    val cloudRecoveryPurpose:String? get()=recovery?.takeIf{it.cloud}?.purpose
    fun retryWithIlmuRecognition(purpose:String):Boolean{
        val request=recovery?.takeIf{it.purpose==purpose&&it.cloud}?:return false
        recovery=null
        IlmuVoiceConsent.set(context,true)
        return start(request.purpose,request.language,finishOnUtterance=finishOnUtterance,onResult=request.callback)
    }
    fun declineIlmuRecognition(purpose:String){
        val request=recovery?.takeIf{it.purpose==purpose&&it.cloud}?:return
        recovery=null
        startLocal(request.purpose,request.language,request.callback)
    }
    private fun offerSystemRecovery(purpose:String,language:String,onResult:(String)->Unit,automatic:Boolean=true):Boolean{
        if(purpose=="hold"||!runCatching{SpeechRecognizer.isRecognitionAvailable(context)}.getOrDefault(false))return false
        if(automatic&&SpeechFallbackConsent.allowed(context))return startAndroid(purpose,language,true,onResult)
        recovery=Recovery(purpose,language,onResult)
        return false
    }

    private fun releaseAndOfferSystemRecovery(purpose:String,language:String,onResult:(String)->Unit,
        failure:()->String):Boolean {
        val previous=pcm
        release()
        val token=generation
        if(previous==null){
            if(!offerSystemRecovery(purpose,language,onResult))error=failure()
            return true
        }
        scope.launch{
            previous.awaitStopped()
            if(generation!=token||owner!=null)return@launch
            if(!offerSystemRecovery(purpose,language,onResult))error=failure()
        }
        return true
    }

    private fun startIlmu(purpose:String,language:String,onResult:(String)->Unit):Boolean {
        val capture=IlmuMicCapture()
        if(!VoiceCaptureOwner.lease.acquire(capture)){error="Microphone is in use";return false}
        val token=++generation
        val autoTurn=finishOnUtterance
        owner=purpose;partial="";level=0f;stopping=false;result=onResult
        probing=true;recognitionReady=false;error=null;recovery=null;ilmuCapture=capture
        RuntimeTelemetry.speechSession("ilmu","ilmu")
        fun failed(message:String){
            if(generation!=token)return
            val draft=partial
            val canUseLocal=!capture.audioSent&&!stopping
            ilmuJob=null;VoiceCaptureOwner.lease.release(capture);release()
            if(canUseLocal){
                pendingFallbackReason="ILMU unavailable before PCM admission"
                if(startLocal(purpose,language,onResult))return
            }
            error=message
            if(draft.isNotBlank())onResult(draft)
        }
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{
                val text=capture.listen(if(purpose=="translation")IlmuSecondaryVoice.language(language) else "auto",autoTurn,
                    allowed={IlmuVoiceConsent.selected(context)},
                    onReady={if(generation==token){recognitionReady=true;probing=false}},
                    onLevel={amplitude->handler.post{if(generation==token&&!stopping)level=amplitude}},
                    onText={draft->if(generation==token){partial=draft;if(purpose=="dictation"&&!stopping)result?.invoke(draft)}})
                if(generation==token){
                    ilmuJob=null;VoiceCaptureOwner.lease.release(capture);release()
                    if(text.isNotBlank())onResult(text)else error="No speech recognized"
                }
            }catch(e:TimeoutCancellationException){failed("ILMU speech timed out")}
            catch(e:CancellationException){throw e}
            catch(e:Exception){failed(e.message?.take(160)?:"ILMU speech unavailable")}
            finally{VoiceCaptureOwner.lease.release(capture)}
        }
        job.invokeOnCompletion{VoiceCaptureOwner.lease.release(capture)}
        ilmuJob=job;job.start()
        return true
    }

    /** Failure before any PCM was sent can fall back to local; admitted data is never replayed. */
    private fun startLocal(purpose:String,language:String,onResult:(String)->Unit):Boolean =
        if(BundledSpeech.isAvailable(context))startSherpa(purpose,onResult) else startAndroid(purpose,language,false,onResult)

    private fun startSherpa(purpose:String, onResult:(String)->Unit, shared:PcmCapture?=null, from:Long?=null, finishing:Boolean=false):Boolean {
        val capture=SherpaMicCapture()
        if(finishing)capture.finish()
        val admitted=if(shared==null)VoiceCaptureOwner.lease.acquire(capture)
            else VoiceCaptureOwner.lease.transfer(shared,capture)
        if(!admitted){
            shared?.let{it.whenStopped{VoiceCaptureOwner.lease.release(it)};it.stop()}
            error="Microphone is in use";return false
        }
        val token=++generation
        RuntimeTelemetry.speechSession(requestedEngine(),"sherpa",fallbackReason=pendingFallbackReason.also{pendingFallbackReason=""})
        sherpaCapture=capture
        val autoTurn=finishOnUtterance
        owner=purpose;partial="";level=0f;stopping=finishing;result=onResult;probing=true
        error=null;recovery=null
        val job=scope.launch(start=CoroutineStart.LAZY) {
            try {
                val text=capture.listen(context.applicationContext,autoTurn,
                    ready={withContext(Dispatchers.Main.immediate){
                        if(generation==token){recognitionReady=true;probing=false}
                    }},
                    preview={draft->withContext(Dispatchers.Main.immediate){
                        if(generation==token&&!stopping)partial=draft
                    }},
                    onLevel={amplitude->handler.post{if(generation==token&&!stopping)level=amplitude}},
                    shared=shared,from=from)
                if(generation==token){
                    VoiceCaptureOwner.lease.release(capture)
                    sherpaJob=null;release()
                    if(text.isNotBlank())onResult(text) else error="No speech recognized"
                }
            } catch(e:CancellationException){throw e}
            catch(e:Exception) {
                if(generation==token){
                    val draft=partial
                    VoiceCaptureOwner.lease.release(capture)
                    sherpaJob=null;release()
                    error=e.message?.take(160)?:"Sherpa recognition failed"
                    if(draft.isNotBlank())onResult(draft)
                }
            } finally { VoiceCaptureOwner.lease.release(capture) }
        }
        sherpaJob=job
        // A queued coroutine can be cancelled before entering its body.
        job.invokeOnCompletion {
            if(shared==null)VoiceCaptureOwner.lease.release(capture)
            else {shared.whenStopped{VoiceCaptureOwner.lease.release(capture)};shared.stop()}
        }
        job.start()
        return true
    }

    private fun isWorkspaceSpeech(purpose:String?)=purpose=="notes"||purpose=="translation"

    fun declineSystemRecognition(purpose:String){
        if(recovery?.purpose==purpose){recovery=null;error="System recognition not selected"}
    }
    fun retryWithSystemRecognition(purpose:String):Boolean{
        val request=recovery?.takeIf{it.purpose==purpose&&!it.cloud}?:return false
        recovery=null
        SpeechFallbackConsent.set(context,true)
        return start(request.purpose,request.language,allowSystemRecognition=true,finishOnUtterance=finishOnUtterance,onResult=request.callback)
    }
    fun start(purpose:String,language:String="ms-MY",allowSystemRecognition:Boolean=false,
              finishOnUtterance:Boolean=false,onResult:(String)->Unit):Boolean {
        if(owner!=null)return false
        this.finishOnUtterance=purpose=="translation"&&finishOnUtterance
        sessionSegments=SpeechSegments()
        mixedLanguages=false
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            error="Microphone permission required";return false
        }
        if(!allowSystemRecognition&&BundledSpeech.engine(context)==SpeechEngine.ILMU){
            if(IlmuVoiceConsent.allowed(context))return startIlmu(purpose,language,onResult)
            // Hold-to-send has no consent modal: keep that turn local instead of silently uploading.
            if(purpose=="hold"||IlmuVoiceConsent.explicitlyDisabled(context))return startLocal(purpose,language,onResult)
            recovery=Recovery(purpose,language,onResult,cloud=true)
            return false
        }
        // App-owned audio routing for the Android recogniser needs API 33; older devices use the bundled engine.
        val bundled=!allowSystemRecognition&&(BundledSpeech.engine(context)==SpeechEngine.SHERPA||Build.VERSION.SDK_INT<33||
            (!AndroidAudioSource.supported(context)&&BundledSpeech.isAvailable(context)))
        if(bundled){
            if(BundledSpeech.engine(context)==SpeechEngine.ANDROID)
                pendingFallbackReason=if(Build.VERSION.SDK_INT<33)"Android 13 or newer is required for app-owned audio" else "recogniser refused app audio on this OS build"
            if(Build.VERSION.SDK_INT<33&&BundledSpeech.engine(context)==SpeechEngine.ANDROID&&!BundledSpeech.isAvailable(context)){
                error="Android speech needs Android 13 or newer";return false
            }
            return startSherpa(purpose,onResult)
        }
        return startAndroid(purpose,language,allowSystemRecognition,onResult)
    }

    private fun startAndroid(purpose:String,language:String,system:Boolean,onResult:(String)->Unit):Boolean{
        if(owner!=null)return false
        error=null;recovery=null
        if(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
            error="Microphone permission required";return false
        }
        val available=runCatching{if(system)SpeechRecognizer.isRecognitionAvailable(context)
            else SpeechRecognizer.isOnDeviceRecognitionAvailable(context)}.getOrDefault(false)
        if(!available){
            if(!system&&offerSystemRecovery(purpose,language,onResult))return true
            error=if(system)"System recognition unavailable" else "On-device speech recognition is unavailable on this device"
            return false
        }
        val capture=PcmCapture()
        if(!VoiceCaptureOwner.lease.acquire(capture)){error="Microphone is in use";return false}
        val token=++generation
        pcm=capture
        strikes=0;purposeCallback=onResult
        captureStartedAt=SystemClock.elapsedRealtime();lastTextAt=0L;voicedAtText=0L;audioAtText=null
        attemptLanguage=language;attemptSystem=system;failures=0;languageRetried=false;lastSpeechEnd=null;pendingText=""
        owner=purpose;partial="";level=0f;stopping=false;result=onResult;probing=true;recognitionReady=false
        scope.launch {
            val started=withContext(Dispatchers.IO){capture.start(
                onLevel={amplitude->handler.post{if(generation==token&&!stopping)level=amplitude}},
                onFailure={message->handler.post{if(generation==token){RuntimeTelemetry.speechError(message);completeAndroid(message)}}})}
            if(generation!=token)return@launch
            if(!started){release();error="Microphone is in use";return@launch}
            RuntimeTelemetry.speechSession(requestedEngine(),if(system)"android-system" else "android-on-device",capture.source)
            recognitionReady=true
            try{
                val engine=newRecognizer(system)
                recognizer=engine
                if(!system)watch(token)
                if(Build.VERSION.SDK_INT>=33&&!system)probeThenBegin(engine,token,purpose,language,onResult) else beginRecognition(token)
            }catch(e:Exception){
                if(!system)releaseAndOfferSystemRecovery(purpose,language,onResult){"Speech recognizer unavailable"}
                else {release();error="Speech recognizer unavailable"}
            }
        }
        return true
    }

    private fun newRecognizer(system:Boolean):SpeechRecognizer=
        if(system)SpeechRecognizer.createSpeechRecognizer(context) else SpeechRecognizer.createOnDeviceSpeechRecognizer(context)

    private fun requestedEngine()=BundledSpeech.engine(context).name.lowercase(java.util.Locale.ROOT)
    private fun autoTurn()=isWorkspaceSpeech(owner)&&finishOnUtterance
    private fun segmented()=Build.VERSION.SDK_INT>=33&&!autoTurn()&&owner!="hold"

    private fun recognitionIntent(source:ParcelFileDescriptor):Intent{
        val purpose=owner
        val intent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE,attemptLanguage)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,!attemptSystem)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
            // Aksara owns the microphone; the service reads this pipe and never opens the mic itself.
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE,source)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT,1)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,android.media.AudioFormat.ENCODING_PCM_16BIT)
            .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,SpeechReplay.SAMPLE_RATE)
        if(autoTurn()){
            // Auto Conversation keeps its shorter end-of-turn detection.
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,2_500L)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,1_800L)
        }
        // With an app-owned audio source the session is segmented by the audio stream itself, so silence never ends it.
        if(segmented())intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION,RecognizerIntent.EXTRA_AUDIO_SOURCE)
        if(Build.VERSION.SDK_INT>=34&&mixedLanguages&&purpose=="dictation"&&!attemptSystem){
            intent.putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
            intent.putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,arrayListOf("ms-MY","en-US"))
        }
        return intent
    }

    private fun probeThenBegin(engine:SpeechRecognizer,token:Long,purpose:String,language:String,onResult:(String)->Unit){
        // Some OEM services cannot report support; begin anyway after a short bound.
        var begun=false
        fun begin(){if(!begun&&generation==token){begun=true;beginRecognition(token)}}
        val probe=Runnable{begin()}
        timeout=probe;handler.postDelayed(probe,1500L)
        val probeIntent=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE,language)
        try{engine.checkRecognitionSupport(probeIntent,context.mainExecutor,object:RecognitionSupportCallback{
            override fun onSupportResult(support:RecognitionSupport){
                if(generation!=token||begun)return
                handler.removeCallbacks(probe)
                val matches:(String)->Boolean={SpeechModelReadiness.matches(language,it)}
                val installed=support.installedOnDeviceLanguages.any(matches)
                val pending=support.pendingOnDeviceLanguages.any(matches)
                val downloadable=support.supportedOnDeviceLanguages.any(matches)
                if(!installed&&(pending||downloadable)){
                    val requested=!pending&&runCatching{engine.triggerModelDownload(probeIntent)}.isSuccess
                    // First use: Android is fetching its language model. The microphone is already capturing, so the
                    // session continues on the bundled engine with the same audio instead of ending with Retry.
                    if(handOffToBundled(if(pending)"Android speech model download pending" else if(requested)"Android speech model download requested" else "Android speech model not installed"))return
                    releaseAndOfferSystemRecovery(purpose,language,onResult){
                        when{pending->"The Android speech model is still downloading. Try again when it finishes, or select Sherpa ONNX in Voice Models.";requested->"Android is downloading its speech model. Try again when it finishes, or select Sherpa ONNX in Voice Models.";else->"On-device language model unavailable"}
                    }
                }else{
                    // Only enable switching when both exact/base language assets are reported installed.
                    if(Build.VERSION.SDK_INT>=34&&purpose=="dictation"&&SpeechModelReadiness.mixedLanguages(support.installedOnDeviceLanguages))mixedLanguages=true
                    begin()
                }
            }
            override fun onError(error:Int){handler.removeCallbacks(probe);begin()}
        })}catch(_:Exception){handler.removeCallbacks(probe);begin()}
    }

    /** Starts one recognition session on a fresh pipe, replaying audio the previous session never consumed. */
    private fun beginRecognition(token:Long){
        if(generation!=token||owner==null)return
        timeout=null;probing=false
        val capture=pcm?:return
        val engine=recognizer?:return
        val pipe=runCatching{ParcelFileDescriptor.createPipe()}.getOrNull()
        if(pipe==null){completeAndroid("Speech recognizer unavailable");return}
        val from=SpeechReplay.resumeCursor(capture.ring.written,capture.ring.oldest(),lastSpeechEnd)
        sink?.abort()
        sink=capture.attach(pipe[1],from)
        val session=++recognitionSession
        sessionOpen=true;heardService=false
        pendingText=""
        sessionStartedAt=SystemClock.elapsedRealtime()
        engine.setRecognitionListener(listener(token,session))
        try{engine.startListening(recognitionIntent(pipe[0]))}
        catch(_:Exception){sink?.abort();sink=null;onSessionEnded(token,session,"",SpeechRecognizer.ERROR_CLIENT)}
        finally{runCatching{pipe[0].close()}}
    }

    private fun listener(token:Long,session:Long)=object:RecognitionListener{
        private val transcript=SpeechSegments()
        private fun current()=generation==token&&recognitionSession==session
        private fun update(raw:String){
            pendingText=transcript.preview(raw);lastTextAt=SystemClock.elapsedRealtime()
            voicedAtText=pcm?.voicedMs?:0L;audioAtText=sink?.position
            if(!stopping)partial=sessionSegments.preview(pendingText)
        }
        override fun onReadyForSpeech(params:Bundle?){if(current())heardService=true}
        override fun onBeginningOfSpeech(){if(current())heardService=true}
        override fun onRmsChanged(rmsdB:Float){}
        override fun onBufferReceived(buffer:ByteArray?){}
        override fun onEndOfSpeech(){if(current()){
            // Replay resumes after the last end-of-speech, with a small safety margin.
            sink?.position?.let{lastSpeechEnd=it-300L*SpeechReplay.BYTES_PER_MS}
        }}
        override fun onPartialResults(results:Bundle?){if(current()){
            val raw=best(results)
            if(raw.isNotBlank()){heardService=true;update(raw)}
        }}
        override fun onSegmentResults(results:Bundle){if(current()&&segmented()){
            val segment=best(results)
            if(segment.isBlank())return
            transcript.add(segment);update("")
        }}
        override fun onEndOfSegmentedSession(){if(current()&&segmented()){
            onSessionEnded(token,session,pendingText.ifBlank{transcript.text()},null)
        }}
        override fun onResults(results:Bundle?){if(current()){
            val finalRaw=best(results).trim()
            val finalText=if(transcript.text().isNotBlank()&&finalRaw.isNotBlank())transcript.preview(finalRaw) else finalRaw
            onSessionEnded(token,session,finalText.ifBlank{pendingText},null)
        }}
        override fun onError(code:Int){if(current())onSessionEnded(token,session,pendingText,code)}
        override fun onEvent(eventType:Int,params:Bundle?){}
    }

    /** A recognition session ended. That is never the end of the user's session by itself. */
    private fun onSessionEnded(token:Long,session:Long,text:String,code:Int?){
        if(generation!=token||recognitionSession!=session||owner==null||!sessionOpen)return
        sessionOpen=false
        val ran=SystemClock.elapsedRealtime()-sessionStartedAt
        val handed=sink?.position
        val unread=(pcm?.ring?.written?:0L)-(handed?:0L)
        sink?.abort();sink=null
        val clean=text.trim()
        if(!stopping&&clean.isBlank()&&SpeechAudioSourceProbe.refused(ran,unread,heardService,code)){
            strikes++
            Log.i("AksaraSpeech","recogniser did not take app audio ranMs=$ran unreadBytes=$unread heard=$heardService code=$code source=${pcm?.source} strikes=$strikes")
            if(strikes>=SpeechAudioSourceProbe.STRIKES){useBuiltInEngine();return}
        }else if(clean.isNotBlank()){strikes=0;muteSessions=0}
        if(clean.isNotBlank()){
            sessionSegments.add(clean)
            lastTextAt=SystemClock.elapsedRealtime();voicedAtText=pcm?.voicedMs?:0L;audioAtText=handed
            failures=0
            if(owner=="dictation"&&!stopping)result?.invoke(sessionSegments.text())
            if(!stopping)partial=sessionSegments.text()
        }
        if(stopping){completeAndroid();return}
        val kind=SpeechRestartPolicy.kind(code)
        if(kind==SpeechRestartPolicy.Kind.FATAL){
            val language=code==SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED||code==SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
            val untouched=sessionSegments.text().isBlank()
            if(language&&untouched&&!languageRetried&&!attemptSystem&&attemptLanguage.contains('-')&&owner!="hold"){
                // Same language without the region tag, never a different language.
                languageRetried=true;attemptLanguage=attemptLanguage.substringBefore('-')
                scheduleRestart(token,0L,false);return
            }
            val purpose=owner!!;val callback=result
            if(language&&untouched&&!attemptSystem&&callback!=null){
                releaseAndOfferSystemRecovery(purpose,attemptLanguage,callback){"On-device language model unavailable"};return
            }
            completeAndroid(when(code){
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS->"Microphone permission required"
                else->if(attemptSystem)"System language unavailable" else "On-device language model unavailable"
            })
            return
        }
        if(SpeechRestartPolicy.countsAsFailure(kind,ran))failures++
        val delay=SpeechRestartPolicy.delay(kind,failures)
        if(delay==null){completeAndroid(failureMessage(code));return}
        scheduleRestart(token,delay,kind==SpeechRestartPolicy.Kind.RECREATE)
    }

    /** Not one word yet, although the person has been speaking. */
    private fun wordless()=pendingText.isBlank()&&sessionSegments.text().isBlank()

    /**
     * A service can hold a session open and return nothing, or keep every word for the end. Neither ever ends the
     * session, so it is watched while the person speaks: the built-in engine takes over the same recording and shows
     * the words, including those already spoken. A service that wrote some words and then stopped is watched the same
     * way, with more patience, and its words are kept.
     */
    private fun watch(token:Long){
        handler.postDelayed({
            if(generation==token&&owner!=null&&!stopping&&!wordless()){
                val unheard=(pcm?.voicedMs?:0L)-voicedAtText
                if(!SpeechPatience.stalled(unheard,SystemClock.elapsedRealtime()-lastTextAt)||!resumeBundled("recogniser stopped writing for ${unheard}ms of speech"))watch(token)
            }else if(generation==token&&owner!=null&&!stopping){
                val voiced=pcm?.voicedMs?:0L
                if(!SpeechPatience.mute(voiced,SystemClock.elapsedRealtime()-captureStartedAt))watch(token)
                else{
                    if(++muteSessions>=SpeechAudioSourceProbe.STRIKES)AndroidAudioSource.markUnsupported(context)
                    handOffToBundled("recogniser returned no words for ${voiced}ms of speech")
                }
            }
        },SpeechPatience.WATCH_MS)
    }

    /** Keeps the words written so far and lets the built-in engine read on from the audio that followed them. */
    private fun resumeBundled(reason:String):Boolean{
        if(!BundledSpeech.isAvailable(context))return false
        sessionSegments.add(pendingText);pendingText=""
        audioAtText?.let{lastSpeechEnd=it-300L*SpeechReplay.BYTES_PER_MS}
        return handOffToBundled(reason)
    }

    /** The recognition service demonstrably does not read app-owned audio; continue on the built-in engine. */
    private fun useBuiltInEngine(){
        owner?:return
        purposeCallback?:return
        AndroidAudioSource.markUnsupported(context)
        if(attemptSystem||!handOffToBundled("recogniser did not read app audio (strikes=$strikes)")){
            release()
            RuntimeTelemetry.speechError("recogniser did not read app audio; built-in engine unavailable")
            error="This speech service cannot take app audio. Select Sherpa ONNX in Voice Models."
        }
    }

    /**
     * Continues the current session on the bundled engine with the microphone capture that is already running,
     * so words spoken before the hand-over are transcribed and the user never has to start again.
     * Text the Android recogniser already finalised is kept in front of the bundled transcript.
     */
    private fun handOffToBundled(reason:String,finishing:Boolean=false):Boolean{
        val purpose=owner?:return false
        val callback=purposeCallback?:return false
        if(!BundledSpeech.isAvailable(context))return false
        val capture=pcm
        val earlier=sessionSegments.text().trim()
        // Audio the Android recogniser already turned into text is not decoded twice.
        val from=capture?.let{if(earlier.isBlank())null else SpeechReplay.resumeCursor(it.ring.written,it.ring.oldest(),lastSpeechEnd)}
        pcm=null // release() must not close the microphone being handed over
        release()
        pendingFallbackReason="$reason; continued on built-in engine"
        RuntimeTelemetry.speechNote("speech session handed to built-in engine: $reason")
        val deliver:(String)->Unit=if(earlier.isBlank())callback else {text->callback(listOf(earlier,text).filter(String::isNotBlank).joinToString(" "))}
        return startSherpa(purpose,deliver,capture,from,finishing)
    }

    private fun failureMessage(code:Int?)=when(code){
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED->"Speech service disconnected"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY->"Speech recognizer busy"
        null->"Speech recognition stopped"
        else->"Speech recognition failed ($code)"
    }

    private fun scheduleRestart(token:Long,delay:Long,recreate:Boolean){
        val restart=Runnable{
            if(generation!=token||owner==null||stopping)return@Runnable
            timeout=null
            if(recreate){
                runCatching{recognizer?.destroy()}
                recognizer=try{newRecognizer(attemptSystem)}catch(_:Exception){null}
                if(recognizer==null){completeAndroid("Speech recognizer unavailable");return@Runnable}
            }
            beginRecognition(token)
        }
        timeout?.let(handler::removeCallbacks)
        timeout=restart
        if(delay<=0L)handler.post(restart) else handler.postDelayed(restart,delay)
    }

    /** Ends the user's session: deliver what was captured exactly once and free the microphone. */
    private fun completeAndroid(failure:String?=null){
        if(owner==null)return
        val callback=result
        val text=sessionSegments.preview(pendingText).trim()
        // The service stayed silent but somebody spoke: the recording is still here, so read it instead of giving up.
        val spoken=stopping&&SpeechPatience.spoken(pcm?.voicedMs?:0L)
        if(text.isBlank()&&spoken&&handOffToBundled("recogniser returned nothing after Done",finishing=true))return
        release()
        if(text.isBlank()){error=failure?:"No speech recognized";return}
        error=failure
        callback?.invoke(text)
    }

    private fun best(bundle:Bundle?):String=bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

    /** The user pressed Stop or the check mark. */
    fun finish(){
        if(owner==null||stopping)return
        ilmuCapture?.let{stopping=true;level=0f;it.finish();return}
        sherpaCapture?.let{stopping=true;level=0f;it.finish();return}
        stopping=true;level=0f
        pcm?.closeMicrophone()
        val active=sink
        if(active==null){completeAndroid();return}
        // Flush every captured byte, then end the audio so the service finalises its text.
        active.end()
        runCatching{recognizer?.stopListening()}
        // Finalisation is bounded; whatever the service has by then is kept.
        timeout?.let(handler::removeCallbacks)
        awaitLastWords(generation,SystemClock.elapsedRealtime())
    }
    private fun awaitLastWords(token:Long,doneAt:Long){
        val check=Runnable{
            if(generation==token&&owner!=null){
                val now=SystemClock.elapsedRealtime()
                if(SpeechPatience.settled(now-doneAt,now-maxOf(lastTextAt,doneAt)))completeAndroid() else awaitLastWords(token,doneAt)
            }
        }
        timeout=check;handler.postDelayed(check,FINALIZE_STEP_MS)
    }
    fun cancel(){release();error=null;recovery=null}
    private fun release(){
        generation++;recognitionSession++;sessionOpen=false;probing=false;recognitionReady=false;pendingText=""
        timeout?.let(handler::removeCallbacks);timeout=null
        ilmuJob?.cancel();ilmuJob=null
        ilmuCapture?.close();ilmuCapture=null
        sherpaJob?.cancel();sherpaJob=null
        // The microphone is free from here, not when the decoder gets round to noticing.
        sherpaCapture?.close();sherpaCapture=null
        sink?.abort();sink=null
        pcm?.let{capture->capture.whenStopped{VoiceCaptureOwner.lease.release(capture)};capture.stop()};pcm=null
        val engine=recognizer;recognizer=null
        owner=null;partial="";level=0f;stopping=false;result=null
        engine?.let{runCatching{it.cancel()};runCatching{it.destroy()}}
    }
    private companion object{
        const val FINALIZE_STEP_MS=300L
        /** Sessions in this process in which the service heard speech and wrote nothing. */
        var muteSessions=0
    }
}

/** How Android recogniser endings are treated. Endpointing is normal; only repeated hard failures stop a session. */
internal object SpeechRestartPolicy {
    enum class Kind{SILENCE,RECREATE,TRANSIENT,FATAL}
    const val MAX_CONSECUTIVE_FAILURES=6
    /** null is a clean end of a recognition session (segment end or final result). */
    fun kind(code:Int?):Kind=when(code){
        null,SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT->Kind.SILENCE
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED,SpeechRecognizer.ERROR_CLIENT,SpeechRecognizer.ERROR_RECOGNIZER_BUSY->Kind.RECREATE
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE->Kind.FATAL
        else->Kind.TRANSIENT
    }
    /** A silence endpoint that lasted a normal time is not a failure; one that dies instantly is. */
    fun countsAsFailure(kind:Kind,ranMs:Long)=when(kind){
        Kind.SILENCE->ranMs<MIN_HEALTHY_MS
        Kind.FATAL->false
        else->true
    }
    fun delay(kind:Kind,failures:Int):Long?{
        if(failures>MAX_CONSECUTIVE_FAILURES)return null
        if(failures==0)return 0L
        return minOf(250L shl (failures-1).coerceAtMost(4),3_000L)
    }
    const val MIN_HEALTHY_MS=400L
}

/** Evidence that a recognition service is not reading the audio pipe it was given. */
internal object SpeechAudioSourceProbe {
    const val STRIKES=2
    private const val UNREAD_BYTES=SpeechReplay.BYTES_PER_MS*1_500
    /** The service neither consumed our PCM nor produced a single callback of speech activity. */
    fun refused(ranMs:Long,unreadBytes:Long,heard:Boolean,code:Int?):Boolean{
        if(code==SpeechRecognizer.ERROR_CLIENT&&!heard&&ranMs<1_500)return true
        return ranMs>=2_500&&unreadBytes>=UNREAD_BYTES
    }
}

/**
 * Remembers, per OS build, that the device's recogniser ignored EXTRA_AUDIO_SOURCE.
 *
 * The verdict expires: a refusal observed under a transient device condition (for example ringer/Silent Mode, a
 * busy recognition service or a pending model) must not force the bundled engine for the lifetime of the OS build.
 * After [RECHECK_MS] the Android recogniser is tried again; repeated refusal simply records a new verdict.
 */
internal object AndroidAudioSource {
    private const val KEY="android_audio_source_refused_build"
    private const val AT="android_audio_source_refused_at"
    const val RECHECK_MS=24L*60*60*1000
    internal fun supported(refusedBuild:String?,refusedAt:Long,fingerprint:String,now:Long):Boolean =
        refusedBuild!=fingerprint || refusedAt<=0L || now-refusedAt !in 0 until RECHECK_MS
    fun supported(context:Context):Boolean{
        val prefs=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE)
        return supported(prefs.getString(KEY,null),prefs.getLong(AT,0L),Build.FINGERPRINT,System.currentTimeMillis())
    }
    fun markUnsupported(context:Context)=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE).edit()
        .putString(KEY,Build.FINGERPRINT).putLong(AT,System.currentTimeMillis()).apply()
}
