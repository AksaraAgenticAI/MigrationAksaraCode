package my.aksara.engine.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTranscriptionHintTest {
    @Test fun preferenceDrivesHintAndAutoKeepsProviderDetection() {
        assertEquals(listOf("ms-MY", "en-US"), VoiceTranscriptionHint.languageCodes("ms-MY"))
        assertEquals(listOf("en-US", "ms-MY"), VoiceTranscriptionHint.languageCodes("en"))
        assertTrue(VoiceTranscriptionHint.languageCodes("auto").isEmpty())
        assertEquals("{}", VoiceTranscriptionHint.config(emptyList(), false).toString())
    }

    @Test fun rejectedHintIsOmitted() {
        val codes = VoiceTranscriptionHint.languageCodes("ms-MY")
        assertEquals("[\"ms-MY\",\"en-US\"]", VoiceTranscriptionHint.config(codes, false).getJSONArray("languageCodes").toString())
        assertFalse(VoiceTranscriptionHint.config(codes, true).has("languageCodes"))
    }

    @Test fun fallbackIsOneShotAndOnlyBeforeSetup() {
        assertTrue(VoiceTranscriptionHint.rejectedBySetup(ready = false, hintSent = true, alreadyRejected = false, closeOrStatus = 1007))
        assertTrue(VoiceTranscriptionHint.rejectedBySetup(false, true, false, 400))
        assertFalse(VoiceTranscriptionHint.rejectedBySetup(true, true, false, 1007))
        assertFalse(VoiceTranscriptionHint.rejectedBySetup(false, false, false, 1007))
        assertFalse(VoiceTranscriptionHint.rejectedBySetup(false, true, true, 1007))
        assertFalse(VoiceTranscriptionHint.rejectedBySetup(false, true, false, 1011))
    }
}
