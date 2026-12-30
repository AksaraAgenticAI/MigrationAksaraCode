package my.aksara.nativeapp.feature.dive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiveRuntimeTest {
    @Test fun stoppingClearsObservedScreenAndRejectsLateCallback() {
        val session = DiveRuntime.begin()
        DiveRuntime.observe(session.session.generation, "example.app", listOf(DiveElement(0, "Open", "tap")))
        assertEquals("example.app", DiveRuntime.state.value.packageName)
        DiveRuntime.stop()
        DiveRuntime.observe(session.session.generation, "another.app", listOf(DiveElement(0, "Secret", "tap")))
        assertEquals(DivePhase.CANCELLED, DiveRuntime.state.value.session.phase)
        assertTrue(DiveRuntime.state.value.elements.isEmpty())
        assertEquals("", DiveRuntime.state.value.packageName)
    }

    @Test fun observationIsBoundedAndNewSessionStartsEmpty() {
        val session = DiveRuntime.begin()
        DiveRuntime.observe(session.session.generation, "example.app", (0..100).map { DiveElement(it, "Item", "tap") })
        assertEquals(80, DiveRuntime.state.value.elements.size)
        val revision = DiveRuntime.state.value.revision
        DiveRuntime.observe(session.session.generation, "example.app", emptyList())
        assertEquals(revision + 1, DiveRuntime.state.value.revision)
        DiveRuntime.begin()
        assertTrue(DiveRuntime.state.value.elements.isEmpty())
    }
}
