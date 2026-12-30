package my.aksara.nativeapp

import my.aksara.nativeapp.feature.voice.PcmCapture
import my.aksara.nativeapp.feature.voice.PcmRecorder
import my.aksara.nativeapp.feature.voice.VoiceCaptureLease
import my.aksara.nativeapp.feature.voice.VoiceSessionLease
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Test
import org.junit.Assert.*

class VoiceCaptureLifecycleTest {
    @Test fun exactTerminalTicketCannotReleaseReplacement() {
        val shared=VoiceCaptureLease()
        val session=VoiceSessionLease(shared)
        val old=session.admit()!!
        assertNull(session.admit())
        session.release(old)
        val fresh=session.admit()!!
        session.release(old)
        assertTrue(shared.active)
        assertFalse(shared.acquire(Any()))
        session.release(fresh)
        assertFalse(shared.active)
    }

    @Test fun handoffDoesNotExposeAnIdleLease() {
        val lease=VoiceCaptureLease()
        val original=Any();val next=Any()
        assertTrue(lease.acquire(original))
        assertTrue(lease.transfer(original,next))
        lease.release(original)
        assertTrue(lease.active)
        assertFalse(lease.acquire(Any()))
        lease.release(next)
        assertFalse(lease.active)
    }

    @Test fun stopUnblocksRealCaptureLoopWithoutPrematureLeaseRelease() {
        val reading=CountDownLatch(1)
        val unblocked=CountDownLatch(1)
        val inRelease=CountDownLatch(1)
        val releasePermission=CountDownLatch(1)
        val finished=CountDownLatch(1)
        val lease=VoiceCaptureLease()
        val fake=object:PcmRecorder{
            override fun read(buffer:ByteArray,length:Int):Int{
                reading.countDown()
                check(unblocked.await(5,TimeUnit.SECONDS))
                return -1
            }
            override fun stop(){unblocked.countDown()}
            override fun release(){
                inRelease.countDown()
                check(releasePermission.await(5,TimeUnit.SECONDS))
            }
        }
        val capture=PcmCapture(recorderFactory={fake})
        assertTrue(lease.acquire(capture))
        capture.whenStopped{lease.release(capture);finished.countDown()}
        try{
            assertTrue(capture.start({},{}))
            assertTrue(reading.await(2,TimeUnit.SECONDS))
            capture.stop()
            assertTrue(inRelease.await(2,TimeUnit.SECONDS))
            assertTrue(lease.active)
            assertFalse(lease.acquire(Any()))
        }finally{releasePermission.countDown()}
        assertTrue(finished.await(2,TimeUnit.SECONDS))
        assertFalse(lease.active)
    }

    @Test fun stopBeforeNativeOpenCannotResurrectCapture(){
        var opens=0
        val capture=PcmCapture(recorderFactory={opens++;null})
        val finished=CountDownLatch(1)
        capture.whenStopped{finished.countDown()}
        capture.stop()
        assertTrue(finished.await(1,TimeUnit.SECONDS))
        assertFalse(capture.start({},{}))
        assertEquals(0,opens)
    }
}
