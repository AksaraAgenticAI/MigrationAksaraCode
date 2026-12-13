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
        assertEquals(250, SaraMotionSpec.TOUCH_FEEDBACK_MS)
        assertEquals(280, SaraMotionSpec.STATE_TRANSITION_MS)
        assertTrue(SaraMotionSpec.BLINK_MIN_MS in 3000..7000)
        assertTrue(SaraMotionSpec.BLINK_MAX_MS in 3000..7000)
        assertEquals(0xFFF7C6DF.toInt(), SaraPalette.BLUSH.toInt())
        assertEquals(0xFFE4A0C2.toInt(), SaraPalette.ROSE.toInt())
        assertEquals(0xFFBB7099.toInt(), SaraPalette.ORCHID.toInt())
        assertEquals(0xFF241F29.toInt(), SaraPalette.VISOR.toInt())
        assertEquals(0xFFFFE3F2.toInt(), SaraPalette.EYE_HIGHLIGHT.toInt())
    }

    private fun state(
        selected: Boolean = true,
        screenResumed: Boolean = true,
        saraTurn: Boolean = false,
        busy: Boolean = false,
        error: Boolean = false,
        microphoneActive: Boolean = false,
        audioOutputActive: Boolean = false,
        taskActive: Boolean = false,
        completionPulse: Boolean = false,
        greeting: Boolean = false
    ) = resolveSaraMotionState(selected, screenResumed, saraTurn, busy, error,
        microphoneActive, audioOutputActive, taskActive, completionPulse, greeting)

    @Test fun mapsEveryRequiredStateFromLifecycleSignals() {
        assertEquals(SaraMotionState.IDLE, state())
        assertEquals(SaraMotionState.LISTENING, state(microphoneActive = true))
        assertEquals(SaraMotionState.THINKING, state(saraTurn = true, busy = true))
        assertEquals(SaraMotionState.WORKING, state(saraTurn = true, busy = true, taskActive = true))
        assertEquals(SaraMotionState.SPEAKING, state(audioOutputActive = true))
        assertEquals(SaraMotionState.COMPLETED, state(saraTurn = true, completionPulse = true))
        assertEquals(SaraMotionState.ERROR, state(saraTurn = true, error = true))
        assertEquals(SaraMotionState.SLEEPING, state(screenResumed = false))
        assertEquals(SaraMotionState.GREETING, state(greeting = true))
    }

    @Test fun statusPriorityFollowsRealErrorsAudioAndExecution() {
        assertEquals(SaraMotionState.ERROR, state(saraTurn = true, error = true,
            audioOutputActive = true, busy = true, taskActive = true))
        assertEquals(SaraMotionState.SPEAKING, state(saraTurn = true,
            audioOutputActive = true, microphoneActive = true, busy = true))
        assertEquals(SaraMotionState.WORKING, state(saraTurn = true, busy = true,
            taskActive = true, screenResumed = false))
        assertEquals(SaraMotionState.IDLE, state(selected = false, greeting = true))
        assertEquals(SaraMotionState.IDLE, state(selected = false, microphoneActive = true))
    }
}
