package my.aksara.engine.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceAsrTurnOrderTest {
    @Test fun laterFinalWaitsForEarlierCommittedItem() {
        val order=VoiceAsrTurnOrder()
        order.expect("a")
        order.expect("b","a")
        assertNull(order.complete("b","second"))
        assertEquals("first\nsecond",order.complete("a","first"))
        assertNull(order.complete("b","again"))
    }
    @Test fun clearedAudioIsNeverReplayedAndFailedEarlierItemDoesNotLoseLaterSpeech(){
        val order=VoiceAsrTurnOrder()
        order.expect("old");order.discardPending()
        assertNull(order.complete("old","discarded"))
        order.expect("a");order.expect("b","a")
        assertNull(order.complete("b","kept"))
        assertEquals("kept",order.complete("a",""))
    }
    @Test fun longTtsPreservesAllNonWhitespaceContentAndSurrogatePairs(){
        val text=("Hello 🌷 ".repeat(1200))+"শেষ"
        for(limit in listOf(4_000,10_000)){
            val parts=VoiceTtsText.parts(text,limit)
            assertEquals(text,parts.joinToString(""))
            assertTrue(parts.all{it.length<=limit&&!Character.isHighSurrogate(it.last())})
        }
    }
    @Test fun actualFallbackProviderIsPreservedInCompletedPair(){
        val pair=VoiceContextSync.completedTurns("hi","answer","groq","actual-model")
        assertNull(pair.first().provider)
        assertEquals("groq",pair.last().provider)
        assertEquals("actual-model",pair.last().model)
    }
}
