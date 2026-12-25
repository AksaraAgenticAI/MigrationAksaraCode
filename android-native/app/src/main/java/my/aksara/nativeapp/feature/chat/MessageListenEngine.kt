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
import kotlinx.coroutines.channels.Channel
import my.aksara.nativeapp.core.design.plainMessagePreview
import my.aksara.nativeapp.feature.studio.StudioGateway
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

internal fun listenText(source:String):String = plainMessagePreview(SpokenText.withoutCode(source))

/** How fast replies and books are read: one choice for both, kept on this phone. */
internal object ListenSpeed {
    val steps=listOf(.75f,1f,1.25f,1.5f,2f)
    private var kept by mutableFloatStateOf(0f)
    private fun prefs(context:Context)=context.applicationContext.getSharedPreferences("aksara_listen",Context.MODE_PRIVATE)
    fun of(context:Context):Float {if(kept==0f)kept=prefs(context).getFloat("speed",1f).takeIf{it in steps}?:1f;return kept}
    fun next(context:Context):Float {val now=steps[(steps.indexOf(of(context))+1)%steps.size];kept=now;prefs(context).edit().putFloat("speed",now).apply();return now}
    fun label(speed:Float):String=(if(speed==speed.toInt().toFloat())"${speed.toInt()}" else "$speed")+"×"
}

/** The voice a text is read with: installed on this phone, of the text's language and region, and the best of those. */
internal data class ListenVoice(val name:String,val locale:Locale,val quality:Int,val network:Boolean,val installed:Boolean=true)
internal fun bestListenVoice(voices:List<ListenVoice>,wanted:Locale,usual:String?):ListenVoice? =
    voices.filter{!it.network&&it.installed&&it.locale.language==wanted.language}
        .maxWithOrNull(compareBy<ListenVoice>({it.quality},{it.locale.country==wanted.country},{it.name==usual}).thenByDescending{it.name})

/**
 * Reads aloud, and plays one saved recording. Chat has one for its screen; a book has one that is [lasting]: it goes on
 * behind other screens, and when something else takes the sound it waits at its sentence instead of ending.
 * No microphone and no simulated Live session.
 */
internal class MessageListenEngine(context:Context,private val scope:CoroutineScope,private val lasting:Boolean=false) {
    private class Reading(val id:String,val pieces:List<SpokenPiece>,val locale:Locale?,val sample:String,val localOnly:Boolean,val cloudText:String?)
    private var reading:Reading?=null
    /** Set by a call or a direction: the reading goes on by itself afterwards. */
    private var interrupted=false
    /** Reading stands still at [piece]. */
    var paused by mutableStateOf(false);private set
    /** The sentence being read. */
    var piece by mutableIntStateOf(0);private set
    /** A recording of speech for something else, such as a translation, only stops. */
    val canPause:Boolean get()=activeId!=null&&reading?.localOnly==false
    /** Asked after each sentence: true ends the reading there, at the next sentence. */
    var stopAfterSentence:()->Boolean={false}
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
    private fun publish(status:String){if(!lasting)NativeRuntimeBus.publish("message.listen",status)}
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
            publish(if(filePlaybackPaused)"idle" else "running")
        }
            .onFailure{stop();error="Audio playback failed"}
    }

    fun stop() {
        generation++
        job?.cancel();job=null
        release()
        activeId=null
        publish("idle")
    }
    private fun release() {
        reading=null;paused=false;interrupted=false
        if(!lasting)NativeRuntimeBus.publish("message.listen.reply","idle")
        filePlaybackReady=false;filePlaybackPaused=false
        player?.let{runCatching{it.release()}};player=null
        if(keepTtsWarm)tts?.let{runCatching{it.stop()}} else releaseTts()
        temp?.delete();temp=null
        abandonFocus()
    }
    private fun abandonFocus(){focus?.let{runCatching{manager?.abandonAudioFocusRequest(it)}};focus=null}
    /** False when something else holds the sound, such as a call. */
    private fun takeFocus():Boolean {
        lateinit var request:AudioFocusRequest
        request=AudioFocusRequest.Builder(if(lasting)AudioManager.AUDIOFOCUS_GAIN else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setOnAudioFocusChangeListener{change->scope.launch{if(focus===request)focusChanged(change)}}.build()
        if(manager?.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){error="Audio focus unavailable";return false}
        focus=request
        return true
    }
    private fun focusChanged(change:Int){
        when{
            change==AudioManager.AUDIOFOCUS_GAIN->if(paused&&interrupted)speak()
            change>=0->Unit
            !canPause->stop()
            change==AudioManager.AUDIOFOCUS_LOSS->if(lasting)pause() else stop()
            !paused->{hold();interrupted=true}
        }
    }
    private fun hold(){
        paused=true
        if(player!=null)runCatching{player?.pause()} else{generation++;job?.cancel();job=null;tts?.let{runCatching{it.stop()}}}
        publish("paused")
    }
    fun pause(){
        if(!canPause)return
        if(!paused)hold()
        interrupted=false
        abandonFocus()
    }
    fun resume(){if(canPause&&paused&&(focus!=null||takeFocus()))speak()}
    /** Reads on from another sentence; a paused reading only moves there. */
    fun moveTo(index:Int){
        val target=reading?:return
        if(target.pieces.isEmpty()||player!=null)return
        piece=index.coerceIn(target.pieces.indices)
        if(!paused)speak()
    }
    /** The new speed is heard at once, from the start of this sentence. */
    fun speedChanged(){if(canPause&&!paused&&player==null)speak()}
    /** [locale] is given only by a caller that knows the language; otherwise the text decides. */
    fun toggle(id:String,source:String,locale:Locale?=null,localOnly:Boolean=false) {
        if(activeId==id){stop();return}
        val text=listenText(source)
        val pieces=SpokenText.reply(source,locale?:MALAY)
        if(text.isBlank()||pieces.isEmpty()){stop();error="No readable text";return}
        // Gateway's existing Aoede endpoint has a 200-character limit.
        // Prefer local speech for long responses to avoid dozens of cloud requests.
        start(Reading(id,pieces,locale,text,localOnly,text.takeIf{!localOnly&&it.length<=200}),0)
        if(!localOnly&&activeId==id)NativeRuntimeBus.publish("message.listen.reply","active")
    }
    /** A book: sentences already found, from the one where the reader is. Always the phone's own voice. */
    fun read(id:String,pieces:List<SpokenPiece>,from:Int,locale:Locale?){
        if(pieces.isNotEmpty())start(Reading(id,pieces,locale,"",localOnly=false,cloudText=null),from.coerceIn(pieces.indices))
    }
    private fun start(next:Reading,from:Int){
        stop();error=null
        if(!takeFocus())return
        reading=next;piece=from;activeId=next.id
        speak()
    }
    private fun speak(){
        val now=reading?:return
        val running=player
        paused=false;interrupted=false;error=null
        if(running!=null){
            runCatching{running.start()}.onSuccess{publish("playing")}.onFailure{stop();error="Audio playback failed"}
            return
        }
        job?.cancel()
        val token=++generation
        publish("running")
        prepareTts()
        job=scope.launch {
            var waits=false
            try {
                val locale=now.locale?:withContext(Dispatchers.Default){SpokenLanguage.detect(app,now.sample)}?:MALAY
                if(now.cloudText!=null&&piece==0&&locale.language=="ms") {
                    val text=now.cloudText
                    try {
                        val audio=withTimeoutOrNull(1800L){StudioGateway.speech(text,"gemini","ms")}?:error("Speech gateway timed out")
                        playWav(audio.bytes)
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){player?.let{runCatching{it.release()}};player=null;temp?.delete();temp=null;waits=speakLocal(now,locale,token)}
                }else waits=speakLocal(now,locale,token)
            }catch(e:TimeoutCancellationException){if(generation==token){error="Speech engine initialization timed out";waits=lasting}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==token){error=e.message?:"Listen unavailable";waits=lasting}}
            finally{if(generation==token&&!waits){release();activeId=null;job=null;publish("idle")}}
            if(waits&&generation==token)pause()
        }
    }
    /** Play an explicit private note through the same audio focus and release owner. */
    fun toggleFile(id:String,file:File){
        if(activeId==id){stop();return}
        stop();error=null
        if(!file.isFile){error="Audio unavailable";return}
        val token=generation
        if(!takeFocus())return
        activeId=id;publish("running")
        job=scope.launch{
            try{playFile(file,privateNote=true)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==token)error="Audio playback failed"}
            finally{if(generation==token){release();activeId=null;job=null;publish("idle")}}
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
            p.setOnPreparedListener{if(continuation.isActive){if(!paused){it.start();publish("playing")};if(privateNote)filePlaybackReady=true}}
            p.setOnCompletionListener{if(continuation.isActive)continuation.resume(Unit)}
            p.setOnErrorListener{_,_,_->if(continuation.isActive)continuation.resumeWith(Result.failure(IllegalStateException("Audio playback failed")));true}
            p.prepareAsync()
        }
    }
    /** Says the pieces from [piece] on. True when it was asked to end after a sentence and waits at the next one. */
    private suspend fun speakLocal(now:Reading,locale:Locale,token:Long):Boolean {
        val status=try{withTimeout(15_000L){prepareTts().await()}}catch(e:TimeoutCancellationException){releaseTts();throw e}catch(e:CancellationException){throw e}catch(e:Exception){releaseTts();throw e}
        if(status!=TextToSpeech.SUCCESS){releaseTts();error("Speech engine unavailable")}
        val engine=tts?:error("Speech engine unavailable")
        engine.setAudioAttributes(attrs)
        check(engine.setLanguage(locale)>=TextToSpeech.LANG_AVAILABLE){"Speech voice unavailable for "+locale.language}
        val voices=runCatching{engine.voices}.getOrNull().orEmpty()
        val best=bestListenVoice(voices.map{ListenVoice(it.name,it.locale,it.quality,it.isNetworkConnectionRequired,TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty())},
            locale,runCatching{engine.voice?.name}.getOrNull())
        val chosen=best?.let{wanted->voices.first{it.name==wanted.name}}
        val set=chosen!=null&&engine.setVoice(chosen)==TextToSpeech.SUCCESS
        // What has to stay on this phone is never read by a voice that needs the network.
        if(now.localOnly)check(set){"Offline speech voice unavailable for "+locale.language}
        engine.setSpeechRate(if(now.localOnly)1f else ListenSpeed.of(app))
        val prefix="listen-$token-"
        val events=Channel<Pair<Char,Int>>(Channel.UNLIMITED)
        fun event(kind:Char,id:String?){if(id!=null&&id.startsWith(prefix))id.removePrefix(prefix).toIntOrNull()?.let{events.trySend(kind to it)}}
        engine.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
            override fun onStart(id:String?)=event('s',id)
            override fun onDone(id:String?)=event('d',id)
            @Deprecated("Deprecated in Java") override fun onError(id:String?)=event('e',id)
            override fun onError(id:String?,code:Int)=event('e',id)
        })
        var queued=piece
        fun queue(mode:Int=TextToSpeech.QUEUE_ADD){
            val next=now.pieces.getOrNull(queued)?:return
            check(engine.speak(next.text,mode,null,prefix+queued)!=TextToSpeech.ERROR){"Speech unavailable"}
            if(queued<now.pieces.lastIndex)engine.playSilentUtterance(next.pauseMs,TextToSpeech.QUEUE_ADD,"pause-$token-$queued")
            queued++
        }
        // The next sentence is already with the voice while one is read, so nothing is heard to load between them.
        queue(TextToSpeech.QUEUE_FLUSH);queue()
        for((kind,index) in events)when(kind){
            's'->{piece=index;publish("playing");if(queued<=index+1)queue()}
            'd'->{
                if(index>=now.pieces.lastIndex)return false
                if(stopAfterSentence()){engine.stop();piece=index+1;return true}
            }
            else->error("Speech playback failed")
        }
        return false
    }
    private companion object{val MALAY=Locale("ms","MY")}
}
