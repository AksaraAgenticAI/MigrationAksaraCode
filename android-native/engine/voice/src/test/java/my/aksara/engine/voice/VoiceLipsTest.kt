package my.aksara.engine.voice

import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class VoiceLipsTest {
    private val vowels = listOf(800f to 1350f, 310f to 2450f, 350f to 850f, 500f to 2050f, 500f to 900f)
    /** A voice of [pitch] hertz through two resonances. */
    private fun say(f1: Float, f2: Float, pitch: Float, seconds: Float = .5f): ByteArray {
        val n = (24000 * seconds).toInt(); val x = DoubleArray(n); var phase = 0.0
        for (i in 0 until n) { phase += pitch / 24000; if (phase >= 1) { phase -= 1; x[i] = 1.0 } }
        for ((f, width) in listOf(f1 to 80f, f2 to 110f, 3100f to 200f)) { val r = exp(-PI * width / 24000); val b = 2 * r * cos(2 * PI * f / 24000); var p = 0.0; var q = 0.0
            for (i in 0 until n) { val y = x[i] + b * p - r * r * q; q = p; p = y; x[i] = y } }
        val top = x.maxOf { abs(it) }
        return ByteArray(n * 2) { val s = (x[it / 2] / top * 12000).toInt(); if (it % 2 == 0) s.toByte() else (s shr 8).toByte() }
    }
    @Test fun `each vowel gives its own mouth, in a low and a high voice`() {
        for (pitch in listOf(120f, 210f)) vowels.forEachIndexed { i, (a, b) ->
            val lips = VoiceLips(); val pcm = say(a, b, pitch); val out = FloatArray(5); val sum = FloatArray(5)
            lips.push(pcm, 0, pcm.size, 0, 48000)
            for (at in 4800L until 11000L step 480) { lips.read(at, out); for (k in 0..4) sum[k] += out[k] }
            assertEquals("vowel $i at $pitch: ${sum.toList()}", i, sum.indices.maxBy { sum[it] })
        }
    }
    @Test fun `the mouth is that of the sound being heard and is shut in silence`() {
        val lips = VoiceLips(); val out = FloatArray(5); val a = say(800f, 1350f, 150f); val quiet = ByteArray(24000)
        lips.push(a, 0, a.size, 0, 48000); lips.push(quiet, 0, quiet.size, 0, 48000)
        assertTrue(lips.read(6000, out) > .5f); assertEquals(0f, lips.read(18000, out), 0f); assertEquals(0f, lips.read(90000, out), 0f)
    }
    @Test fun `an interrupted voice leaves nothing behind`() {
        val lips = VoiceLips(); val out = FloatArray(5); val a = say(800f, 1350f, 150f, 1f)
        lips.push(a, 0, a.size, 0, 48000); assertTrue(lips.read(9000, out) > 0)
        assertEquals(0f, lips.read(0, out), 0f)
        lips.push(a, 0, a.size, 0, 48000); assertTrue(lips.read(9000, out) > 0)
    }
}
