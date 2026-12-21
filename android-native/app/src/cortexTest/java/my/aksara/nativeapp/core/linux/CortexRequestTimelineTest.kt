package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexRequestTimelineTest {
    @Test fun phasesAreMeasuredOnceFromDispatchAndTheLongestGapIsNamed() {
        var now=1_000L
        val timeline=CortexRequestTimeline{now}
        now+=40; timeline.mark("directory")
        now+=4_000; timeline.mark("dispatch")
        now+=20_000; timeline.event("start")
        now+=1_000; timeline.event("text")
        now+=500; timeline.event("text") // later text does not move first_text
        now+=2_000; timeline.event("result")
        now+=10; timeline.mark("engine_exit")
        val line=timeline.summary("run",0)
        assertEquals("timing op=run exit=0 directory=40ms dispatch=4040ms first_event=24040ms engine_start=24040ms first_text=25040ms result=27540ms engine_exit=27550ms longest_gap=first_event:20000ms",line)
    }

    @Test fun absentPhasesAreNotInventedAndNoContentIsRecorded() {
        var now=0L
        val timeline=CortexRequestTimeline{now}
        now+=5; timeline.mark("finished")
        assertEquals("timing op=test finished=5ms",timeline.summary("test",null))
    }
}
