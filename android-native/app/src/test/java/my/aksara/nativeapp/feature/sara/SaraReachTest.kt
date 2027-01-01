package my.aksara.nativeapp.feature.sara

import org.junit.Assert.*
import org.junit.Test

class SaraReachTest {
    @Test fun elbowKeepsBothLengthsAndRespectsReach() {
        val elbow = ArmPoint(.3f,0f,0f)
        val wrist = ArmPoint(.3f,.4f,0f)
        for (goal in listOf(ArmPoint(.1f,.32f,.2f),ArmPoint(4f,0f,0f),ArmPoint(.01f,0f,0f))) {
            val (e,w) = requireNotNull(solveArm(elbow,wrist,goal))
            assertEquals(.3f,e.length(),.0001f)
            assertEquals(.4f,(w-e).length(),.0001f)
            assertEquals(goal.length().coerceIn(.1f,.7f),w.length(),.0001f)
        }
        assertNull(solveArm(elbow,wrist,ArmPoint(0f,0f,0f)))
    }
    @Test fun idleYieldsToSpeechAndFreezesAtZeroDelta() {
        val actor = SaraActor()
        repeat(320) { actor.advance(1f/60) }
        val before = actor.pose.reachWeight.clone()
        assertTrue(before[0] > .7f)
        assertArrayEquals(before,actor.advance(0f).reachWeight,0f)
        actor.speaking = true
        repeat(90) { actor.advance(1f/60) }
        assertTrue(actor.pose.reachWeight.all { it < .001f })
    }
}
