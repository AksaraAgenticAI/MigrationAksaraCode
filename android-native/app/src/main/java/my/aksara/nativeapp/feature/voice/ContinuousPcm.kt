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
 * The one microphone capture of an Android speech session. It stays open until the
 * user ends the session; recognition sessions come and go on top of it.
 */
internal class PcmCapture{
    val ring=PcmRing(SpeechReplay.SAMPLE_RATE*2*12)
    @Volatile private var running=false
    private var record:AudioRecord?=null
    private var thread:Thread?=null
    private val sinks=mutableListOf<Sink>()

    @SuppressLint("MissingPermission") // AksaraSpeechInput checks RECORD_AUDIO first.
    fun start(onLevel:(Float)->Unit,onFailure:()->Unit):Boolean{
        val minimum=AudioRecord.getMinBufferSize(SpeechReplay.SAMPLE_RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        if(minimum<=0)return false
        val rec=runCatching{
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,SpeechReplay.SAMPLE_RATE,AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,maxOf(minimum*4,SpeechReplay.SAMPLE_RATE/2*2))
        }.getOrNull()?:return false
        if(rec.state!=AudioRecord.STATE_INITIALIZED){rec.release();return false}
        if(runCatching{rec.startRecording()}.isFailure||rec.recordingState!=AudioRecord.RECORDSTATE_RECORDING){
            runCatching{rec.release()};return false
        }
        record=rec;running=true
        thread=Thread({
            val buffer=ByteArray(SpeechReplay.BYTES_PER_MS*40)
            try{
                while(running){
                    val n=rec.read(buffer,0,buffer.size)
                    if(n>0){ring.append(buffer,n);onLevel(SpeechReplay.rms(buffer,n))}
                    else if(n<0){if(running)onFailure();break}
                }
            }finally{ring.close()}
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

    fun stop(){
        running=false
        synchronized(sinks){sinks.toList()}.forEach{it.abort()}
        ring.close()
        val rec=record;record=null
        if(rec!=null){
            runCatching{rec.stop()}
            // read() blocks until the thread notices; join before release.
            runCatching{thread?.join(500)}
            runCatching{rec.release()}
        }
        thread=null
    }
}
