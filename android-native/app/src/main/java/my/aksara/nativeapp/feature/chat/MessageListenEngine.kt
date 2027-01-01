package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.PlaybackParams
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import my.aksara.engine.voice.HeardLips
import my.aksara.engine.voice.IlmuVoiceTransport
import my.aksara.nativeapp.feature.voice.IlmuVoiceConsent
import my.aksara.nativeapp.feature.voice.IlmuSecondaryVoice
import my.aksara.nativeapp.core.design.plainMessagePreview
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
    /** Not [complete]: more pieces come, and the voice waits for them at the end. */
    private class Reading(val id:String,@Volatile var pieces:List<SpokenPiece>,val locale:Locale?,val sample:String,val localOnly:Boolean,@Volatile var complete:Boolean=true,val cloud:Boolean=false)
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
    /** The words being said now, for a character that moves its lips to them. */
    @Volatile var saying:my.aksara.nativeapp.feature.sara.SaraReading?=null;private set
    private val lips=HeardLips(IlmuVoiceTransport.OUTPUT_HZ)
    /** The mouth of the voice that reads: from its sound where that is here, and from the letters where the phone's own voice reads. */
    fun mouth(out:FloatArray):Float {
        val words=saying
        if(words==null){out.fill(0f);return 0f}
        val track=cloudTrack?:return words.mouth(out)
        return lips.read(track,out,cloudSpeed)
    }
    private var job:Job?=null
    private var player:MediaPlayer?=null
    @Volatile private var cloudTrack:AudioTrack?=null
    @Volatile private var cloudSpeed=1f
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
    /** Tells the voice that [Reading.pieces] has grown. */
    private var grown:(()->Unit)?=null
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
        reading=null;grown=null;saying=null;paused=false;interrupted=false
        filePlaybackReady=false;filePlaybackPaused=false
        player?.let{runCatching{it.release()}};player=null
        stopCloudTrack()
        if(keepTtsWarm)tts?.let{runCatching{it.stop()}} else releaseTts()
        abandonFocus()
    }
    private fun stopCloudTrack(){cloudTrack?.let{track->runCatching{track.pause();track.flush();track.release()}};cloudTrack=null}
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
        paused=true;saying=null
        generation++;job?.cancel();job=null;stopCloudTrack();tts?.let{runCatching{it.stop()}}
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
        if(target.pieces.isEmpty())return
        piece=index.coerceIn(target.pieces.indices)
        if(!paused)speak()
    }
    /** The new speed is heard at once, from the start of this sentence. */
    fun speedChanged(){
        if(!canPause||paused)return
        val track=cloudTrack
        if(track!=null){
            // TTS PCM is independent of speed. Do not incur another provider call for this sentence.
            if(track.playState==AudioTrack.PLAYSTATE_PLAYING)
                runCatching{val speed=ListenSpeed.of(app);track.playbackParams=PlaybackParams().setSpeed(speed).setPitch(1f);cloudSpeed=speed}
            return
        }
        speak()
    }
    /** Says one text with a voice installed on this phone, or stops saying it. */
    fun toggle(id:String,source:String,locale:Locale?=null,allowCloud:Boolean=false) {
        if(activeId==id){stop();return}
        val text=listenText(source)
        val pieces=SpokenText.reply(source,locale?:MALAY)
        if(text.isBlank()||pieces.isEmpty()){stop();error="No readable text";return}
        start(Reading(id,pieces,locale,text,localOnly=true,cloud=allowCloud&&IlmuVoiceConsent.selected(app)),0)
    }
    /** A book or reply: sentences already found. Explicit cloud voice selection enables ILMU; otherwise local. */
    fun read(id:String,pieces:List<SpokenPiece>,from:Int,locale:Locale?,complete:Boolean=true){
        if(pieces.isNotEmpty())start(Reading(id,pieces,locale,"",localOnly=false,complete=complete,cloud=IlmuVoiceConsent.selected(app)),from.coerceIn(pieces.indices))
    }
    /** More of a reply that is still being written. When its beginning became another text, the voice starts there again. */
    fun extend(id:String,pieces:List<SpokenPiece>,complete:Boolean){
        val now=reading?.takeIf{it.id==id}?:return
        val changed=(0..piece).firstOrNull{now.pieces.getOrNull(it)?.text!=pieces.getOrNull(it)?.text}
        now.pieces=pieces;now.complete=complete
        if(pieces.isEmpty()){if(complete)stop()} else if(changed!=null)moveTo(changed) else grown?.invoke()
    }
    private fun start(next:Reading,from:Int){
        stop();error=null
        if(!takeFocus())return
        reading=next;piece=from;activeId=next.id
        speak()
    }
    private fun speak(){
        val now=reading?:return
        paused=false;interrupted=false;error=null
        job?.cancel();stopCloudTrack()
        val token=++generation
        publish("running")
        if(!now.cloud||!IlmuVoiceConsent.selected(app))prepareTts()
        job=scope.launch {
            var waits=false
            try {
                val locale=now.locale?:withContext(Dispatchers.Default){SpokenLanguage.detect(app,now.sample)}?:MALAY
                waits=if(now.cloud&&IlmuVoiceConsent.selected(app))speakCloud(now,locale,token) else speakLocal(now,locale,token)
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
            try{playFile(file)}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==token)error="Audio playback failed"}
            finally{if(generation==token){release();activeId=null;job=null;publish("idle")}}
        }
    }
    private suspend fun playFile(output:File){
        suspendCancellableCoroutine<Unit>{continuation->
            val p=MediaPlayer();player=p
            p.setAudioAttributes(attrs);p.setDataSource(output.absolutePath)
            p.setOnPreparedListener{if(continuation.isActive){it.start();publish("playing");filePlaybackReady=true}}
            p.setOnCompletionListener{if(continuation.isActive)continuation.resume(Unit)}
            p.setOnErrorListener{_,_,_->if(continuation.isActive)continuation.resumeWith(Result.failure(IllegalStateException("Audio playback failed")));true}
            p.prepareAsync()
        }
    }
    /** Same sentence cursor and focus owner as offline reading; no replay after partial PCM. */
    private suspend fun speakCloud(now:Reading,locale:Locale,token:Long):Boolean{
        val changes=Channel<Unit>(Channel.CONFLATED)
        grown={changes.trySend(Unit)}
        val voice=app.getSharedPreferences("aksara_voice",Context.MODE_PRIVATE).getString("ilmu_voice","voice_1")
            ?.takeIf{it in IlmuVoiceTransport.VOICES}?:"voice_1"
        val language=locale.language.takeIf{it in setOf("ms","en","id","zh","yue")}
            ?:return speakLocal(now,locale,token)
        var index=piece
        try{
            while(generation==token){
                currentCoroutineContext().ensureActive()
                val sentence=now.pieces.getOrNull(index)
                if(sentence==null){if(now.complete)return false;changes.receive();continue}
                piece=index
                if(!IlmuVoiceConsent.selected(app))return speakLocal(now,locale,token)
                val speed=if(now.localOnly)1f else ListenSpeed.of(app)
                var received=false
                try{
                    val minimum=AudioTrack.getMinBufferSize(IlmuVoiceTransport.OUTPUT_HZ,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
                    check(minimum>0){"Audio playback unavailable"}
                    val track=AudioTrack.Builder().setAudioAttributes(attrs)
                        .setAudioFormat(AudioFormat.Builder().setSampleRate(IlmuVoiceTransport.OUTPUT_HZ).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                        .setBufferSizeInBytes(maxOf(minimum,IlmuVoiceTransport.OUTPUT_HZ/5*2)).setTransferMode(AudioTrack.MODE_STREAM).build()
                    cloudTrack=track
                    check(track.state==AudioTrack.STATE_INITIALIZED){"Audio playback unavailable"}
                    var frames=0L
                    // Native playback owns the full 0.75x–2x range; ILMU accepts a narrower speed range.
                    IlmuSecondaryVoice.transport.speak(sentence.text,voice,language,1.0){bytes->
                        currentCoroutineContext().ensureActive()
                        check(IlmuVoiceConsent.selected(app)){"ILMU Voice Data disabled"}
                        if(!received){
                            received=true;track.play()
                            track.playbackParams=PlaybackParams().setSpeed(if(now.localOnly)1f else ListenSpeed.of(app)).setPitch(1f)
                            cloudSpeed=track.playbackParams.speed
                            publish("playing")
                            saying=my.aksara.nativeapp.feature.sara.SaraReading(sentence.text,speed).also{it.start()}
                        }
                        withContext(Dispatchers.IO){
                            var offset=0
                            while(offset<bytes.size){
                                ensureActive()
                                val written=track.write(bytes,offset,minOf(bytes.size-offset,3840),AudioTrack.WRITE_BLOCKING)
                                check(written>0){"Audio playback interrupted"}
                                lips.push(track,bytes,offset,written)
                                offset+=written;frames+=written/2
                            }
                        }
                    }
                    // Do not advance the sentence before buffered audio really played.
                    withTimeout((frames*1000/IlmuVoiceTransport.OUTPUT_HZ/ListenSpeed.steps.min()).toLong()+5_000L){
                        while((track.playbackHeadPosition.toLong() and 0xFFFFFFFFL)<frames)delay(20)
                    }
                }catch(e:TimeoutCancellationException){
                    if(!received){stopCloudTrack();my.aksara.nativeapp.core.network.RuntimeTelemetry.speechNote("ILMU TTS unavailable before playback; local voice");return speakLocal(now,locale,token)}
                    error("ILMU audio playback interrupted")
                }catch(e:CancellationException){throw e}
                catch(e:Exception){
                    if(!received){stopCloudTrack();my.aksara.nativeapp.core.network.RuntimeTelemetry.speechNote("ILMU TTS unavailable before playback; local voice");return speakLocal(now,locale,token)}
                    error("ILMU audio playback interrupted")
                }finally{if(generation==token){stopCloudTrack();saying=null}}
                if(stopAfterSentence()&&piece<now.pieces.lastIndex){piece++;return true}
                if(now.complete&&piece>=now.pieces.lastIndex)return false
                delay(sentence.pauseMs)
                index++
            }
            return false
        }finally{changes.cancel()}
    }
    /** Says the pieces from [piece] on. True when it was asked to end after a sentence and waits at the next one. */
    private suspend fun speakLocal(now:Reading,locale:Locale,token:Long):Boolean {
        val status=try{withTimeout(15_000L){prepareTts().await()}}catch(e:TimeoutCancellationException){releaseTts();throw e}catch(e:CancellationException){throw e}catch(e:Exception){releaseTts();throw e}
        if(status!=TextToSpeech.SUCCESS){releaseTts();error("Speech engine unavailable")}
        val engine=tts?:error("Speech engine unavailable")
        engine.setAudioAttributes(attrs)
        // Malay read by an Indonesian voice is better than silence on a phone without a Malay one.
        val voiced=listOfNotNull(locale,INDONESIAN.takeIf{!now.localOnly&&locale.language=="ms"}).firstOrNull{engine.setLanguage(it)>=TextToSpeech.LANG_AVAILABLE}
            ?:error("Speech voice unavailable for "+locale.language)
        val voices=runCatching{engine.voices}.getOrNull().orEmpty()
        val best=bestListenVoice(voices.map{ListenVoice(it.name,it.locale,it.quality,it.isNetworkConnectionRequired,TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty())},
            voiced,runCatching{engine.voice?.name}.getOrNull())
        val chosen=best?.let{wanted->voices.first{it.name==wanted.name}}
        val set=chosen!=null&&engine.setVoice(chosen)==TextToSpeech.SUCCESS
        // What has to stay on this phone is never read by a voice that needs the network.
        if(now.localOnly)check(set){"Offline speech voice unavailable for "+locale.language}
        engine.setSpeechRate(if(now.localOnly)1f else ListenSpeed.of(app))
        val prefix="listen-$token-"
        val events=Channel<Pair<Char,Int>>(Channel.UNLIMITED)
        fun event(kind:Char,id:String?){if(id!=null&&id.startsWith(prefix))id.removePrefix(prefix).toIntOrNull()?.let{events.trySend(kind to it)}}
        engine.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
            override fun onStart(id:String?){
                if(id!=null&&id.startsWith(prefix))saying=id.removePrefix(prefix).toIntOrNull()?.let(now.pieces::getOrNull)
                    ?.let{said->my.aksara.nativeapp.feature.sara.SaraReading(said.text,if(now.localOnly)1f else ListenSpeed.of(app)).also{it.start()}}
                event('s',id)
            }
            override fun onRangeStart(id:String?,start:Int,end:Int,frame:Int){if(id!=null&&id.startsWith(prefix))saying?.word(start)}
            override fun onDone(id:String?){if(id!=null&&id.startsWith(prefix))saying=null;event('d',id)}
            @Deprecated("Deprecated in Java") override fun onError(id:String?)=event('e',id)
            override fun onError(id:String?,code:Int)=event('e',id)
        })
        var queued=piece
        fun queue(mode:Int=TextToSpeech.QUEUE_ADD){
            val next=now.pieces.getOrNull(queued)?:return
            check(engine.speak(next.text,mode,null,prefix+queued)!=TextToSpeech.ERROR){"Speech unavailable"}
            if(queued<now.pieces.lastIndex||!now.complete)engine.playSilentUtterance(next.pauseMs,TextToSpeech.QUEUE_ADD,"pause-$token-$queued")
            queued++
        }
        // The next sentence is already with the voice while one is read, so nothing is heard to load between them.
        queue(TextToSpeech.QUEUE_FLUSH);queue()
        var said=-1
        grown={events.trySend('m' to 0)}
        for((kind,index) in events)when(kind){
            's'->{piece=index;publish("playing");if(queued<=index+1)queue()}
            'm'->{
                if(queued<=piece+1)queue()
                if(now.complete&&said>=now.pieces.lastIndex)return false
            }
            'd'->{
                said=index
                if(index>=now.pieces.lastIndex){if(now.complete)return false else continue}
                if(stopAfterSentence()){engine.stop();piece=index+1;return true}
            }
            else->error("Speech playback failed")
        }
        return false
    }
    private companion object{val MALAY=Locale("ms","MY");val INDONESIAN=Locale("id","ID")}
}
