package my.aksara.nativeapp.feature.voice

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
    @Test fun aModelThatFailedIsClosedAndOpenedNew() = runTest {
        val models = KeptModels<String, String>(2, 1_000, backgroundScope) { closed += it }
        models.say("a")
        assertThrows(IllegalStateException::class.java) { models.use("a", { error("still open") }) { error("bad sentence") } }
        assertEquals(listOf("a"), closed)
        models.say("a")
        assertEquals(listOf("a", "a"), opened)
    }
}
