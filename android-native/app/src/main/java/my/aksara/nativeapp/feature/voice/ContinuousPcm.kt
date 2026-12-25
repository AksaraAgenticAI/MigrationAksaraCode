package my.aksara.nativeapp.feature.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * Append-only PCM history. Readers keep an absolute byte cursor, so a reader that
 * is attached later can replay audio captured before it existed, and a slow reader
 * skips forward instead of stalling capture.
 */
internal class PcmRing(private val capacity:Int){
    private val data=ByteArray(capacity)
    private var total=0L
    private var closed=false
    private val lock=Object()
    val written:Long get()=synchronized(lock){total}
    fun append(src:ByteArray,length:Int){
        synchronized(lock){
            var offset=0
            var remaining=length
            // A chunk larger than the ring only keeps its newest bytes.
            if(remaining>capacity){offset=remaining-capacity;total+=offset;remaining=capacity}
            while(remaining>0){
                val at=(total%capacity).toInt()
                val n=minOf(remaining,capacity-at)
                System.arraycopy(src,offset,data,at,n)
                total+=n;offset+=n;remaining-=n
            }
            lock.notifyAll()
        }
    }
    fun close(){synchronized(lock){closed=true;lock.notifyAll()}}
    /** Oldest cursor still held. */
    fun oldest():Long=synchronized(lock){maxOf(0L,total-capacity)}
    /**
     * Copies available bytes at [cursor] into [dst]. Returns the new cursor, or -1 at
     * end of stream. Blocks until audio exists, the ring closes or [stopAt] is reached.
     * A cursor that fell behind the ring is moved to the oldest byte still held.
     */
    fun read(cursor:Long,dst:ByteArray,stopAt:()->Long):Pair<Long,Int>{
        synchronized(lock){
            var at=cursor
            while(true){
                val limit=minOf(total,stopAt())
                if(at<total-capacity)at=total-capacity
                if(limit>at){
                    val n=minOf(dst.size.toLong(),limit-at,(capacity-(at%capacity).toInt()).toLong()).toInt()
                    System.arraycopy(data,(at%capacity).toInt(),dst,0,n)
                    return Pair(at+n,n)
                }
                if(closed||stopAt()<=at)return Pair(at,-1)
                lock.wait(250)
            }
        }
    }
    fun wake(){synchronized(lock){lock.notifyAll()}}
}

/** Pure arithmetic for the recogniser hand-over; kept separate so it can be unit-tested. */
internal object SpeechReplay{
    const val SAMPLE_RATE=16_000
    const val BYTES_PER_MS=SAMPLE_RATE*2/1000
    /**
     * Where the next recognition session starts. Audio after the previous session's
     * last end-of-speech is replayed; if none was reported, a short lead-in is used.
     */
    fun resumeCursor(written:Long,oldest:Long,lastSpeechEnd:Long?,leadInMs:Int=1_200):Long{
        val base=lastSpeechEnd?:(written-leadInMs.toLong()*BYTES_PER_MS)
        // Keep sample alignment.
        return maxOf(oldest,minOf(written,base)) and 1L.inv()
    }
    /** True when every sample is exactly zero, which a live microphone never produces. */
    fun isDigitalSilence(buffer:ByteArray,length:Int):Boolean{
        for(i in 0 until length)if(buffer[i].toInt()!=0)return false
        return length>0
    }
    fun rms(buffer:ByteArray,length:Int):Float{
        var sum=0.0;var n=0;var i=0
        while(i+1<length){
            val s=((buffer[i+1].toInt() shl 8) or (buffer[i].toInt() and 0xff)).toShort().toInt()
            sum+=s.toDouble()*s;n++;i+=2
        }
        if(n==0)return 0f
        val dbfs=20*log10(maxOf(sqrt(sum/n),1.0)/32768.0)
        // 0 at roughly -60 dBFS, 1 at -10 dBFS.
        return (((dbfs+60)/50).toFloat()).coerceIn(0f,1f)
    }
}

/**
 * The one microphone capture shared by every speech engine. It stays open until the user ends
 * the session. Capture sources are tried in order: if Android silences one (exact zeros), the
 * next is opened and the ring continues, and only when every source is silenced is the
 * failure reported, with a message that names the real cause instead of "no speech".
 */
internal class PcmCapture(bufferSeconds:Int=30){
    val ring=PcmRing(SpeechReplay.SAMPLE_RATE*2*bufferSeconds.coerceIn(1,60))
    @Volatile private var running=false
    @Volatile var source="none";private set
    @Volatile var silenced=false;private set
    private var thread:Thread?=null
    private val sinks=mutableListOf<Sink>()
    @Volatile private var levelListener:(Float)->Unit={}
    @Volatile private var failureListener:(String)->Unit={}
    private val presence=SpeechPresence()
    val isRunning:Boolean get()=running
    /** Audible speech captured so far, whether or not a recogniser understood it. */
    val voicedMs:Long get()=presence.voicedMs

    /** Hands the live capture to another engine session without closing the microphone or losing buffered audio. */
    fun rebind(onLevel:(Float)->Unit,onFailure:(String)->Unit){levelListener=onLevel;failureListener=onFailure}

    @SuppressLint("MissingPermission") // Callers check RECORD_AUDIO first.
    private fun open(audioSource:Int):AudioRecord?{
        val minimum=AudioRecord.getMinBufferSize(SpeechReplay.SAMPLE_RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        if(minimum<=0)return null
        val rec=runCatching{
            AudioRecord(audioSource,SpeechReplay.SAMPLE_RATE,AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,maxOf(minimum*4,SpeechReplay.SAMPLE_RATE))
        }.getOrNull()?:return null
        if(rec.state!=AudioRecord.STATE_INITIALIZED){rec.release();return null}
        if(runCatching{rec.startRecording()}.isFailure||rec.recordingState!=AudioRecord.RECORDSTATE_RECORDING){
            runCatching{rec.release()};return null
        }
        return rec
    }

    fun start(onLevel:(Float)->Unit,onFailure:(String)->Unit):Boolean{
        val order=listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION to "voice_recognition",MediaRecorder.AudioSource.MIC to "mic")
        var index=0
        var rec:AudioRecord?=null
        // A microphone that was closed a moment ago can take a few frames to come free.
        for(attempt in 0 until OPEN_ATTEMPTS){
            if(attempt>0)Thread.sleep(OPEN_RETRY_MS)
            index=0
            while(index<order.size&&rec==null){rec=open(order[index].first);if(rec==null)index++}
            if(rec!=null)break
        }
        if(rec==null)return false
        levelListener=onLevel;failureListener=onFailure
        source=order[index].second;running=true
        var current:AudioRecord=rec
        thread=Thread({
            val buffer=ByteArray(SpeechReplay.BYTES_PER_MS*40)
            var zeroMs=0
            var reportedSilence=false
            try{
                while(running){
                    val n=current.read(buffer,0,buffer.size)
                    if(n<0){if(running)failureListener("Microphone stopped");break}
                    if(n==0)continue
                    ring.append(buffer,n)
                    val level=SpeechReplay.rms(buffer,n)
                    presence.add(level,(n/SpeechReplay.BYTES_PER_MS).toLong());levelListener(level)
                    if(SpeechReplay.isDigitalSilence(buffer,n))zeroMs+=n/SpeechReplay.BYTES_PER_MS else zeroMs=0
                    if(zeroMs>=SILENCE_SWITCH_MS){
                        zeroMs=0
                        // A silenced capture delivers exact zeros. Try the next source with the same ring.
                        var next=index+1;var opened:AudioRecord?=null
                        while(next<order.size&&opened==null){opened=open(order[next].first);if(opened==null)next++}
                        if(opened!=null){
                            runCatching{current.stop()};runCatching{current.release()}
                            current=opened;index=next;source=order[index].second
                            my.aksara.nativeapp.core.network.RuntimeTelemetry.speechCapture(source)
                            my.aksara.nativeapp.core.network.RuntimeTelemetry.speechNote("capture was silenced by Android; switched to "+source)
                        }else if(!reportedSilence){
                            reportedSilence=true;silenced=true
                            failureListener("Microphone input is silenced by Android (privacy toggle or another app is using it)")
                        }
                    }
                }
            }finally{
                runCatching{current.stop()};runCatching{current.release()}
                ring.close()
            }
        },"aksara-speech-capture").also{it.isDaemon=true;it.start()}
        return true
    }

    /** Streams ring audio from [from] into [pipe] until [Sink.end] or [Sink.abort]. */
    fun attach(pipe:ParcelFileDescriptor,from:Long):Sink{
        val sink=Sink(pipe,from)
        synchronized(sinks){sinks+=sink}
        sink.thread=Thread({sink.run(ring)},"aksara-speech-pipe").also{it.isDaemon=true;it.start()}
        return sink
    }

    inner class Sink internal constructor(private val pipe:ParcelFileDescriptor,from:Long){
        @Volatile private var cursor=from
        @Volatile private var endAt=Long.MAX_VALUE
        @Volatile private var aborted=false
        internal var thread:Thread?=null
        val position:Long get()=cursor
        /** Flushes everything captured so far, then closes the pipe so the service sees end-of-audio. */
        fun end(){endAt=ring.written;ring.wake()}
        fun abort(){aborted=true;endAt=0;ring.wake();runCatching{pipe.close()}}
        internal fun run(source:PcmRing){
            val out=ParcelFileDescriptor.AutoCloseOutputStream(pipe)
            val buffer=ByteArray(SpeechReplay.BYTES_PER_MS*40)
            try{
                while(!aborted){
                    val(next,n)=source.read(cursor,buffer){endAt}
                    if(n<0)break
                    out.write(buffer,0,n);cursor=next
                }
            }catch(_:Exception){
                // The recogniser closed its end; the session driver will notice via callbacks.
            }finally{
                runCatching{out.close()}
                synchronized(sinks){sinks-=this}
            }
        }
    }

    /** Closes the microphone. What it recorded stays readable, by a sink that is flushing or by another engine. */
    fun closeMicrophone(){
        running=false
        // The capture thread owns the AudioRecord; each read returns within one 40 ms frame.
        runCatching{thread?.join(1_000)}
        ring.close()
        thread=null
    }

    fun stop(){
        running=false
        synchronized(sinks){sinks.toList()}.forEach{it.abort()}
        closeMicrophone()
    }
    private companion object{
        const val SILENCE_SWITCH_MS=1_500
        const val OPEN_ATTEMPTS=3
        const val OPEN_RETRY_MS=60L
    }
}
