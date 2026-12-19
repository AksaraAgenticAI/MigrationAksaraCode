package my.aksara.nativeapp.feature.voice

import android.speech.SpeechRecognizer
import org.junit.Assert.*
import org.junit.Test

class SpeechReconnectPolicyTest {
    @Test fun disconnectedBeforeSpeechAllowsOnlyOneRetry(){
        val disconnected=SpeechRecognizer.ERROR_SERVER_DISCONNECTED
        assertTrue(SpeechReconnectPolicy.allowed(disconnected,0,"dictation",false,false,false))
        assertTrue(SpeechReconnectPolicy.allowed(disconnected,0,"translation",false,false,false))
        assertFalse(SpeechReconnectPolicy.allowed(disconnected,1,"dictation",false,false,false))
        assertFalse(SpeechReconnectPolicy.allowed(disconnected,0,"hold",false,false,false))
        assertFalse(SpeechReconnectPolicy.allowed(disconnected,0,"translation",true,false,false))
        assertFalse(SpeechReconnectPolicy.allowed(disconnected,0,"translation",false,true,false))
        assertFalse(SpeechReconnectPolicy.allowed(disconnected,0,"translation",false,false,true))
        assertFalse(SpeechReconnectPolicy.allowed(SpeechRecognizer.ERROR_RECOGNIZER_BUSY,0,"dictation",false,false,false))
    }
    @Test fun silenceReusesTheRecognizerButServiceFailuresDoNot(){
        assertTrue(SpeechReconnectPolicy.reusableAfterDictationError(SpeechRecognizer.ERROR_NO_MATCH))
        assertTrue(SpeechReconnectPolicy.reusableAfterDictationError(SpeechRecognizer.ERROR_SPEECH_TIMEOUT))
        assertFalse(SpeechReconnectPolicy.reusableAfterDictationError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED))
        assertFalse(SpeechReconnectPolicy.reusableAfterDictationError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertFalse(SpeechReconnectPolicy.reusableAfterDictationError(SpeechRecognizer.ERROR_AUDIO))
    }
    @Test fun nativeDictationRecoverableErrorsUseBoundedRetries(){
        assertTrue(SpeechReconnectPolicy.dictationRecoverable(SpeechRecognizer.ERROR_SERVER_DISCONNECTED))
        assertTrue(SpeechReconnectPolicy.dictationRecoverable(SpeechRecognizer.ERROR_NO_MATCH))
        assertFalse(SpeechReconnectPolicy.dictationRecoverable(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
        assertFalse(SpeechReconnectPolicy.dictationRecoverable(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
        assertEquals(200L,SpeechReconnectPolicy.dictationDelay(0))
        assertEquals(750L,SpeechReconnectPolicy.dictationDelay(1))
        assertNull(SpeechReconnectPolicy.dictationDelay(SpeechReconnectPolicy.DICTATION_RECONNECT_LIMIT))
    }
}
