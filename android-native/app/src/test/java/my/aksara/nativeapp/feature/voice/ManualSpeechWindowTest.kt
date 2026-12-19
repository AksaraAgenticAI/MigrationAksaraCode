package my.aksara.nativeapp.feature.voice

import android.speech.SpeechRecognizer
import org.junit.Assert.*
import org.junit.Test

class ManualSpeechWindowTest {
    @Test fun manualDescriptorIsAOneWayChoiceAndNeverUsedInAutoTurn() {
        val manual = ManualSpeechWindow()
        assertTrue(manual.shouldUseDescriptor(segmented = true))
        assertFalse(manual.shouldUseDescriptor(segmented = false))
        assertTrue(manual.useCompatibility())
        assertFalse(manual.useCompatibility())
        assertFalse(manual.shouldUseDescriptor(segmented = true))
        assertTrue(ManualSpeechWindow().shouldUseDescriptor(segmented = true))
    }

    @Test fun legacyReadyThenNoMatchEveryThreeSecondsNoLongerLoopsWithoutTranscriptProgress() {
        val fallback = ManualSpeechWindow().apply { useCompatibility() }
        val pauses = listOf(3_000L, 5_000L, 10_000L, 30_000L)
        val delays = pauses.indices.map { attempt ->
            assertFalse(fallback.shouldUseDescriptor(segmented = true))
            assertTrue(fallback.rejectsDescriptor(SpeechRecognizer.ERROR_NO_MATCH, ready = true))
            SpeechReconnectPolicy.dictationDelay(attempt)
        }
        assertEquals(listOf(200L, 750L, null, null), delays)
    }

    @Test fun aDisconnectOrPermissionErrorIsNotAnUnsupportedAudioSource() {
        val window = ManualSpeechWindow()
        assertTrue(window.rejectsDescriptor(SpeechRecognizer.ERROR_NO_MATCH, ready = true))
        assertTrue(window.rejectsDescriptor(SpeechRecognizer.ERROR_CLIENT, ready = false))
        assertFalse(window.rejectsDescriptor(SpeechRecognizer.ERROR_CLIENT, ready = true))
        assertFalse(window.rejectsDescriptor(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, ready = true))
        assertFalse(window.rejectsDescriptor(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS, ready = false))
    }
}
