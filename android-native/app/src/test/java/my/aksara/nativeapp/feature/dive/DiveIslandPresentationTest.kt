package my.aksara.nativeapp.feature.dive

import org.junit.Assert.*
import org.junit.Test

class DiveIslandPresentationTest {
    @Test fun sessionPhasesRemainStoppableUntilExplicitSessionStop() {
        for (phase in listOf("observing", "planning", "awaiting_confirmation", "executing",
            "verifying", "completed", "failed")) {
            assertTrue("Missing phase $phase", DiveIslandPresentation.sessionVisible(phase))
            assertNotNull(DiveIslandPresentation.status(phase, null, true))
        }
        for (phase in listOf("idle", "cancelled", "unknown", null)) {
            assertFalse(DiveIslandPresentation.sessionVisible(phase))
            assertNull(DiveIslandPresentation.status(phase, "speaking", true))
        }
    }

    @Test fun approvalAndVerificationCannotBeHiddenByVoiceActivity() {
        assertEquals("Approval required", DiveIslandPresentation.status("awaiting_confirmation", "speaking", true))
        assertEquals("Verifying action", DiveIslandPresentation.status("verifying", "listening", true))
        assertEquals("ILMU listening", DiveIslandPresentation.status("observing", "listening", true))
        assertEquals("ILMU bercakap", DiveIslandPresentation.status("observing", "speaking", false))
        assertEquals("Dive ready", DiveIslandPresentation.status("observing", "error", true))
    }

    @Test fun activeHandsFreeModeRemainsVisibleThroughTerminalTaskAndApproval() {
        assertEquals("Agent listening", DiveIslandPresentation.status("observing", "listening", true, agentMode = true))
        assertEquals("Agent listening", DiveIslandPresentation.status("completed", "listening", true, agentMode = true))
        assertEquals("Agent · Approval required", DiveIslandPresentation.status("awaiting_confirmation", "speaking", true, agentMode = true))
        assertEquals("Agent · Task paused", DiveIslandPresentation.status("paused", "thinking", true, agentMode = true))
        assertNull(DiveIslandPresentation.status("cancelled", "listening", true, agentMode = true))
        assertEquals("ILMU listening", DiveIslandPresentation.status("observing", "listening", true))
    }

    @Test fun exactDiveStopRemainsAvailableAlongsideRecoveryWithoutReplacingIt() {
        val secondary = DiveIslandPresentation
        for (primary in listOf("Recovery", "Chat", "Cortex", "Voice")) {
            assertTrue(secondary.secondaryStopVisible(primary, false, true, true))
            assertFalse(secondary.secondaryStopVisible(primary, true, true, true))
            assertFalse(secondary.secondaryStopVisible(primary, false, true, false))
        }
        assertFalse(secondary.secondaryStopVisible(secondary.LABEL, false, true, true))
        assertFalse(secondary.secondaryStopVisible("Recovery", false, false, true))
    }

    @Test fun nativeIslandHostCannotBeHiddenByDisposedPreviousActivity() {
        val previous = Any()
        val current = Any()
        try {
            DiveIslandHost.attach(previous, true)
            assertTrue(DiveIslandHost.visible.value)
            DiveIslandHost.update(previous, false)
            assertFalse(DiveIslandHost.visible.value)
            DiveIslandHost.attach(current, true)
            DiveIslandHost.detach(previous)
            DiveIslandHost.update(previous, false)
            assertTrue(DiveIslandHost.visible.value)
            DiveIslandHost.detach(current)
            assertFalse(DiveIslandHost.visible.value)
        } finally {
            DiveIslandHost.detach(previous)
            DiveIslandHost.detach(current)
        }
    }
}
