package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.suspendCancellableCoroutine
import my.aksara.nativeapp.core.design.plainMessagePreview
import my.aksara.nativeapp.feature.studio.StudioGateway
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

internal fun listenText(source:String):String = plainMessagePreview(
    source.replace(Regex("(?ms)^[ \\t]*(?:`{3,}|~{3,}).*?(?:^[ \\t]*(?:`{3,}|~{3,})[^\\n]*$|\\z)")," ")
)

/** One playback owner per Chat screen. No microphone and no simulated Live session. */
internal class MessageListenEngine(context:Context,private val scope:CoroutineScope) {
    private val app=context.applicationContext
    private val manager=app.getSystemService(AudioManager::class.java)
    private val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private var focus:AudioFocusRequest?=null
    private var job:Job?=null
    private var player:MediaPlayer?=null
    private var tts:TextToSpeech?=null
    private var ttsReady:CompletableDeferred<Int>?=null
    private var keepTtsWarm=false
    fun setReadingMode(enabled:Boolean){
        keepTtsWarm=enabled
        if(enabled)prepareTts() else if(activeId==null)releaseTts()
    }
    private fun prepareTts():CompletableDeferred<Int>{
        ttsReady?.let{return it}
        val ready=CompletableDeferred<Int>();ttsReady=ready
        try{tts=TextToSpeech(app){status->ready.complete(status)}}catch(e:Exception){ready.completeExceptionally(e)}
        return ready
    }
    private fun releaseTts(){ttsReady?.cancel();ttsReady=null;tts?.let{runCatching{it.stop();it.shutdown()}};tts=null}
    private var temp:File?=null
    private var generation=0L
    var activeId by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var filePlaybackReady by mutableStateOf(false);private set
    var filePlaybackPaused by mutableStateOf(false);private set
    fun filePositionMs(id:String):Long?=if(activeId==id&&filePlaybackReady)runCatching{player?.currentPosition?.toLong()}.getOrNull() else null
    fun fileDurationMs(id:String):Long?=if(activeId==id&&filePlaybackReady)runCatching{player?.duration?.toLong()}.getOrNull() else null
    fun pauseOrResumeFile(id:String){
        if(activeId!=id||!filePlaybackReady)return
        val p=player?:return
        runCatching{
            if(filePlaybackPaused)p.start() else p.pause()
            filePlaybackPaused=!filePlaybackPaused
            NativeRuntimeBus.publish("message.listen",if(filePlaybackPaused)"idle" else "running")
        }
            .onFailure{stop();error="Audio playback failed"}
    }

    fun stop() {
        generation++
        job?.cancel();job=null
        release()
        activeId=null
        NativeRuntimeBus.publish("message.listen","idle")
    }
    private fun release() {
        filePlaybackReady=false;filePlaybackPaused=false
        player?.let{runCatching{it.release()}};player=null
        if(keepTtsWarm)tts?.let{runCatching{it.stop()}} else releaseTts()
        temp?.delete();temp=null
        focus?.let{runCatching{manager?.abandonAudioFocusRequest(it)}};focus=null
    }
    fun toggle(id:String,source:String,locale:Locale=Locale("ms","MY"),localOnly:Boolean=false) {
        if(activeId==id){stop();return}
        stop();error=null
        val text=listenText(source)
        if(text.isBlank()){error="No readable text";return}
        val token=generation
        val request=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setOnAudioFocusChangeListener{change->
                if(change<0)scope.launch{if(generation==token)stop()}
            }.build()
        if(manager?.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){
            error="Audio focus unavailable";return
        }
        focus=request;activeId=id
        NativeRuntimeBus.publish("message.listen","running")
        if(!localOnly&&locale.language=="ms"&&text.length<=200)prepareTts()
        job=scope.launch {
            try {
                // Gateway's existing Aoede endpoint has a 200-character limit.
                // Prefer local speech for long responses to avoid dozens of cloud requests.
                if(!localOnly&&locale.language=="ms"&&text.length<=200) {
                    try {
                        val audio=withTimeoutOrNull(1800L){StudioGateway.speech(text,"gemini","ms")}?:error("Speech gateway timed out")
                        playWav(audio.bytes)
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){player?.let{runCatching{it.release()}};player=null;temp?.delete();temp=null;speakLocal(text,locale,localOnly)}
                }else speakLocal(text,locale,localOnly)
            }catch(e:TimeoutCancellationException){if(generation==token)error="Speech engine initialization timed out"}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==token)error=e.message?:"Listen unavailable"}
            finally{if(generation==token){release();activeId=null;job=null;NativeRuntimeBus.publish("message.listen","idle")}}
        }
    }
    /** Play an explicit private note through the same audio focus and release owner. */
    fun toggleFile(id:String,file:File){
        if(activeId==id){stop();return}
        stop();error=null
        if(!file.isFile){error="Audio unavailable";return}
        val token=generation
        val request=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setOnAudioFocusChangeListener{change->if(change<0)scope.launch{if(generation==token)stop()}}.build()
        if(manager?.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){error="Audio focus unavailable";return}
        focus=request;activeId=id;NativeRuntimeBus.publish("message.listen","running")
        job=scope.launch{
            try{playFile(file,privateNote=true)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==token)error="Audio playback failed"}
            finally{if(generation==token){release();activeId=null;job=null;NativeRuntimeBus.publish("message.listen","idle")}}
        }
    }
    private suspend fun playWav(bytes:ByteArray) {
        val output=File.createTempFile("aksara-listen-",".wav",app.cacheDir)
        temp=output
        withContext(Dispatchers.IO){output.writeBytes(bytes)}
        playFile(output)
    }
    private suspend fun playFile(output:File,privateNote:Boolean=false){
        suspendCancellableCoroutine<Unit>{continuation->
            val p=MediaPlayer();player=p
            p.setAudioAttributes(attrs);p.setDataSource(output.absolutePath)
            p.setOnPreparedListener{if(continuation.isActive){it.start();NativeRuntimeBus.publish("message.listen","playing");if(privateNote)filePlaybackReady=true}}
            p.setOnCompletionListener{if(continuation.isActive)continuation.resume(Unit)}
            p.setOnErrorListener{_,_,_->if(continuation.isActive)continuation.resumeWith(Result.failure(IllegalStateException("Audio playback failed")));true}
            p.prepareAsync()
        }
    }
    private suspend fun speakLocal(text:String,locale:Locale,localOnly:Boolean) {
        val status=try{withTimeout(15_000L){prepareTts().await()}}catch(e:TimeoutCancellationException){releaseTts();throw e}catch(e:CancellationException){throw e}catch(e:Exception){releaseTts();throw e}
        if(status!=TextToSpeech.SUCCESS){releaseTts();error("Speech engine unavailable")}
        val engine=tts?:error("Speech engine unavailable")
        engine.setAudioAttributes(attrs)
        check(engine.setLanguage(locale)>=TextToSpeech.LANG_AVAILABLE){"Speech voice unavailable for "+locale.language}
        if(localOnly){
            val voice=engine.voices.orEmpty().filter{!it.isNetworkConnectionRequired&&it.locale.language==locale.language}.maxByOrNull{if(it.locale==locale)Int.MAX_VALUE else it.quality}
                ?:error("Offline speech voice unavailable for "+locale.language)
            check(engine.setVoice(voice)==TextToSpeech.SUCCESS){"Offline speech voice unavailable"}
        }
        val limit=TextToSpeech.getMaxSpeechInputLength().coerceAtLeast(1)
        val chunks=text.chunked(limit)
        suspendCancellableCoroutine<Unit>{continuation->
            val finished=AtomicBoolean(false)
            fun complete(result:Result<Unit>){if(finished.compareAndSet(false,true)&&continuation.isActive)continuation.resumeWith(result)}
            val last="listen-${generation}-${chunks.lastIndex}"
            engine.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                override fun onStart(id:String?){if(id?.startsWith(last.substringBeforeLast("-")+"-")==true)scope.launch{if(continuation.isActive)NativeRuntimeBus.publish("message.listen","playing")}}
                override fun onDone(id:String?){if(id==last)complete(Result.success(Unit))}
                override fun onError(id:String?){if(id?.startsWith(last.substringBeforeLast("-")+"-")==true)complete(Result.failure(IllegalStateException("Speech playback failed")))}
            })
            chunks.forEachIndexed{index,chunk->
                val result=engine.speak(chunk,if(index==0)TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,null,"listen-${generation}-$index")
                if(result==TextToSpeech.ERROR)complete(Result.failure(IllegalStateException("Speech unavailable")))
            }
        }
    }
}
