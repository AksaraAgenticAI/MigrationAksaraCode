package my.aksara.nativeapp

import my.aksara.nativeapp.feature.voice.VoiceFileTranscription
import org.junit.Assert.*
import org.junit.Test

class VoiceFileTranscriptionTest {
    @Test fun uploadContainsOnlyExplicitAudioConsent(){
        val payload=VoiceFileTranscription.payload("AQID")
        assertEquals("izin transkripsi groq",payload.getString("question"))
        assertFalse(payload.getBoolean("contextFallback"))
        assertFalse(payload.getBoolean("mediaFallback"))
        assertEquals(1,payload.getJSONArray("media").length())
        assertEquals("audio/mp4",payload.getJSONArray("media").getJSONObject(0).getString("mimeType"))
        for(key in listOf("history","memoryNotes","documentText","episodicContext","fileUploads","skillContext"))
            assertFalse(payload.has(key))
    }
    @Test fun invalidLengthRejected(){
        assertTrue(runCatching{VoiceFileTranscription.payload("")}.isFailure)
        assertTrue(runCatching{VoiceFileTranscription.payload("A".repeat(4_800_001))}.isFailure)
    }
}
