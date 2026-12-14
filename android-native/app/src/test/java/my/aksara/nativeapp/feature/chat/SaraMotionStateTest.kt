package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SaraMotionStateTest {
    @Test fun approvedMotionAndIdentityValuesStayLockedToTheReference() {
        assertEquals(3600, SaraMotionSpec.IDLE_BREATH_MS)
        assertEquals(5000, SaraMotionSpec.SLEEP_BREATH_MS)
        assertEquals(1800, SaraMotionSpec.THINKING_PULSE_MS)
        assertEquals(1500, SaraMotionSpec.WORKING_MOTION_MS)
        assertEquals(650, SaraMotionSpec.GREETING_SPRING_MS)
        assertEquals(700, SaraMotionSpec.COMPLETION_BOUNCE_MS)
        assertEquals(280, SaraMotionSpec.STATE_TRANSITION_MS)
        assertTrue(SaraMotionSpec.BLINK_MIN_MS in 3000..7000)
        assertTrue(SaraMotionSpec.BLINK_MAX_MS in 3000..7000)
        assertEquals(0xFFF7C6DF.toInt(), SaraPalette.BLUSH.toInt())
        assertEquals(0xFFE4A0C2.toInt(), SaraPalette.ROSE.toInt())
        assertEquals(0xFFBB7099.toInt(), SaraPalette.ORCHID.toInt())
        assertEquals(0xFF241F29.toInt(), SaraPalette.VISOR.toInt())
        assertEquals(0xFFFFE3F2.toInt(), SaraPalette.EYE_HIGHLIGHT.toInt())
    }

    @Test fun eachNativeExpressionHasItsOwnMotionSignature(){
        val profiles=SaraMotionState.entries.map(::saraGestureProfile)
        assertEquals(17,profiles.toSet().size)
        assertTrue(profiles.all{it.pauseMin>0&&it.pauseMax>=it.pauseMin&&it.hopChance in 0f..1f})
        assertEquals(0f,saraGestureProfile(SaraMotionState.SLEEPING).travel,0f)
        assertTrue(saraGestureProfile(SaraMotionState.PLAYFUL).hopChance>saraGestureProfile(SaraMotionState.IDLE).hopChance)
    }

    @Test fun anchorExpressionsFollowLifecycleAndCompletionPriority(){
        assertEquals(SaraMotionState.SLEEPING,saraAnchorMotionState(false,false,false))
        assertEquals(SaraMotionState.GREETING,saraAnchorMotionState(true,false,true))
        assertEquals(SaraMotionState.COMPLETED,saraAnchorMotionState(true,true,true))
        assertEquals(SaraMotionState.IDLE,saraAnchorMotionState(true,false,false))
    }

}
