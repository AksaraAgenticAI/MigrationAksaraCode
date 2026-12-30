package my.aksara.nativeapp.feature.dive

import org.junit.Assert.assertEquals
import org.junit.Test

class DiveExecutionContractTest {
    private fun action(kind: DiveActionKind, revision: Long = 4) =
        DiveProposedAction(kind, "Visible target", revision, "action-1")

    @Test fun harmlessNavigationDoesNotRequireActionApproval() {
        assertEquals(DiveDecision.ALLOW, DiveExecutionPolicy.decide(action(DiveActionKind.SCROLL), 4))
        assertEquals(DiveDecision.ALLOW, DiveExecutionPolicy.decide(action(DiveActionKind.BACK), 4))
        assertEquals(DiveDecision.ALLOW, DiveExecutionPolicy.decide(action(DiveActionKind.OPEN_APP), 4))
    }

    @Test fun sensitiveActionsRequireExactScopedApproval() {
        for (kind in listOf(
            DiveActionKind.TAP, DiveActionKind.LONG_PRESS, DiveActionKind.TYPE_TEXT,
            DiveActionKind.SEND_MESSAGE, DiveActionKind.SUBMIT_FORM,
            DiveActionKind.DELETE_CONTENT, DiveActionKind.PURCHASE,
            DiveActionKind.CHANGE_SYSTEM_SETTING
        )) {
            assertEquals(DiveDecision.NEED_CONFIRMATION, DiveExecutionPolicy.decide(action(kind), 4))
            assertEquals(DiveDecision.NEED_CONFIRMATION,
                DiveExecutionPolicy.decide(action(kind), 4, DiveApproval("another-action", 4)))
            assertEquals(DiveDecision.NEED_CONFIRMATION,
                DiveExecutionPolicy.decide(action(kind), 4, DiveApproval("action-1", 3)))
            assertEquals(DiveDecision.ALLOW,
                DiveExecutionPolicy.decide(action(kind), 4, DiveApproval("action-1", 4)))
        }
    }

    @Test fun observationsInvalidatePreviouslyApprovedActions() {
        assertEquals(DiveDecision.STALE_OBSERVATION,
            DiveExecutionPolicy.decide(action(DiveActionKind.TAP, 3), 4))
        assertEquals(DiveDecision.STALE_OBSERVATION,
            DiveExecutionPolicy.decide(action(DiveActionKind.PURCHASE, 3), 4, DiveApproval("action-1", 3)))
    }

    @Test fun malformedActionsAreNeverExecuted() {
        assertEquals(DiveDecision.INVALID_ACTION, DiveExecutionPolicy.decide(
            DiveProposedAction(DiveActionKind.TAP, "", 4, "action-1"), 4))
        assertEquals(DiveDecision.INVALID_ACTION, DiveExecutionPolicy.decide(
            DiveProposedAction(DiveActionKind.TAP, "Target", -1, "action-1"), 4))
    }

    @Test fun lateCallbacksCannotReviveCancelledSessions() {
        val started = DiveSession().begin()
        val cancelled = started.cancel()
        assertEquals(DivePhase.CANCELLED, cancelled.accept(started.generation, DivePhase.EXECUTING).phase)
        assertEquals(DivePhase.CANCELLED, cancelled.accept(cancelled.generation, DivePhase.EXECUTING).phase)
    }

    @Test fun executionCannotStartFromIdleWithoutPlanning() {
        val session = DiveSession()
        assertEquals(DivePhase.IDLE, session.accept(session.generation, DivePhase.EXECUTING).phase)
        val observing = session.begin()
        assertEquals(DivePhase.OBSERVING, observing.accept(observing.generation, DivePhase.EXECUTING).phase)
        val planning = observing.accept(observing.generation, DivePhase.PLANNING)
        assertEquals(DivePhase.EXECUTING, planning.accept(planning.generation, DivePhase.EXECUTING).phase)
    }
}
