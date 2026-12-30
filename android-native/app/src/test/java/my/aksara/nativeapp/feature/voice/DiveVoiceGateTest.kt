package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.feature.dive.DiveSession
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
}
