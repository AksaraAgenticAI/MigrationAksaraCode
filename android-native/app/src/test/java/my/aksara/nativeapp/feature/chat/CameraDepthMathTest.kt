package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraDepthMathTest {
    @Test fun longClipTimelineKeepsSamplingCadenceAndLastFrame(){
        val times=CameraVideoTimeline.sampleTimes(120001L,500L).toList()
        assertEquals(241,times.size)
        assertEquals(120000L,times.last())
        assertEquals(times.size.toLong(),CameraVideoTimeline.keyCount(120001L,500L))
        assertEquals(listOf(0L,500L,999L),CameraVideoTimeline.sampleTimes(1000L,500L).toList())
        assertEquals(2,CameraVideoTimeline.lowerBound(3,999L){listOf(0L,500L,999L)[it]})
        assertEquals(3,CameraVideoTimeline.lowerBound(3,1000L){listOf(0L,500L,999L)[it]})
    }
    @Test fun bracketAndNormalization() {
        val a=CameraDepthMath.bracket(listOf(0L,500_000L,1_000_000L),250_000L)
        assertEquals(0,a.a);assertEquals(1,a.b);assertEquals(0.5f,a.mix,0.0001f)
        assertEquals(128,CameraDepthMath.normalized(5f,0f,10f))
        assertEquals(255,CameraDepthMath.normalized(12f,0f,10f))
        assertEquals(2,CameraDepthMath.bracket(listOf(0L,500_000L,1_000_000L),2_000_000L).a)
    }
}
