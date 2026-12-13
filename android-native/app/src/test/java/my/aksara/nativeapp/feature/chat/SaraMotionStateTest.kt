package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class SaraMotionStateTest {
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
