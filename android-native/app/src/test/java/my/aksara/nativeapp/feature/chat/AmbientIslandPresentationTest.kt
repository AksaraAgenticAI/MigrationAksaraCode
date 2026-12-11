package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AmbientIslandPresentationTest {
    @Test fun monotonicDeadlineSurvivesHostChanges(){
        val event=AmbientIslandPresentation("Hello",7L,20_000L)
        assertEquals(12_000L,event.remaining(8_000L))
        assertEquals(6_000L,event.remaining(14_000L))
        assertEquals(0L,event.remaining(20_000L))
        assertEquals(0L,event.remaining(21_000L))
    }
}
