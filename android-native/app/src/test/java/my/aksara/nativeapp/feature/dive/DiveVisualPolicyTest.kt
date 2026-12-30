package my.aksara.nativeapp.feature.dive

import org.junit.Assert.*
import org.junit.Test

class DiveVisualPolicyTest {
    private val screen = DiveScreen("org.example.reading", 7, listOf(DiveElement(0, "Next", "tap")))
    private val snapshot = DiveRuntime.Snapshot(session = DiveSession(5, DivePhase.OBSERVING),
        revision = 4, packageName = screen.packageName, elements = screen.elements, screen = screen)

    @Test fun screenshotsRequireWindowApiAndActiveNonProtectedNonEditableSurface() {
        assertFalse(DiveVisualPolicy.supported(33))
        assertNull(DiveVisualPolicy.bind(snapshot, 33))
        assertNotNull(DiveVisualPolicy.bind(snapshot, 34))
        assertNull(DiveVisualPolicy.bind(snapshot.copy(session = DiveSession()), 34))
        assertNull(DiveVisualPolicy.bind(snapshot.copy(session = DiveSession(5, DivePhase.EXECUTING)), 34))
        assertNull(DiveVisualPolicy.bind(snapshot.copy(screen = screen.copy(protectedSurface = true)), 34))
        assertNull(DiveVisualPolicy.bind(snapshot.copy(screen = screen.copy(packageName = "", windowId = -1)), 34))
        assertNull(DiveVisualPolicy.bind(snapshot.copy(screen = screen.copy(elements = listOf(
            DiveElement(0, "Editable field", "type_text", editable = true)))), 34))
    }

    @Test fun captureCallbackCannotDeliverAfterStopReplacementOrChangedWindow() {
        val ticket = requireNotNull(DiveVisualPolicy.bind(snapshot, 35))
        assertTrue(DiveVisualPolicy.mayDeliver(ticket, ticket, snapshot, screen))
        assertFalse(DiveVisualPolicy.mayDeliver(ticket, null, snapshot, screen))
        val replacement = requireNotNull(DiveVisualPolicy.bind(snapshot, 35))
        assertNotEquals(ticket, replacement)
        assertFalse(DiveVisualPolicy.mayDeliver(ticket, replacement, snapshot, screen))
        assertFalse(DiveVisualPolicy.mayDeliver(ticket, ticket, snapshot.copy(revision = 5), screen))
        assertFalse(DiveVisualPolicy.mayDeliver(ticket, ticket, snapshot.copy(session = snapshot.session.cancel()), screen))
        assertFalse(DiveVisualPolicy.mayDeliver(ticket, ticket, snapshot, screen.copy(windowId = 8)))
        assertFalse(DiveVisualPolicy.mayDeliver(ticket, ticket, snapshot, screen.copy(protectedSurface = true)))
        assertFalse(DiveVisualPolicy.mayDeliver(ticket, ticket, snapshot, screen.copy(packageName = "org.example.other")))
    }

    @Test fun cloudAdmissionNeedsExactDisplayedCandidateAndOneUseConsumption() {
        val ticket = requireNotNull(DiveVisualPolicy.bind(snapshot, 35))
        assertFalse(DiveVisualPolicy.mayShare(ticket, ticket, null, false, snapshot, screen))
        assertFalse(DiveVisualPolicy.mayShare(ticket, ticket, ticket, true, snapshot, screen))
        assertTrue(DiveVisualPolicy.mayShare(ticket, ticket, ticket, false, snapshot, screen))
        assertFalse(DiveVisualPolicy.mayShare(ticket, ticket, null, true, snapshot, screen))
        val replacement = requireNotNull(DiveVisualPolicy.bind(snapshot, 35))
        assertFalse(DiveVisualPolicy.mayShare(ticket, replacement, ticket, false, snapshot, screen))
        assertFalse(DiveVisualPolicy.mayShare(ticket, ticket, ticket, false, snapshot.copy(revision = 6), screen))
    }

    @Test fun localOcrSensitiveLinesPreventCloudImageOffer() {
        assertFalse(DiveVisualPolicy.protectsImage("Welcome to the library\nNext page"))
        assertTrue(DiveVisualPolicy.protectsImage("Welcome\nKata laluan"))
        assertTrue(DiveVisualPolicy.protectsImage("sample@example.invalid"))
        assertTrue(DiveVisualPolicy.protectsImage("Verification code 123456"))
    }
}
