package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PageRefreshTest {
    private val said = ArrayList<String>()
    private val refreshes = Refreshes({ said += it }) { said += "failed" }

    /** Prices and news of Crypto came first; its chart is still on the way, and then fails. */
    @Test fun itIsOverWhenTheLastPartIsAndOneFailureIsSaid() = runTest {
        val chart = CompletableDeferred<Boolean>()
        launch { refreshes.run({ true }, { chart.await() }) }
        runCurrent()
        assertEquals(listOf("running"), said)
        chart.complete(false); runCurrent()
        assertEquals(listOf("running", "ok", "failed"), said)
    }
    @Test fun severalFailuresOfOneRefreshAreSaidOnce() = runTest {
        refreshes.run({ false }, { false })
        assertEquals(listOf("running", "ok", "failed"), said)
    }
    @Test fun nothingIsSaidWhenEverythingIsNew() = runTest {
        refreshes.run({ true }, { true })
        assertEquals(listOf("running", "ok"), said)
    }
    @Test fun leavingThePageEndsItWithoutAFailure() = runTest {
        val page = launch { refreshes.run({ true }, { awaitCancellation() }) }
        runCurrent(); page.cancel(); runCurrent()
        assertEquals(listOf("running", "ok"), said)
    }
}
