package my.aksara.nativeapp.feature.voice

import android.speech.SpeechRecognizer
import kotlinx.coroutines.async
import my.aksara.nativeapp.feature.voice.SpeechRestartPolicy.Kind
import org.junit.Assert.*
import org.junit.Test

class SpeechRestartPolicyTest {
    @Test fun endpointingAndSilenceAreNormalAndRestartImmediately(){
        for(code in listOf(null,SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT)){
            assertEquals(Kind.SILENCE,SpeechRestartPolicy.kind(code))
            assertFalse(SpeechRestartPolicy.countsAsFailure(Kind.SILENCE,3_000))
        }
        assertEquals(0L,SpeechRestartPolicy.delay(Kind.SILENCE,0))
    }
    @Test fun anEndpointThatDiesInstantlyCountsAsAFailure(){
        assertTrue(SpeechRestartPolicy.countsAsFailure(Kind.SILENCE,50))
    }
    @Test fun serviceFailuresBackOffThenStopAfterTheBudget(){
        val delays=(1..SpeechRestartPolicy.MAX_CONSECUTIVE_FAILURES+1).map{SpeechRestartPolicy.delay(Kind.TRANSIENT,it)}
        assertEquals(listOf<Long?>(250,500,1000,2000,3000,3000,null),delays)
    }
    @Test fun disconnectsRecreateTheRecogniserAndPermissionOrLanguageAreFatal(){
        assertEquals(Kind.RECREATE,SpeechRestartPolicy.kind(SpeechRecognizer.ERROR_SERVER_DISCONNECTED))
        assertEquals(Kind.RECREATE,SpeechRestartPolicy.kind(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
        assertEquals(Kind.FATAL,SpeechRestartPolicy.kind(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS))
        assertEquals(Kind.FATAL,SpeechRestartPolicy.kind(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
        assertEquals(Kind.TRANSIENT,SpeechRestartPolicy.kind(SpeechRecognizer.ERROR_NETWORK))
    }

    @Test fun ringReplaysAudioCapturedBeforeAReaderExisted(){
        val ring=PcmRing(1000)
        ring.append(ByteArray(400){it.toByte()},400)
        val buf=ByteArray(64)
        val(next,n)=ring.read(100,buf){Long.MAX_VALUE}
        assertEquals(64,n);assertEquals(164L,next)
        assertEquals(100.toByte(),buf[0])
    }
    @Test fun ringSkipsForwardInsteadOfStallingWhenAReaderFallsBehind(){
        val ring=PcmRing(100)
        ring.append(ByteArray(250){1},250)
        assertEquals(150L,ring.oldest())
        val(next,n)=ring.read(0,ByteArray(64)){Long.MAX_VALUE}
        assertTrue(n>0);assertTrue(next>=150L)
    }
    @Test fun endMarkerFlushesEverythingThenSignalsEndOfAudio(){
        val ring=PcmRing(1000)
        ring.append(ByteArray(300),300)
        val stop=ring.written
        val buf=ByteArray(512)
        var cursor=0L
        var total=0
        while(true){
            val(next,n)=ring.read(cursor,buf){stop}
            if(n<0)break
            cursor=next;total+=n
        }
        assertEquals(300,total)
    }
    @Test fun resumeStartsAfterTheLastEndOfSpeechWithoutLosingTheNextWord(){
        val perMs=SpeechReplay.BYTES_PER_MS.toLong()
        val written=10_000*perMs
        assertEquals(8_000*perMs,SpeechReplay.resumeCursor(written,0,8_000*perMs))
        // No endpoint reported: a short lead-in, never the whole history.
        assertEquals(written-1_200*perMs,SpeechReplay.resumeCursor(written,0,null))
        // Never earlier than what the ring still holds, never past the head, always sample aligned.
        assertEquals(9_000*perMs,SpeechReplay.resumeCursor(written,9_000*perMs,1*perMs))
        assertEquals(written,SpeechReplay.resumeCursor(written,0,written+500))
        assertEquals(0L,SpeechReplay.resumeCursor(1000,0,1)%2)
    }
    @Test fun levelIsSilentForZerosAndRisesWithAmplitude(){
        assertEquals(0f,SpeechReplay.rms(ByteArray(640),640),0f)
        val loud=ByteArray(640){if(it%2==0)0 else 0x40}
        assertTrue(SpeechReplay.rms(loud,640)>0.5f)
    }

    @Test fun aServiceThatLeavesOurPcmUnreadIsDetectedButASlowStartIsNot(){
        val unread=SpeechReplay.BYTES_PER_MS*2_000L
        assertTrue(SpeechAudioSourceProbe.refused(3_000,unread,false,null))
        assertFalse(SpeechAudioSourceProbe.refused(1_000,unread,false,null))
        assertFalse(SpeechAudioSourceProbe.refused(3_000,SpeechReplay.BYTES_PER_MS*200L,true,null))
        assertTrue(SpeechAudioSourceProbe.refused(400,0,false,SpeechRecognizer.ERROR_CLIENT))
        assertFalse(SpeechAudioSourceProbe.refused(400,0,true,SpeechRecognizer.ERROR_CLIENT))
    }
    @Test fun silencedCaptureIsExactZerosNotQuietRoom(){
        assertTrue(SpeechReplay.isDigitalSilence(ByteArray(640),640))
        val quiet=ByteArray(640);quiet[100]=1
        assertFalse(SpeechReplay.isDigitalSilence(quiet,640))
        assertFalse(SpeechReplay.isDigitalSilence(ByteArray(0),0))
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
