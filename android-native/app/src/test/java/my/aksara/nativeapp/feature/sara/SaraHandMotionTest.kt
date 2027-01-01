package my.aksara.nativeapp.feature.sara

import org.junit.Assert.*
import org.junit.Test

class SaraHandMotionTest {
    @Test fun independentDigitsAndBoundedMotion() {
        val actor = SaraActor(19)
        actor.speaking = true
        actor.level = .8f
        var changed = false
        var prior = FloatArray(30)
        repeat(600) {
            val pose = actor.advance(1 / 60f)
            assertTrue(pose.fingerOffset.all { it.isFinite() })
            assertTrue(pose.fingerSpread.all { it.isFinite() })
            assertTrue(pose.fingerOffset.indices.all { i -> kotlin.math.abs(pose.fingerOffset[i]-prior[i]) < .1f })
            changed = changed || pose.fingerOffset.toSet().size > 10
            prior = pose.fingerOffset.copyOf()
        }
        assertTrue(changed)
        assertTrue(actor.pose.thumbOpposition.all { it > 0f })
        assertNotEquals(handJointCurl(.5f, 0f, 0, 0), handJointCurl(.5f, 0f, 1, 0), .01f)
        for (d in 0..4) for (j in 0..2) {
            assertTrue(handJointCurl(10f, 10f, d, j) in 0f..1.55f)
            assertEquals(0f, handJointCurl(-10f, -10f, d, j), 0f)
        }
    }
}
