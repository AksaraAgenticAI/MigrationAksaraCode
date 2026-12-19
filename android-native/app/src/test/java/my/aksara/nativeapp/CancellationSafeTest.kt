package my.aksara.nativeapp

import kotlinx.coroutines.CancellationException
import my.aksara.nativeapp.core.concurrency.runCatchingCancellable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CancellationSafeTest {
    @Test fun capturesOrdinaryFailures() {
        val result = runCatchingCancellable { error("boom") }
        assertTrue(result.isFailure)
        assertEquals("boom", result.exceptionOrNull()?.message)
        assertEquals(7, runCatchingCancellable { 7 }.getOrNull())
    }

    @Test fun rethrowsCancellation() {
        try {
            runCatchingCancellable { throw CancellationException("stop") }
            fail("cancellation must propagate")
        } catch (expected: CancellationException) {
            assertEquals("stop", expected.message)
        }
    }
}
