package my.aksara.nativeapp.feature.voice

import android.content.Context
import android.os.SystemClock
import my.aksara.engine.voice.IlmuAsrSession
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import my.aksara.engine.voice.IlmuAsrEvent
import my.aksara.engine.voice.IlmuVoiceTransport
import my.aksara.nativeapp.core.network.BackendRoutes
import my.aksara.nativeapp.core.network.InstallationToken
import my.aksara.nativeapp.core.network.SharedHttp
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Explicit permission distinct from Android system speech fallback. Existing local-only choices stay local. */
internal object IlmuVoiceConsent {
    private const val KEY = "ilmu_cloud_voice_allowed_v1"
    fun allowed(context: Context):Boolean {
        val prefs=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE)
        return SpeechEngineSelection.cloudAllowed(if(prefs.contains(KEY))prefs.getBoolean(KEY,false)else null)
    }
    fun set(context: Context, value: Boolean) {
        context.getSharedPreferences("aksara_voice", Context.MODE_PRIVATE).edit().putBoolean(KEY, value).apply()
    }
    fun selected(context: Context) = BundledSpeech.engine(context) == SpeechEngine.ILMU && allowed(context)
    fun explicitlyDisabled(context: Context):Boolean {
        val prefs=context.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE)
        return prefs.contains(KEY)&&!prefs.getBoolean(KEY,false)
    }
}

internal object IlmuSecondaryVoice {
    val transport by lazy { IlmuVoiceTransport(BackendRoutes.configuredOrigin, SharedHttp.base, InstallationToken::current) }
    fun language(tag: String): String = tag.substringBefore('-').lowercase(java.util.Locale.ROOT).takeIf { it.length == 2 } ?: "auto"
    const val FRAME_BYTES = 1280 // PCM16, mono, 16000 Hz, 40 ms

    class FileFailure(val audioSent:Boolean,message:String):IllegalStateException(message)
    /** One paced, reusable manual ASR socket per file, renewed only at a completed chunk if nearing platform expiry. */
    suspend fun transcribe(file: File, allowed:()->Boolean, onProgress: (Int,String)->Unit):String {
        val output=mutableListOf<String>()
        var admitted=false
        var session:IlmuAsrSession?=null
        var events:Channel<IlmuAsrEvent>?=null
        var openedAt=0L
        val ids=HashSet<String>()
        fun closeSession(){session?.close();events?.cancel();session=null;events=null;ids.clear()}
        suspend fun ensureSession(){
            // Netlify's session ceiling is 29m50s; keep a 2-minute renewal margin for the next 30s chunk.
            if(session!=null&&SystemClock.elapsedRealtime()-openedAt<27*60_000L)return
            closeSession()
            check(allowed()){"ILMU Voice Data disabled"}
            val frames=Channel<IlmuAsrEvent>(32)
            events=frames
            session=transport.openAsr("auto", manual=true){event->if(!frames.trySend(event).isSuccess)frames.close()}
            openedAt=SystemClock.elapsedRealtime()
            withTimeout(30_000L){
                while(true)when(val event=frames.receive()){
                    IlmuAsrEvent.Ready->break
                    is IlmuAsrEvent.Failure->error("ILMU speech unavailable ("+event.code+")")
                    is IlmuAsrEvent.Closed->error("ILMU speech connection closed")
                    else->Unit
                }
            }
        }
        try{
            VoicePcmDecoder.decodeEach(file){samples,index,total->
                ensureSession()
                val active=checkNotNull(session)
                val frames=checkNotNull(events)
                val bytes=ByteArray(FRAME_BYTES)
                var at=0
                while(at<samples.size){
                    currentCoroutineContext().ensureActive()
                    val count=minOf(bytes.size/2,samples.size-at)
                    for(i in 0 until count){
                        val sample=(samples[at+i].coerceIn(-1f,1f)*32767).toInt()
                        bytes[i*2]=sample.toByte();bytes[i*2+1]=(sample shr 8).toByte()
                    }
                    check(allowed()){"ILMU Voice Data disabled"}
                    admitted=true
                    check(active.sendPcm(bytes,count=count*2)){"ILMU speech connection interrupted; audio retained"}
                    at+=count
                    delay((count*1000L/16_000).coerceAtLeast(1L))
                }
                // Provider minimum commit is 100 ms. Pad a tiny trailing decoded chunk, never crop it.
                if(samples.size<1600){
                    val silence=ByteArray((1600-samples.size)*2)
                    check(active.sendPcm(silence)){"ILMU speech connection interrupted; audio retained"}
                }
                check(active.commit()){"ILMU speech could not finalize"}
                val text=withTimeout(45_000L){
                    while(true)when(val event=frames.receive()){
                        is IlmuAsrEvent.Transcript->if(ids.add(event.itemId))return@withTimeout event.text
                        is IlmuAsrEvent.Failure->error("ILMU speech failed ("+event.code+")")
                        is IlmuAsrEvent.Closed->error("ILMU speech connection closed")
                        else->Unit
                    }
                    @Suppress("UNREACHABLE_CODE") ""
                }
                if(text.isNotBlank())output+=text.trim()
                withContext(Dispatchers.Main.immediate){onProgress((index*100/total.coerceAtLeast(1)).coerceIn(0,100),output.joinToString(" "))}
            }
        }catch(e:TimeoutCancellationException){throw FileFailure(admitted,"ILMU transcription timed out; audio retained")}
        catch(e:CancellationException){throw e}
        catch(e:Exception){throw FileFailure(admitted,e.message?.take(100)?:"ILMU transcription unavailable; audio retained")}
        finally{closeSession()}
        return output.joinToString(" ").ifBlank{error("No speech recognized")}
    }
}

/** Single live microphone session. Only admitted final transcripts are delivered once per item ID. */
internal class IlmuMicCapture {
    private val finishing=AtomicBoolean(false)
    private val closed=AtomicBoolean(false)
    private val sent=AtomicBoolean(false)
    @Volatile private var capture:PcmCapture?=null
    val audioSent:Boolean get()=sent.get()
    fun finish(){finishing.set(true);capture?.ring?.wake()}
    fun close(){if(closed.compareAndSet(false,true)){capture?.stop()}}
    private sealed interface Signal {
        data class Event(val value:IlmuAsrEvent):Signal
        data object End:Signal
        data class Error(val message:String):Signal
    }
    suspend fun listen(language:String,autoTurn:Boolean,allowed:()->Boolean,onReady:()->Unit,onLevel:(Float)->Unit,onText:(String)->Unit):String=coroutineScope {
        val signals=Channel<Signal>(64)
        val session=IlmuSecondaryVoice.transport.openAsr(language,manual=false){event->
            if(!signals.trySend(Signal.Event(event)).isSuccess) signals.close()
        }
        val chronology=IlmuTranscriptOrder()
        val speaking=linkedSetOf<String>()
        val sentBytes=AtomicLong(0)
        var lastCommittedBytes=0L
        var manualFinalPending=false
        var sender:Job?=null
        try{
            withTimeout(30_000L){
                while(true){
                    when(val signal=signals.receive()){
                        is Signal.Event -> when(val event=signal.value){
                            IlmuAsrEvent.Ready -> break
                            is IlmuAsrEvent.Failure -> error("ILMU speech unavailable ("+event.code+")")
                            is IlmuAsrEvent.Closed -> error("ILMU speech connection closed")
                            else -> Unit
                        }
                        else -> error("ILMU speech connection unavailable")
                    }
                }
            }
            if(finishing.get()||closed.get())return@coroutineScope ""
            val mic=PcmCapture(bufferSeconds=30)
            capture=mic
            if(closed.get())mic.stop()
            check(withContext(Dispatchers.IO){mic.start(onLevel,{message->signals.trySend(Signal.Error(message))})}){"Microphone is in use"}
            onReady()
            sender=launch(Dispatchers.IO){
                var cursor=0L
                val bytes=ByteArray(IlmuSecondaryVoice.FRAME_BYTES)
                try{
                    while(isActive&&!closed.get()){
                        if(finishing.get()&&mic.isRunning)mic.closeMicrophone()
                        val(next,count)=mic.ring.read(cursor,bytes){if(closed.get())0L else Long.MAX_VALUE}
                        if(count<0)break
                        check(next-count==cursor){"Audio capture buffer overflow"}
                        check(allowed()){"ILMU Voice Data disabled"}
                        sent.set(true) // Failed writes are not proof of non-admission.
                        check(session.sendPcm(bytes,count=count)){"ILMU speech connection interrupted"}
                        sentBytes.addAndGet(count.toLong())
                        cursor=next
                    }
                    // Main event owner decides how to finalize after all PCM has been queued.
                    signals.send(Signal.End)
                }catch(e:CancellationException){throw e}
                catch(e:Exception){signals.trySend(Signal.Error(e.message?:"ILMU speech connection interrupted"))}
            }
            var ending=false
            suspend fun receive():Signal = if(ending)withTimeout(45_000L){signals.receive()}else signals.receive()
            while(true)when(val signal=receive()){
                is Signal.Error -> error(signal.message)
                Signal.End -> {
                    val remaining=(sentBytes.get()-lastCommittedBytes).coerceAtLeast(0L)
                    // Do not wait for a nonexistent receipt if capture was stopped before speech.
                    // A short real utterance is padded to the provider's 100ms commit floor.
                    val realSpeech=speaking.isNotEmpty()||!chronology.hasItems&&mic.voicedMs>0
                    if(IlmuPcmCommit.mayCommit(remaining,realSpeech)){
                        val padding=IlmuPcmCommit.silencePadding(remaining,realSpeech)
                        if(padding>0){
                            check(allowed()){"ILMU Voice Data disabled"}
                            check(session.sendPcm(ByteArray(padding))){"ILMU speech connection interrupted"}
                        }
                        check(session.commit()){"ILMU speech could not finalize"}
                        manualFinalPending=true
                    }
                    if(chronology.hasPending||manualFinalPending)ending=true else break
                }
                is Signal.Event -> when(val event=signal.value){
                    is IlmuAsrEvent.SpeechStarted->{
                        chronology.register(event.itemId)
                        if(!chronology.completed(event.itemId))speaking+=event.itemId
                    }
                    is IlmuAsrEvent.SpeechStopped->{
                        chronology.register(event.itemId)
                        speaking-=event.itemId
                    }
                    is IlmuAsrEvent.Committed->{
                        chronology.register(event.itemId,event.previousItemId)
                        speaking-=event.itemId
                        lastCommittedBytes=sentBytes.get()
                        manualFinalPending=false
                    }
                    is IlmuAsrEvent.Transcript->{
                        speaking-=event.itemId
                        if(chronology.complete(event.itemId,event.text))onText(chronology.contiguous())
                        if(ending&&!chronology.hasPending&&!manualFinalPending||
                            autoTurn&&chronology.contiguous().isNotBlank())break
                    }
                    is IlmuAsrEvent.Failure->error("ILMU speech failed ("+event.code+")")
                    is IlmuAsrEvent.Closed->error("ILMU speech connection closed")
                    else->Unit
                }
            }
            chronology.contiguous()
        }catch(e:TimeoutCancellationException){
            if(chronology.partial().isNotBlank())onText(chronology.partial())
            throw e
        }catch(e:CancellationException){throw e}
        catch(e:Exception){
            if(chronology.partial().isNotBlank())onText(chronology.partial())
            throw e
        }finally{
            session.close()
            close()
            withContext(NonCancellable){
                sender?.cancelAndJoin()
                capture?.let{it.stop();it.awaitStopped()}
            }
            signals.cancel()
        }
    }
}
