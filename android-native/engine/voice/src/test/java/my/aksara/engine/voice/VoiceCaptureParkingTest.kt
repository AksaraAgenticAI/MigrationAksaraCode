package my.aksara.engine.voice

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class VoiceCaptureParkingTest {
    @Test fun pttPressWakesBeforeWatchdog()=runBlocking {
        val state=MutableStateFlow(VoiceState(ready=true,mic=true,pushToTalk=true,talkHeld=false))
        val ready=async(start=CoroutineStart.UNDISPATCHED){
            VoiceAudioPolicy.awaitCaptureChange(state){it.ready&&VoiceAudioPolicy.captureAllowed(it.mic,it.pushToTalk,it.talkHeld)}
        }
        assertFalse(ready.isCompleted)
        state.value=state.value.copy(talkHeld=true)
        withTimeout(500){ready.await()}
    }
    @Test fun parkedWorkCountDropsWithoutRemovingConsentWatchdog()=runBlocking {
        val state=MutableStateFlow(VoiceState(ready=true,mic=false))
        suspend fun measure(wait:suspend ()->Unit):Int {
            val ticks=AtomicInteger()
            withTimeoutOrNull(2_200L){while(isActive){ticks.incrementAndGet();wait()}}
            return ticks.get()
        }
        val baseline=measure{delay(20)}
        val candidate=measure{VoiceAudioPolicy.awaitCaptureChange(state){it.ready&&it.mic}}
        println("VOICE_PARKED_FIXTURE iterations baseline=$baseline candidate=$candidate interval_ms=2200")
        assertTrue("fixture needs enough baseline samples",baseline>=30)
        assertTrue("one watchdog check per second, plus initial check",candidate in 2..4)
        assertTrue(candidate<baseline/8)
    }
}
