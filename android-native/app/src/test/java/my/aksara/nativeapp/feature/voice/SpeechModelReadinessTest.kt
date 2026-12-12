package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class SpeechModelReadinessTest {
    @Test fun onlyRecognizerEvidenceProvesInstallation(){
        assertEquals("Installed",SpeechModelReadiness.status("ms-MY",listOf("ms_MY"),emptyList(),emptyList()))
        assertEquals("Download pending",SpeechModelReadiness.status("ms-MY",emptyList(),listOf("ms"),listOf("ms-MY")))
        assertEquals("Not installed",SpeechModelReadiness.status("en-US",listOf("en-GB"),emptyList(),listOf("en-US")))
        assertEquals("Unverified",SpeechModelReadiness.status("ms-MY",emptyList(),emptyList(),emptyList()))
        assertFalse(SpeechModelReadiness.matches("ms-MY","en-US"))
        assertTrue(SpeechModelReadiness.mixedLanguages(listOf("ms-MY","en-US")))
        assertFalse(SpeechModelReadiness.mixedLanguages(listOf("ms-MY")))
        assertFalse(SpeechModelReadiness.mixedLanguages(listOf("ms-MY","en-GB")))
    }
}
