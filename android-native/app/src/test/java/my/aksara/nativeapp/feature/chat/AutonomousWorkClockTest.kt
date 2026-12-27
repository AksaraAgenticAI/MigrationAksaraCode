package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AutonomousWorkClockTest {
    private val minute=60_000L
    @Test fun approvalTimeDoesNotUseUpWorkingTime(){
        var now=0L
        val clock=AutonomousWorkClock(120*minute){now}
        now=105*minute;assertEquals(15*minute,clock.remainingMs())
        clock.step("autonomous.approval","running")
        now=125*minute;assertEquals(15*minute,clock.remainingMs())
        clock.step("autonomous.approval","running") // Repeated progress does not restart the wait.
        clock.step("autonomous.approval","returned")
        clock.step("autonomous.opencode","running")
        now=139*minute;assertEquals(minute,clock.remainingMs())
        now=140*minute;assertEquals(0L,clock.remainingMs())
    }
    @Test fun aForgottenQuestionEndsWithinAndroidsServiceLimit(){
        var now=0L
        val clock=AutonomousWorkClock(120*minute){now}
        clock.step("autonomous.approval","running")
        now=6*60*minute
        assertEquals(0L,clock.remainingMs())
    }
    @Test fun theLimitStopsTheWorkAndKeepsItsResultOrError()=runBlocking{
        val clock=AutonomousWorkClock(minute){System.nanoTime()/1_000_000}
        assertEquals("done",clock.limit("late"){"done"})
        assertEquals("own",runCatching{clock.limit("late"){error("own")}}.exceptionOrNull()?.message)
        var stopped=false
        val late=runCatching{AutonomousWorkClock(20){System.nanoTime()/1_000_000}.limit("late"){try{awaitCancellation()}finally{stopped=true}}}.exceptionOrNull()
        assertTrue(stopped);assertEquals("late",late?.message);assertFalse(late is CancellationException)
    }
    @Test fun pressureCountsOnlyWhenItLasts(){
        val pressure=SustainedCondition(minute)
        assertFalse(pressure.held(true,0));assertFalse(pressure.held(true,55_000))
        assertTrue(pressure.held(true,60_000));assertTrue(pressure.held(true,65_000))
        assertFalse(pressure.held(false,70_000));assertFalse(pressure.held(true,75_000));assertFalse(pressure.held(true,130_000))
        assertTrue(pressure.held(true,135_000))
    }
}
