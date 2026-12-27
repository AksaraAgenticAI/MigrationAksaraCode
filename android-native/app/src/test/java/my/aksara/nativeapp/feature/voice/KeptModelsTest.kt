package my.aksara.nativeapp.feature.voice

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KeptModelsTest {
    private val opened = ArrayList<String>()
    private val closed = ArrayList<String>()
    private fun KeptModels<String, String>.say(key: String) = use(key, { opened += key; key }) { "$it!" }

    @Test fun theSentencesOfOneConversationOpenEachModelOnce() = runTest {
        val models = KeptModels<String, String>(2, 1_000, backgroundScope) { closed += it }
        repeat(5) { assertEquals("a!", models.say("a")); assertEquals("b!", models.say("b")) }
        assertEquals(listOf("a", "b"), opened)
        assertEquals(emptyList<String>(), closed)
    }
    @Test fun aThirdModelTakesThePlaceOfTheOneUsedLongestAgo() = runTest {
        val models = KeptModels<String, String>(2, 1_000, backgroundScope) { closed += it }
        models.say("a"); models.say("b"); models.say("a"); models.say("c")
        assertEquals(listOf("b"), closed)
    }
    @Test fun nothingStaysOpenAfterAQuietTimeAndAUseStartsItAgain() = runTest {
        val models = KeptModels<String, String>(2, 1_000, backgroundScope) { closed += it }
        models.say("a"); advanceTimeBy(900); models.say("a"); advanceTimeBy(900)
        assertEquals(emptyList<String>(), closed)
        advanceTimeBy(200)
        assertEquals(listOf("a"), closed)
        models.say("a")
        assertEquals(listOf("a", "a"), opened)
    }
    /** The quiet time is over and waits for the lock; the use that holds it cannot cancel that any more. */
    @Test fun aQuietTimeThatEndedDuringAUseLeavesTheModelOpen() {
        var timer: Thread? = null
        val executor = Executors.newSingleThreadExecutor { Thread(it).also { thread -> timer = thread } }
        try {
            val models = KeptModels<String, String>(2, 20, CoroutineScope(executor.asCoroutineDispatcher())) { closed += it }
            synchronized(models) {
                models.say("a")
                val until = System.nanoTime() + 5_000_000_000L
                while (timer?.state != Thread.State.BLOCKED && System.nanoTime() < until) Thread.sleep(1)
                assertEquals(Thread.State.BLOCKED, timer?.state)
                models.use("a", { error("still open") }) { it }
                assertEquals(emptyList<String>(), closed)
                // From here on the timer of this use counts; the blocked one goes first and must do nothing.
                executor.execute { synchronized(models) { stale = closed.toList() } }
            }
            executor.shutdown()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            assertEquals(emptyList<String>(), stale)
        } finally { executor.shutdownNow() }
    }
    private var stale: List<String>? = null
    @Test fun aModelThatFailedIsClosedAndOpenedNew() = runTest {
        val models = KeptModels<String, String>(2, 1_000, backgroundScope) { closed += it }
        models.say("a")
        assertThrows(IllegalStateException::class.java) { models.use("a", { error("still open") }) { error("bad sentence") } }
        assertEquals(listOf("a"), closed)
        models.say("a")
        assertEquals(listOf("a", "a"), opened)
    }
}
