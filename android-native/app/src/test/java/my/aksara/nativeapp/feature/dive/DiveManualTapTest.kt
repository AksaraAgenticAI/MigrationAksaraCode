package my.aksara.nativeapp.feature.dive

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiveManualTapTest {
    @Test fun onlySameSessionRevisionPackageAndVisibleLabelCanBeTapped() {
        val current = DiveRuntime.Snapshot(
            session = DiveSession(generation = 7, phase = DivePhase.OBSERVING),
            revision = 12, packageName = "org.example.reader",
            elements = listOf(DiveElement(0, "Next", "tap")),
        )
        val tap = DiveManualTap(7, 12, "org.example.reader", 0, "Next")
        assertTrue(DiveManualTapGate.matches(current, tap))
        assertFalse(DiveManualTapGate.matches(current.copy(revision = 13), tap))
        assertFalse(DiveManualTapGate.matches(current.copy(session = current.session.cancel()), tap))
        assertFalse(DiveManualTapGate.matches(current.copy(packageName = "other.app"), tap))
        assertFalse(DiveManualTapGate.matches(current.copy(elements = listOf(DiveElement(0, "Buy", "tap"))), tap))
        assertFalse(DiveManualTapGate.matches(current.copy(elements = listOf(DiveElement(0, "Next", "scroll"))), tap))
    }
}
