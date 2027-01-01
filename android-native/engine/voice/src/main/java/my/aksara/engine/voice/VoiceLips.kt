package my.aksara.engine.voice

import kotlin.math.*

/**
 * The shape of a mouth from the sound that is played, for a character on screen: how much a, i, u, e and o it is. It is
 * measured on the phone from the PCM that already goes to the loudspeaker; nothing is sent, kept or recognised.
 */
class VoiceLips(private val rate: Int = 24000, capacitySeconds: Float = 4f) {
    private val hop = rate / 50
    private val size = (capacitySeconds * 50).toInt()
    private val shapes = FloatArray(size * 5); private val marks = LongArray(size) { -1 }
    private var written = 0L; private var lastHead = 0L; private var filled = 0
    private val frame = FloatArray(hop); private var loud = .05f

    /** PCM16 mono that was handed to the loudspeaker, which has played [head] frames so far and holds at most [held]. */
    @Synchronized fun push(bytes: ByteArray, offset: Int, count: Int, head: Long, held: Int) {
        // After a flush the loudspeaker counts from zero again.
        if (head < lastHead || written < head) { written = head; filled = 0; marks.fill(-1) }
        lastHead = head
        if (written - head > held + count) written = head + held
        for (i in 0 until count / 2) {
            val o = offset + i * 2
            frame[filled++] = ((bytes[o + 1].toInt() shl 8) or (bytes[o].toInt() and 255)).toShort() / 32768f
            written++
            if (filled == hop) { filled = 0; val n = written / hop; val slot = (n % size).toInt(); measure(slot * 5); marks[slot] = n }
        }
    }
    /** Writes the mouth [behind] frames before [head], which the loudspeaker counts as played, and answers how open it is, 0 to 1. */
    @Synchronized fun read(head: Long, out: FloatArray, behind: Long = 0): Float {
        if (head < lastHead) { written = head; filled = 0; marks.fill(-1) }
        lastHead = head
        val n = (head - behind).coerceAtLeast(0) / hop + 1; val slot = (n % size).toInt()
        if (marks[slot] != n) { out.fill(0f, 0, 5); return 0f }
        var open = 0f; for (i in 0..4) { out[i] = shapes[slot * 5 + i]; open += out[i] }
        return open.coerceAtMost(1f)
    }

    private fun measure(at: Int) {
        var power = 0f; for (x in frame) power += x * x; val level = sqrt(power / hop)
        // Loudness is judged against this voice's own, which is followed slowly.
        loud = if (level > loud) loud + (level - loud) * .2f else max(.02f, loud * .998f)
        val open = ((level / loud - .12f) / .75f).coerceIn(0f, 1f)
        if (level < .006f || open == 0f) { for (i in 0..4) shapes[at + i] = 0f; return }
        val (first, second) = formants(frame, rate)
        var sum = 0f
        for (i in 0..4) { val a = ln(first / F1[i]) / .28f; val b = ln(second / F2[i]) / .30f; val w = exp(-(a * a + b * b) / 2) + 1e-5f; shapes[at + i] = w; sum += w }
        for (i in 0..4) shapes[at + i] *= open / sum
    }

    companion object {
        /** The two lowest resonances of a, i, u, e and o in an adult voice, in hertz. */
        private val F1 = floatArrayOf(800f, 320f, 360f, 520f, 520f); private val F2 = floatArrayOf(1400f, 2500f, 900f, 2050f, 950f)

        /** Linear prediction at about 8 kHz, and the two lowest peaks of its spectrum. */
        internal fun formants(sound: FloatArray, rate: Int): Pair<Float, Float> {
            val step = max(1, rate / 8000); val n = sound.size / step; val r = rate / step
            val x = FloatArray(n); var before = 0f
            for (i in 0 until n) { var s = 0f; for (k in 0 until step) s += sound[i * step + k]; s /= step
                x[i] = (s - .94f * before) * (.54f - .46f * cos(2 * PI.toFloat() * i / (n - 1))); before = s }
            val order = 10; val c = DoubleArray(order + 1) { l -> var s = 0.0; for (i in l until n) s += (x[i] * x[i - l]).toDouble(); s }
            if (c[0] < 1e-9) return 500f to 1500f
            c[0] *= 1.001
            var a = DoubleArray(order + 1); a[0] = 1.0; var error = c[0]
            for (i in 1..order) {
                var s = c[i]; for (j in 1 until i) s += a[j] * c[i - j]
                val k = -s / error; val b = a.clone(); for (j in 1 until i) b[j] = a[j] + k * a[i - j]; b[i] = k; a = b; error *= 1 - k * k
            }
            val bins = 96; val width = 3600f / bins
            val p = DoubleArray(bins) { b -> val w = 2 * PI * (b + 1) * width / r; var re = 0.0; var im = 0.0; for (j in 0..order) { re += a[j] * cos(w * j); im -= a[j] * sin(w * j) }; 1 / (re * re + im * im) }
            val peaks = (1 until bins - 1).filter { p[it] >= p[it - 1] && p[it] > p[it + 1] }
            val low = peaks.firstOrNull { (it + 1) * width in 200f..1100f }; val first = if (low == null) 500f else (low + 1) * width
            // The second is the one that stands out most from the valley before it: a slight bump is not a resonance.
            val second = peaks.filter { (it + 1) * width in max(700f, first + 180)..2900f }.maxByOrNull { i -> var valley = p[i]; for (k in (low ?: 0)..i) valley = min(valley, p[k]); p[i] / valley }
            return first to (second?.let { (it + 1) * width } ?: if (first < 420) 850f else 1500f)
        }
    }
}
