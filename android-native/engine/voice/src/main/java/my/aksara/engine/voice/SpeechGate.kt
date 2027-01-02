package my.aksara.engine.voice

import kotlin.math.log10
import kotlin.math.sqrt

/** How likely one window of microphone sound is to hold a human voice. Used by one thread at a time. */
interface SpeechProbability : AutoCloseable {
    /** [window] is [SpeechGate.WINDOW] samples of 16 kHz mono, -1 to 1. */
    fun of(window:FloatArray):Float
    fun reset()
    override fun close() {}
}

/** What was measured about one stretch of sound. It decides whether the sound may become a turn. */
data class SpeechEvidence(val voicedMs:Long,val spanMs:Long,val mean:Float,val peak:Float,val held:Boolean=false) {
    /** Measured on real room sounds and real Malay speech; see docs/VOICE_CHAT.md. */
    val isSpeech:Boolean get()=held||voicedMs>=MIN_VOICED_MS&&peak>=MIN_PEAK&&(voicedMs>=LONG_VOICED_MS||mean>=MIN_MEAN)
    companion object {
        const val MIN_VOICED_MS=160L
        const val LONG_VOICED_MS=640L
        const val MIN_PEAK=.9f
        const val MIN_MEAN=.72f
    }
}

internal sealed interface GateEvent {
    /** Speech may have begun. [pcm] starts shortly before it, so that the first syllable is not lost. */
    class Opened(val pcm:ByteArray):GateEvent
    class Sound(val pcm:ByteArray):GateEvent
    /** Enough voice to stop an answer that is being spoken. At most once for each stretch. */
    data object Certain:GateEvent
    class Ended(val evidence:SpeechEvidence):GateEvent
}

/**
 * The one place that decides when the user starts and stops speaking in Voice Chat.
 *
 * Nothing leaves the phone until several windows in a row sound like a voice, so a fan or a door neither opens a turn
 * nor reaches the recogniser. The end is a pause that grows a little for a person who pauses while speaking.
 * Used by the capture thread only.
 */
internal class SpeechGate(private val voice:SpeechProbability,private val echo:EchoGuard=EchoGuard()) {
    private val window=FloatArray(WINDOW)
    private var pcm=ByteArray(WINDOW_BYTES)
    private var filled=0
    private val before=ArrayDeque<ByteArray>()
    private var run=0
    private var runVoiced=0
    private var open=false
    private var certain=false
    private var quiet=0
    private var longestPause=0
    private var windows=0
    private var voiced=0
    private var sum=0f
    private var peak=0f
    private var tailSum=0f
    private var onsetSum=0f
    private var onsetPeak=0f
    var probability=0f;private set
    /** Level of the room between words, in dBFS. */
    var noiseFloorDb=-60f;private set
    val isOpen:Boolean get()=open

    fun accept(bytes:ByteArray,count:Int,nowMs:Long):List<GateEvent> {
        var events:MutableList<GateEvent>?=null
        var at=0
        val length=count-count%2
        while(at<length){
            val take=minOf(WINDOW_BYTES-filled,length-at)
            System.arraycopy(bytes,at,pcm,filled,take)
            filled+=take;at+=take
            if(filled==WINDOW_BYTES){
                filled=0
                val full=pcm
                pcm=ByteArray(WINDOW_BYTES)
                step(full,nowMs)?.let{(events?:mutableListOf<GateEvent>().also{events=it})+=it}
            }
        }
        return events?:emptyList()
    }

    /** The microphone, the route or the session changed: what was heard before says nothing about what follows. */
    fun reset(){
        voice.reset()
        filled=0;before.clear();probability=0f
        close()
    }

    private fun close(){
        open=false;certain=false;run=0;runVoiced=0;quiet=0;longestPause=0;windows=0;voiced=0
        sum=0f;peak=0f;tailSum=0f;onsetSum=0f;onsetPeak=0f
    }

    private fun step(raw:ByteArray,nowMs:Long):List<GateEvent>? {
        var power=0.0
        for(i in 0 until WINDOW){
            val value=((raw[i*2+1].toInt() shl 8) or (raw[i*2].toInt() and 255)).toShort()/32768f
            window[i]=value;power+=value*value
        }
        val rms=sqrt(power/WINDOW).toFloat()
        val heard=voice.of(window)
        // Our own answer coming back through the microphone is a voice too, but not the user's.
        val p=if(echo.masks(rms,nowMs))0f else heard
        probability=p
        if(p<SILENT){
            val db=20*log10(maxOf(rms,1e-4f))
            noiseFloorDb+=(db-noiseFloorDb)*(if(db<noiseFloorDb).2f else .03f)
        }
        return if(open)inside(raw,p) else outside(raw,p)
    }

    private fun outside(raw:ByteArray,p:Float):List<GateEvent>? {
        before.addLast(raw)
        while(before.size>PRE_ROLL+run+1)before.removeFirst()
        if(p>=ON){run++;runVoiced++;onsetSum+=p;onsetPeak=maxOf(onsetPeak,p)}
        else if(run>0){run-=2;if(run<=0){run=0;runVoiced=0;onsetSum=0f;onsetPeak=0f}}
        if(run<ONSET)return null
        open=true
        windows=runVoiced;voiced=runVoiced;sum=onsetSum;peak=onsetPeak;tailSum=0f;quiet=0;longestPause=0
        val joined=ByteArray(before.size*WINDOW_BYTES)
        before.forEachIndexed{i,chunk->chunk.copyInto(joined,i*WINDOW_BYTES)}
        before.clear()
        return listOf(GateEvent.Opened(joined))
    }

    private fun inside(raw:ByteArray,p:Float):List<GateEvent> {
        val events=ArrayList<GateEvent>(3)
        events+=GateEvent.Sound(raw)
        windows++;sum+=p;peak=maxOf(peak,p)
        if(p>=ON)voiced++
        if(p<OFF){quiet++;tailSum+=p}
        else {longestPause=maxOf(longestPause,quiet);quiet=0;tailSum=0f}
        val evidence=evidence()
        if(!certain&&evidence.voicedMs>=CERTAIN_MS&&evidence.mean>=SpeechEvidence.MIN_MEAN){certain=true;events+=GateEvent.Certain}
        val pause=(longestPause*3/2).coerceIn(END_WINDOWS,LONGEST_END_WINDOWS)
        if(quiet>=pause||windows>=LONGEST_TURN_WINDOWS){
            events+=GateEvent.Ended(evidence)
            close()
        }
        return events
    }

    private fun evidence():SpeechEvidence {
        val spoken=(windows-quiet).coerceAtLeast(1)
        return SpeechEvidence(voiced*WINDOW_MS,spoken*WINDOW_MS,((sum-tailSum)/spoken).coerceIn(0f,1f),peak)
    }

    companion object {
        const val WINDOW=512
        const val WINDOW_BYTES=WINDOW*2
        const val WINDOW_MS=32L
        const val ON=.6f
        const val OFF=.35f
        private const val SILENT=.2f
        /** 128 ms of voice opens the gate. */
        const val ONSET=4
        private const val PRE_ROLL=10
        /** 512 ms, and up to 800 ms for someone who pauses between words. */
        const val END_WINDOWS=16
        const val LONGEST_END_WINDOWS=25
        const val CERTAIN_MS=256L
        /** One minute without a pause is handed over in parts. */
        private const val LONGEST_TURN_WINDOWS=1_875
    }
}

/**
 * Tells the user's voice from Aksara's own answer heard by the microphone. It learns how loud that answer arrives on
 * this route (almost silent with a headset or a good echo canceller) and lets through what is clearly louder.
 */
internal class EchoGuard {
    private val played=ArrayDeque<Pair<Long,Float>>()
    private var coupling=START
    @Synchronized fun played(level:Float,atMs:Long){
        played.addLast(atMs to level)
        while(played.size>MAX)played.removeFirst()
    }
    /** Aksara was audible a moment ago. */
    @Synchronized fun recent(nowMs:Long)=played.any{nowMs-it.first<=TAIL_MS&&it.second>=AUDIBLE}
    /** Another route has another echo. */
    @Synchronized fun forget(){played.clear();coupling=START}
    @Synchronized fun masks(microphone:Float,nowMs:Long):Boolean {
        while(played.isNotEmpty()&&nowMs-played.first().first>TAIL_MS)played.removeFirst()
        val loudest=played.maxOfOrNull{it.second}?:0f
        if(loudest<AUDIBLE)return false
        val ratio=microphone/loudest
        if(ratio>coupling*CLEARLY_LOUDER)return false
        coupling=(coupling+(ratio-coupling)*(if(ratio>coupling).1f else .05f)).coerceAtLeast(LEAST)
        return true
    }
    private companion object {
        const val START=.2f
        const val LEAST=.004f
        const val CLEARLY_LOUDER=2f
        const val AUDIBLE=.003f
        /** Written sound waits in the track and on a Bluetooth link before it is heard. */
        const val TAIL_MS=900L
        const val MAX=96
    }
}
