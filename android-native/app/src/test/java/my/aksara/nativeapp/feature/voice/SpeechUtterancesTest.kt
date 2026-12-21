package my.aksara.nativeapp.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Generated, non-private PCM: every 320-sample window holds one constant marker value, so the test can see exactly
 * which windows reached the decoder for each utterance. The VAD verdict per window is scripted.
 */
class SpeechUtterancesTest {
    private class ScriptedDecoder(private val activity: List<Int>) : UtteranceDecoder {
        var window = 0
        val fed = mutableListOf<Float>()
        var finished = 0
        var resets = 0
        override fun voiceActivity(samples: FloatArray, count: Int) = activity.getOrElse(window++) { 0 }
        override fun feed(samples: FloatArray, count: Int) { for (i in 0 until count) fed += samples[i] }
        override fun finish() { finished++ }
        override fun text() = fed.distinct().filter { it != 0f }.joinToString(" ") { "w${it.toInt()}" }
        override fun resetUtterance() { resets++; fed.clear() }
    }

    private fun window(marker: Int) = FloatArray(320) { marker.toFloat() }

    @Test fun preRollKeepsTheAudioJustBeforeSpeechWasDetected() {
        // Windows 1..3 are quiet, window 4 is the first one the VAD flags as speech.
        val decoder = ScriptedDecoder(listOf(0, 0, 0, 1, 1, 0))
        val utterances = SpeechUtterances(decoder)
        for (marker in 1..6) assertNull(utterances.accept(window(marker), 320))
        assertEquals("w1 w2 w3 w4 w5 w6", utterances.partial())
    }

    @Test fun theWindowThatEndsOneUtteranceSeedsTheNextOne() {
        // Window 3 completes the first utterance and already holds the onset of the next (activity 1 and 2).
        val decoder = ScriptedDecoder(listOf(1, 1, 3, 1, 2))
        val utterances = SpeechUtterances(decoder)
        assertNull(utterances.accept(window(1), 320))
        assertNull(utterances.accept(window(2), 320))
        assertEquals("w1 w2 w3", utterances.accept(window(3), 320))
        assertEquals(1, decoder.resets)
        // The next utterance starts with window 3's samples, not at window 4.
        assertNull(utterances.accept(window(4), 320))
        assertEquals("w3 w4 w5", utterances.accept(window(5), 320))
    }

    @Test fun silenceNeverProducesText() {
        val decoder = ScriptedDecoder(List(200) { 0 })
        val utterances = SpeechUtterances(decoder)
        repeat(200) { assertNull(utterances.accept(FloatArray(320), 320)) }
        assertEquals("", utterances.partial())
        assertEquals("", utterances.finish())
    }

    @Test fun preRollIsBoundedWhileWaitingForSpeech() {
        val decoder = ScriptedDecoder(List(100) { 0 })
        val utterances = SpeechUtterances(decoder)
        for (marker in 1..100) utterances.accept(window(marker), 320)
        utterances.finish()
        // 10240 samples = 640 ms at 16 kHz: only the newest 32 windows are decoded at Stop.
        assertEquals(10240, decoder.fed.size)
        assertEquals(69f, decoder.fed.first())
        assertEquals(100f, decoder.fed.last())
    }

    @Test fun stopDuringSpeechFinalisesTheOpenUtteranceOnce() {
        val decoder = ScriptedDecoder(listOf(1, 1, 1))
        val utterances = SpeechUtterances(decoder)
        for (marker in 1..3) utterances.accept(window(marker), 320)
        assertEquals("w1 w2 w3", utterances.finish())
        assertEquals(1, decoder.finished)
        assertTrue(decoder.fed.size == 960)
    }
}
