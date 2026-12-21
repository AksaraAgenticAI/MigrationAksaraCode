package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.StreamEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTranscriptDraftTest {
    @Test fun followResumesOnlyAtTheEndOfTheTranscript() {
        assertTrue(TranscriptFollow.atBottom(0, 0, 10))       // fits in the viewport
        assertTrue(TranscriptFollow.atBottom(195, 200, 10))   // within half a line of the end
        assertFalse(TranscriptFollow.atBottom(120, 200, 10))  // reviewing earlier words
        assertTrue(TranscriptFollow.atBottom(200, 200, -5))   // negative slack never widens the bottom
        assertFalse(TranscriptFollow.atBottom(199, 200, -5))
    }

    @Test fun appendedSpeechIsNeverSilentlyTruncated() {
        val long = "a".repeat(19_990)
        val spoken = "kata terakhir yang baru dikenal pasti"
        val joined = ComposerDraft.append(long, spoken, " ")
        assertTrue(joined.endsWith(spoken))
        assertEquals(long.length + 1 + spoken.length, joined.length)
        assertEquals("hello", ComposerDraft.append("  ", "hello", " "))
        assertEquals("a\n\nb", ComposerDraft.append("a  ", "b", "\n\n"))
    }

    @Test fun overLimitMatchesTheGatewayQuestionContract() {
        assertFalse(ComposerDraft.overLimit("x".repeat(ComposerDraft.MAX_CHARS)))
        assertTrue(ComposerDraft.overLimit("x".repeat(ComposerDraft.MAX_CHARS + 1)))
        assertEquals(32_000, ComposerDraft.MAX_CHARS)
    }

    @Test fun streamEndDistinguishesNoAnswerFromMidAnswerCut() {
        assertNotEquals(StreamEnd.message(false), StreamEnd.message(true))
        assertTrue(StreamEnd.message(false).contains("before the provider answered"))
        assertTrue(StreamEnd.message(true).contains("partial text is kept"))
    }
}
