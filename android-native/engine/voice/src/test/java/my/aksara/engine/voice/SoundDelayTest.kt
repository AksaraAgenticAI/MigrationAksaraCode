package my.aksara.engine.voice

import org.junit.Assert.*
import org.junit.Test

class SoundDelayTest {
    private val rate = 24000
    /** A loudspeaker that counts at once and is heard [late] ms afterwards; polled sixty times a second. */
    private fun play(delay: SoundDelay, late: Int, from: Long, ms: Int, speed: Float = 1f, start: Long = 0, check: (Long, Long) -> Unit = { _, _ -> }) {
        for (t in 0..ms step 16) { val head = start + (t * rate * speed / 1000).toLong()
            if (t % 256 == 0 && t > late && delay.moves(head)) delay.measured(head, start + ((t - late - 40) * rate * speed / 1000).toLong().coerceAtLeast(0), 40f, speed)
            check(t.toLong(), delay.heard(head, from + t)) }
    }
    @Test fun `over bluetooth the mouth waits for the sound, also at another speed`() {
        for (speed in listOf(1f, 2f)) { val delay = SoundDelay(rate)
            play(delay, 220, 5_000, 4_000, speed) { t, heard -> if (t > 1_000) assertEquals("at $t", (t - 220f) * rate * speed / 1000, heard.toFloat(), 480f * speed) }
            assertEquals(220f, delay.ms, 5f) }
    }
    @Test fun `what was on its way is still heard after the count stops`() {
        val delay = SoundDelay(rate); play(delay, 300, 0, 2_000); val end = 2_000L * rate / 1000
        assertEquals(end - 150f * rate / 1000, delay.heard(end, 2_150).toFloat(), 500f); assertEquals(end, delay.heard(end, 2_400))
    }
    @Test fun `without a measurement nothing waits and a wrong one is not believed`() {
        val delay = SoundDelay(rate); delay.heard(0, 0)
        delay.measured(1_000, 90_000, 20f); delay.measured(900_000, 10, 20f); delay.measured(1_000, 900, -5f)
        assertEquals(0f, delay.ms, 0f); assertEquals(2_400, delay.heard(2_400, 100))
    }
    @Test fun `a flush starts again from zero and keeps what is known of the way`() {
        val delay = SoundDelay(rate); play(delay, 220, 0, 2_000); assertEquals(0, delay.heard(0, 2_100)); assertEquals(220f, delay.ms, 5f)
        assertTrue(delay.heard(4_800, 2_300) < 4_800)
    }
    @Test fun `the mouth is that of an earlier sound when it is heard late`() {
        val loud = ByteArray(24_000) { if (it % 2 == 1 && it / 2 % 200 < 20) 40 else 0 }; val lips = VoiceLips(rate); val out = FloatArray(5)
        lips.push(loud, 0, loud.size, 0, 48_000); lips.push(ByteArray(24_000), 0, 24_000, 0, 48_000)
        assertEquals(0f, lips.read(14_400, out), 0f); assertTrue(lips.read(14_400, out, 7_200) > 0f)
    }
}
