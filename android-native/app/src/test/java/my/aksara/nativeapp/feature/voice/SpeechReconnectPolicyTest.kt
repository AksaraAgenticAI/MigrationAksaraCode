package my.aksara.nativeapp.feature.voice

import kotlinx.coroutines.async
import android.speech.SpeechRecognizer
import org.junit.Assert.*
import org.junit.Test

class SpeechReconnectPolicyTest {
    @Test fun consecutiveSilenceAndDisconnectsShareOneRetryBudget(){
        val errors=listOf(SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SERVER_DISCONNECTED,SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        val delays=errors.mapIndexed{attempt,code->
            assertTrue(SpeechReconnectPolicy.dictationRecoverable(code))
            SpeechReconnectPolicy.dictationDelay(attempt)
        }
        assertEquals(listOf(200L,750L,null),delays)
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

    @Test fun aStalledClientGetsNoFreeRestart(){
        assertNull(SpeechReconnectPolicy.dictationDelay(SpeechReconnectPolicy.DICTATION_RECONNECT_LIMIT))
    }

    @Test fun heartbeatRequiresReadinessAndDoesNotPostEveryFrame(){
        val attempt=SpeechReconnectPolicy.Attempt()
        assertFalse(attempt.heartbeat(60000))
        attempt.ready()
        assertTrue(attempt.heartbeat(60001))
        assertFalse(attempt.heartbeat(60002))
        assertTrue(attempt.heartbeat(90002))
    }

    @Test fun idleWorkResumesOnlyAfterCaptureOwnerReleases()=kotlinx.coroutines.runBlocking{
        val lease=VoiceCaptureLease()
        val capture=Any()
        assertTrue(lease.acquire(capture))
        val idle=async(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED){lease.awaitIdle()}
        assertTrue(lease.acquire(capture))
        lease.release(Any())
        assertFalse(lease.acquire(Any()))
        assertFalse(idle.isCompleted)
        lease.release(capture)
        idle.await()
        assertFalse(lease.active)
    }
}
