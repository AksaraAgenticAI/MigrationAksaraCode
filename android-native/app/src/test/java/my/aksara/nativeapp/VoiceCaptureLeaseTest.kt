package my.aksara.nativeapp

import my.aksara.nativeapp.feature.voice.VoiceCaptureLease
import org.junit.Assert.*
import org.junit.Test

class VoiceCaptureLeaseTest {
    @Test fun captureIsExclusiveAndReleaseIsIdentityScoped(){
        val lease=VoiceCaptureLease()
        val dictation=Any();val notes=Any();val live=Any()
        assertTrue(lease.acquire(dictation))
        assertTrue(lease.acquire(dictation))
        assertFalse(lease.acquire(notes))
        lease.release(live)
        assertFalse(lease.acquire(live))
        lease.release(dictation)
        assertTrue(lease.acquire(notes))
        lease.release(dictation)
        assertFalse(lease.acquire(live))
        lease.release(notes)
        assertTrue(lease.acquire(live))
    }
    @Test fun aFailedAcquireLeavesTheMicrophoneFree(){
        var fail=true
        val lease=VoiceCaptureLease{if(fail)error("pause failed")}
        assertThrows(IllegalStateException::class.java){lease.acquire(Any())}
        assertFalse(lease.active)
        fail=false;val notes=Any();assertTrue(lease.acquire(notes))
        // Asking again while holding it does not lose it.
        fail=true;assertThrows(IllegalStateException::class.java){lease.acquire(notes)}
        assertTrue(lease.active);fail=false;assertFalse(lease.acquire(Any()))
    }
}
