package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.feature.dive.DivePhase
import my.aksara.nativeapp.feature.dive.DiveSession
import org.junit.Assert.*
import org.junit.Test

class DiveVoiceGateTest {
    @Test fun sessionPermissionAndConsentMustAllBeCurrent() {
        val session = DiveSession().begin()
        assertTrue(DiveVoiceGate.admit(session, true, true))
        assertFalse(DiveVoiceGate.admit(session, false, true))
        assertFalse(DiveVoiceGate.admit(session, true, false))
        assertFalse(DiveVoiceGate.admit(session.cancel(), true, true))
        assertFalse(DiveVoiceGate.admit(DiveSession(), true, true))
    }

    @Test fun activeDeviceWorkflowDoesNotUnintentionallyStopVoice() {
        val session = DiveSession().begin()
        for (phase in listOf(DivePhase.PLANNING, DivePhase.AWAITING_CONFIRMATION, DivePhase.EXECUTING,
                DivePhase.VERIFYING, DivePhase.COMPLETED, DivePhase.FAILED)) {
            assertTrue(DiveVoiceGate.admit(session.copy(phase = phase), true, true))
        }
    }

    @Test fun launchRequiresVisibleActivityAndOneExactSession() {
        val admission = DiveVoiceAdmission()
        val session = DiveSession().begin()
        assertNull(admission.reserve(session, true, true, false))
        assertNull(admission.reserve(session, false, true, true))
        assertNull(admission.reserve(session, true, false, true))
        val ticket = admission.reserve(session, true, true, true)!!
        assertNull(admission.reserve(session, true, true, true))
        assertFalse(admission.authorizes(ticket, session))
        assertFalse(admission.consume(ticket, session.begin(), true, true))
        assertFalse(admission.consume(ticket, session, false, true))
        assertTrue(admission.consume(ticket, session, true, true))
        assertFalse(admission.consume(ticket, session, true, true))
        assertTrue(admission.authorizes(ticket, session.copy(phase = DivePhase.EXECUTING)))
        assertFalse(admission.authorizes(ticket, session.cancel()))
        assertFalse(admission.authorizes(ticket, session.begin()))
    }

    @Test fun stopBeforeServiceAdmissionAndOldNotificationCannotStopNewOwner() {
        val admission = DiveVoiceAdmission()
        val session = DiveSession().begin()
        val old = admission.reserve(session, true, true, true)!!
        assertTrue(admission.revoke(old))
        assertFalse(admission.consume(old, session, true, true))
        assertTrue(admission.finish(old))
        val current = admission.reserve(session, true, true, true)!!
        assertNotEquals(old.id, current.id)
        assertTrue(admission.consume(current, session, true, true))
        assertFalse(admission.revoke(old))
        assertFalse(admission.finish(old))
        assertTrue(admission.authorizes(current, session))
        assertTrue(admission.revoke(current))
        assertFalse(admission.authorizes(current, session))
        assertTrue(admission.finish(current))
        assertNull(admission.current())
    }
}
