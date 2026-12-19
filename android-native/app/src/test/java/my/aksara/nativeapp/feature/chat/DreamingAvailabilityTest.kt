package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import my.aksara.nativeapp.core.network.NativeInferenceScheduler
import my.aksara.nativeapp.feature.voice.VoiceCaptureOwner
import org.junit.Assert.*
import org.junit.Test

class DreamingAvailabilityTest {
    @Test fun finishingEitherForegroundOwnerCannotResumeWorkWhileTheOtherIsBusy()=runBlocking {
        val mic=Any()
        withTimeout(5000){
            try{
                assertTrue(VoiceCaptureOwner.lease.acquire(mic))
                val pending=async(start=CoroutineStart.UNDISPATCHED){DreamingAvailability.awaitIdle()}
                NativeInferenceScheduler.run{
                    VoiceCaptureOwner.lease.release(mic)
                    yield()
                    assertFalse(pending.isCompleted)
                    assertTrue(VoiceCaptureOwner.lease.acquire(mic))
                }
                yield()
                assertFalse(pending.isCompleted)
                VoiceCaptureOwner.lease.release(mic)
                pending.await()
                assertTrue(DreamingAvailability.idle)
            }finally{VoiceCaptureOwner.lease.release(mic)}
        }
    }
}
