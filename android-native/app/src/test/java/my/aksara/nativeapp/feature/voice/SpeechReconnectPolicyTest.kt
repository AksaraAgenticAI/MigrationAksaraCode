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
}
