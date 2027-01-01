package my.aksara.engine.voice

import android.media.AudioTimestamp
import android.media.AudioTrack

/**
 * A loudspeaker counts a sound as played when it takes it, and Bluetooth is heard a good while later. This keeps when each
 * count was seen, so that it can tell which frame reaches the ear now. A pause or a gap is heard late as well.
 */
class SoundDelay(private val rate: Int) {
    /** How long after it was counted a sound is heard. */
    var ms = 0f; private set
    private val at = LongArray(256); private val heads = LongArray(256); private var count = 0L; private var known = false

    /** Frame [position] was heard [agoMs] ago while the loudspeaker now counts [head], at [speed] times the ordinary pace. */
    fun measured(head: Long, position: Long, agoMs: Float, speed: Float = 1f) {
        val late = (head - position) * 1000f / (rate * speed.coerceAtLeast(.1f)) - agoMs
        // Anything else is a count from before a flush or a gap, not the way of a sound.
        if (agoMs !in 0f..1000f || late !in 0f..LONGEST) return
        ms = if (known) ms + (late - ms) * .4f else late
        known = true
    }
    /** Whether the count has moved since it was last seen. */
    fun moves(head: Long) = count > 0 && head > heads[last()]
    /** The frame that is heard at [nowMs], when the loudspeaker counts [head]. */
    fun heard(head: Long, nowMs: Long): Long {
        if (count > 0 && head < heads[last()]) count = 0
        if (count == 0L || nowMs > at[last()]) { val i = (count++ % at.size).toInt(); at[i] = nowMs; heads[i] = head }
        val then = nowMs - ms; var after = last()
        for (back in 1 until minOf(count, at.size.toLong())) {
            val i = ((count - 1 - back) % at.size).toInt()
            if (at[i] <= then) return heads[i] + ((heads[after] - heads[i]) * ((then - at[i]) / (at[after] - at[i])).coerceIn(0f, 1f)).toLong()
            after = i
        }
        return heads[after]
    }
    private fun last() = ((count - 1) % at.size).toInt()
    private companion object { const val LONGEST = 1000f }
}

/** The mouth for a voice at the moment in which it is heard, on the phone's own loudspeaker and over Bluetooth. */
class HeardLips(private val rate: Int) {
    private val lips = VoiceLips(rate); private val delay = SoundDelay(rate); private val stamp = AudioTimestamp(); private var asked = 0L

    fun push(track: AudioTrack, bytes: ByteArray, offset: Int, count: Int) =
        lips.push(bytes, offset, count, runCatching { head(track) }.getOrDefault(0L), track.bufferSizeInFrames)

    /** Any thread; zeros when nothing plays. */
    @Synchronized fun read(track: AudioTrack?, out: FloatArray, speed: Float = 1f): Float {
        val head = runCatching { track?.let(::head) }.getOrNull() ?: run { out.fill(0f, 0, 5); return 0f }
        val now = System.nanoTime()
        if (now - asked > 250_000_000L && delay.moves(head) && runCatching { track!!.getTimestamp(stamp) }.getOrDefault(false)) {
            asked = now; delay.measured(head, stamp.framePosition and 0xFFFFFFFFL, (now - stamp.nanoTime) / 1e6f, speed)
        }
        return lips.read(head, out, head - delay.heard(head, now / 1_000_000L))
    }
    private fun head(track: AudioTrack) = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
}
