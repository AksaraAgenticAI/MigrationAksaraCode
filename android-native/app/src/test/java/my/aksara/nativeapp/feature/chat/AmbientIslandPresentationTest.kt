package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AmbientIslandPresentationTest {
    @Test fun interruptedSelectionDoesNotRegenerateAndNewEpochDoes(){
        val selection=AmbientLaunchSelection()
        var calls=0
        fun next(epoch:Long)=selection.select(epoch){"Greeting "+(++calls)}
        assertNull(next(0L))
        assertEquals("Greeting 1",next(1L))
        repeat(20){assertEquals("Greeting 1",next(1L))}
        assertEquals("Greeting 2",next(2L))
        assertNull(next(1L))
        assertEquals(2,calls)
        selection.discardThrough(2L)
        assertNull(next(2L))
        assertEquals("Greeting 3",next(3L))
    }
    @Test fun monotonicDeadlineSurvivesHostChanges(){
        val event=AmbientIslandPresentation("Hello",7L,20_000L)
        assertEquals(12_000L,event.remaining(8_000L))
        assertEquals(6_000L,event.remaining(14_000L))
        assertEquals(0L,event.remaining(20_000L))
        assertEquals(0L,event.remaining(21_000L))
    }
}
