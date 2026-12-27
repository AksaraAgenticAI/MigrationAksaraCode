package my.aksara.nativeapp.feature.voice

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Brings a quiet voice up to the level the built-in recogniser and its voice detector were trained on. A phone held
 * away from the mouth records speech ten to thirty times quieter than that: the detector then misses the start of
 * sentences and the recogniser guesses words. Loud speech is left alone and steady room noise is never raised to speech.
 */
internal class SpeechGain {
    private var peak=0f
    private var floor=-1f
    private var gain=1f
    fun apply(samples:FloatArray,count:Int){
        if(count<=0)return
        var top=0f;var power=0f
        for(i in 0 until count){val s=samples[i];top=maxOf(top,abs(s));power+=s*s}
        val rms=sqrt(power/count)
        floor=if(floor<0f)rms else minOf(rms,floor*FLOOR_RISE)
        peak=if(top>peak)top else peak*PEAK_DECAY
        val wanted=(TARGET/maxOf(peak,1e-6f)).coerceIn(1f,LIMIT)
            .coerceAtMost(maxOf(1f,NOISE_CEILING/maxOf(floor,1e-7f)))
        // Down at once, so a sudden loud word never clips; up gently, so the level does not pump.
        gain=if(wanted<gain)wanted else gain+(wanted-gain)*RISE
        if(gain<=1f)return
        for(i in 0 until count)samples[i]=(samples[i]*gain).coerceIn(-1f,1f)
    }
    private companion object{
        const val TARGET=.5f
        const val LIMIT=24f
        const val NOISE_CEILING=.01f
        const val PEAK_DECAY=.9985f
        const val FLOOR_RISE=1.004f
        const val RISE=.15f
    }
}

/** How long somebody has audibly been speaking, judged from the level alone (0 is -60 dBFS, 1 is -10 dBFS). */
internal class SpeechPresence {
    private var floor=-1f
    @Volatile var voicedMs=0L;private set
    fun add(level:Float,ms:Long){
        floor=when{
            floor<0f->minOf(level,START_FLOOR)
            level<floor->level
            else->floor+RISE_PER_MS*ms
        }
        if(level>AUDIBLE&&level>floor+ABOVE_ROOM)voicedMs+=ms
    }
    private companion object{
        const val START_FLOOR=.3f
        const val AUDIBLE=.1f
        /** 8 dB over the room. */
        const val ABOVE_ROOM=.16f
        const val RISE_PER_MS=.00004f
    }
}

/** When a recogniser that keeps quiet is replaced, and when its last words are no longer waited for. */
internal object SpeechPatience {
    const val WATCH_MS=400L
    /** Speech was heard for this long and not one word came back. */
    fun mute(voicedMs:Long,ranMs:Long)=voicedMs>=2_500L&&ranMs>=3_500L
    /** Words came, then none for this much further speech. A service that writes sentence by sentence pauses for less. */
    fun stalled(voicedMs:Long,sinceTextMs:Long)=voicedMs>=8_000L&&sinceTextMs>=10_000L
    /** Something was said, so "no speech" would be wrong. */
    fun spoken(voicedMs:Long)=voicedMs>=300L
    /** After Done: keep waiting only while words still arrive. */
    fun settled(sinceDoneMs:Long,sinceTextMs:Long)=sinceDoneMs>=6_000L||sinceDoneMs>=1_800L&&sinceTextMs>=1_500L
}
