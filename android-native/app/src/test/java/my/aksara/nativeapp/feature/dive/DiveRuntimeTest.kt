package my.aksara.nativeapp.feature.dive

import org.junit.Assert.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertTrue
import org.junit.Test

class DiveRuntimeTest {
    @Test fun stoppingClearsObservedScreenAndRejectsLateCallback() {
        val runtime = DiveController(CoroutineScope(Dispatchers.Unconfined))
        val session = runtime.begin()
        runtime.observe(session.session.generation, DiveScreen("example.app", elements = listOf(DiveElement(0, "Open", "tap"))))
        assertEquals("example.app", runtime.state.value.packageName)
        runtime.stop()
        runtime.observe(session.session.generation, DiveScreen("another.app", elements = listOf(DiveElement(0, "Secret", "tap"))))
        assertEquals(DivePhase.CANCELLED, runtime.state.value.session.phase)
        assertTrue(runtime.state.value.elements.isEmpty())
        assertEquals("", runtime.state.value.packageName)
    }

    @Test fun observationIsBoundedAndNewSessionStartsEmpty() {
        val runtime = DiveController(CoroutineScope(Dispatchers.Unconfined))
        val session = runtime.begin()
        runtime.observe(session.session.generation, DiveScreen("example.app", elements = (0..100).map { DiveElement(it, "Item", "tap") }))
        assertEquals(80, runtime.state.value.elements.size)
        val revision = runtime.state.value.revision
        runtime.observe(session.session.generation, DiveScreen("example.app", elements = emptyList()))
        assertEquals(revision + 1, runtime.state.value.revision)
        runtime.begin()
        assertTrue(runtime.state.value.elements.isEmpty())
    }
}
