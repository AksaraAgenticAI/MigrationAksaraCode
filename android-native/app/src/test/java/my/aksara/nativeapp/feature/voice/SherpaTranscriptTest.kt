package my.aksara.nativeapp.feature.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class SherpaTranscriptTest {
    @Test fun silenceDoesNotCreateAWordAndNewUtteranceKeepsItsFirstWord() {
        val text = StringBuilder()
        appendSpeech(text,"Selamat pagi.")
        repeat(30) { appendSpeech(text, "") }
        appendSpeech(text," First word stays.")
        assertEquals("Selamat pagi. First word stays.",text.toString())
    }

    @Test fun independentlyFinalizedSpeechMayIntentionallyRepeat() {
        val text = StringBuilder()
        appendSpeech(text,"Ya, benar.")
        appendSpeech(text,"Ya, benar.")
        assertEquals("Ya, benar. Ya, benar.",text.toString())
    }
}
