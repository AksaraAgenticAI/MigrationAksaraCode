package my.aksara.nativeapp.feature.chat

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.VisualTestActivity
import my.aksara.nativeapp.core.design.LocalBackdrop
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Gravity on a real device, with the real bubbles, list, host and frame clock. The shake itself is covered by JVM tests. */
class ChatGravityUiTest {
    @get:Rule val compose = createAndroidComposeRule<VisualTestActivity>()
    private val time = 1794117600000L
    /** Physics advances by at most 1/24 s per drawn frame, so a software-rendered emulator needs more wall time for the same fall. */
    private val patience = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("aksaraPatienceMs")?.toLong() ?: 60_000L
    private lateinit var gravity: ChatGravityController
    private lateinit var list: LazyListState
    private var messages by mutableStateOf(listOf<Message>())
    private var available by mutableStateOf(true)
    private var bottom by mutableStateOf(0.dp)
    private var side by mutableStateOf(0.dp)
    private var shown by mutableStateOf(true)

    private fun conversation(n: Int, prefix: String = "m") = (0 until n).map {
        Message("$prefix-$it", if (it % 2 == 0) "user" else "assistant", if (it % 3 == 0) "Baik." else "Antara aksara dan cahaya, perbualan $it kekal.", time)
    }

    private fun show(initial: List<Message>) {
        messages = initial
        compose.setContent {
            val haze = remember { HazeState() }
            ChatWallpaper(Modifier.fillMaxSize().hazeSource(haze), ocean = true)
            CompositionLocalProvider(LocalBackdrop provides haze) { if (shown) Box(Modifier.fillMaxSize().padding(bottom = bottom, end = side)) {
                list = rememberLazyListState()
                gravity = rememberChatGravity(true, available, listOf(messages.size, messages.lastOrNull()?.text?.length, messages.firstOrNull()?.id)) { list.isScrollInProgress }
                val bubble = remember(gravity) { Modifier.gravityBubble(gravity) }
                Box(Modifier.fillMaxSize().testTag("surface").gravitySurface(gravity)) {
                    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(messages, key = { it.id }) { m -> Box(Modifier.fillMaxWidth().testTag(m.id)) { AksaraChatBubble(m, fixedTimestamp = time, bubbleModifier = bubble) } }
                    }
                }
            } }
        }
        compose.waitForIdle()
    }

    /** [held]: as if a hand kept playing, so only the test itself brings the bubbles back. */
    private fun drop(gx: Float = 0f, gy: Float = 1f, held: Boolean = true): Boolean = compose.runOnUiThread {
        repeat(300) { gravity.gravity.update(1_000_000L + it * 20_000_000L, -gx * 9.81f, gy * 9.81f, 0) }
        gravity.release(compose.activity.resources.displayMetrics.density, 1f, 0f)
            .also { if (it && held) gravity.idle.touched(SystemClock.elapsedRealtimeNanos() + 600_000_000_000L) }
    }
    private fun rest() { compose.waitUntil(patience) { !gravity.running }; compose.waitForIdle() }
    /** Where each composed bubble is drawn, including its layer. */
    private fun drawn(): Map<String, Offset> = messages.map { it.id }.filter { compose.onAllNodesWithTag(it).fetchSemanticsNodes().isNotEmpty() }
        .associateWith { id -> compose.onNode(hasTestTag("bubble") and hasAnyAncestor(hasTestTag(id)), useUnmergedTree = true).fetchSemanticsNode().positionInRoot }
    private fun tap() = compose.onNodeWithTag("surface").performTouchInput { click(center) }

    @Test fun bubblesFallAndOneTapReturnsEachExactlyHome() {
        show(conversation(4))
        val before = drawn(); val order = messages.map { it.id }
        assertTrue(drop())
        rest()
        assertTrue(gravity.falling)
        val fallen = drawn()
        assertTrue("everything went down", before.keys.all { fallen.getValue(it).y > before.getValue(it).y + 40f })
        tap(); rest()
        assertFalse(gravity.engaged)
        assertEquals(before, drawn())
        assertEquals(order, messages.map { it.id })
        assertEquals(0, list.firstVisibleItemIndex); assertEquals(0, list.firstVisibleItemScrollOffset)
    }

    @Test fun leftAloneTheBubblesReturnByThemselvesExactlyHome() {
        show(conversation(6))
        val before = drawn()
        val started = SystemClock.elapsedRealtime()
        assertTrue(drop(held = false))
        compose.waitUntil(patience) { !gravity.falling }
        assertTrue("not before two quiet seconds", SystemClock.elapsedRealtime() - started >= 2_000)
        compose.waitUntil(patience) { !gravity.engaged }
        assertFalse(gravity.running)
        assertEquals(before, drawn())
        assertEquals(0, list.firstVisibleItemIndex); assertEquals(0, list.firstVisibleItemScrollOffset)
        assertTrue("and works again", drop())
    }

    @Test fun aTouchKeepsTheBubblesDownForTwoMoreSeconds() {
        show(conversation(4))
        assertTrue(drop(held = false))
        val until = SystemClock.elapsedRealtime() + 5_000
        while (SystemClock.elapsedRealtime() < until) { compose.onNodeWithTag("surface").performTouchInput { swipe(center, center + Offset(120f, 0f), 200) }; assertTrue(gravity.falling) }
        val last = SystemClock.elapsedRealtime()
        compose.waitUntil(patience) { !gravity.falling }
        assertTrue(SystemClock.elapsedRealtime() - last >= 1_500)
        rest()
    }

    @Test fun fallenBubblesAreDrawnAtEightyPercentAndRecoverTheirSize() {
        show(conversation(3))
        fun width(id: String) = compose.onNode(hasTestTag("bubble") and hasAnyAncestor(hasTestTag(id)), useUnmergedTree = true).fetchSemanticsNode().let { n ->
            val a = n.layoutInfo.coordinates.localToRoot(Offset.Zero); val b = n.layoutInfo.coordinates.localToRoot(Offset(n.size.width.toFloat(), 0f)); (b - a).getDistance() / n.size.width }
        assertEquals(1f, width("m-1"), 1e-4f)
        assertTrue(drop()); rest()
        for (i in 0 until 3) assertEquals(.8f, width("m-$i"), .001f)
        tap(); rest()
        for (i in 0 until 3) assertEquals(1f, width("m-$i"), 1e-4f)
    }

    @Test fun threeLongQuotationsFallAndReturn() {
        val quote = "\u201cAntara aksara dan cahaya, kita belajar bahawa pulang bukan tentang jarak, tetapi tentang sabar menunggu ombak surut.\u201d "
        show((0 until 3).map { Message("q-$it", if (it == 1) "assistant" else "user", quote.repeat(2), time) })
        val before = drawn()
        repeat(3) { assertTrue(drop()); rest(); tap(); rest(); assertEquals(before, drawn()) }
    }

    @Test fun aLongConversationKeepsItsScrollPositionAndTakesOnlyWhatIsVisible() {
        show(conversation(400))
        compose.runOnIdle { runBlocking { list.scrollToItem(200, 37) } }
        val before = drawn()
        assertTrue(drop()); rest()
        compose.onNodeWithTag("surface").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue("a swipe neither scrolls nor returns", gravity.falling)
        assertEquals(200, list.firstVisibleItemIndex); assertEquals(37, list.firstVisibleItemScrollOffset)
        tap(); rest()
        assertEquals(before, drawn())
        assertEquals(200, list.firstVisibleItemIndex); assertEquals(37, list.firstVisibleItemScrollOffset)
        compose.onNodeWithTag("surface").performTouchInput { swipeUp() }
        compose.waitForIdle()
        assertTrue("scrolling is back", list.firstVisibleItemIndex > 200)
    }

    @Test fun emptySingleAndOversizedConversations() {
        show(emptyList())
        assertFalse("nothing to drop", drop()); assertFalse(gravity.engaged)
        compose.runOnIdle { messages = conversation(1) }; compose.waitForIdle()
        val single = drawn(); assertTrue(drop()); rest(); tap(); rest(); assertEquals(single, drawn())
        compose.runOnIdle { messages = listOf(Message("long", "assistant", "Perenggan panjang. ".repeat(600), time)) }; compose.waitForIdle()
        val long = drawn(); assertTrue(drop()); rest(); tap(); rest(); assertEquals(long, drawn())
    }

    @Test fun incomingAndStreamingContentReturnsTheBubblesAndLosesNothing() {
        show(conversation(3))
        assertTrue(drop()); rest()
        compose.runOnIdle { messages = messages + Message("new", "assistant", "", time, incomplete = true) }
        rest(); assertFalse(gravity.engaged)
        assertTrue(drop())
        repeat(12) { i -> compose.runOnIdle { messages = messages.dropLast(1) + messages.last().copy(text = messages.last().text + "kata$i ") } }
        rest(); assertFalse(gravity.engaged)
        assertEquals((0 until 12).joinToString("") { "kata$it " }, messages.last().text)
        assertEquals(listOf("m-0", "m-1", "m-2", "new"), messages.map { it.id })
    }

    @Test fun switchingConversationKeyboardAndRotationReturnTheBubbles() {
        show(conversation(3))
        assertTrue(drop()); compose.runOnIdle { messages = conversation(3, "other") }; rest(); assertFalse(gravity.engaged)
        assertTrue(drop()); compose.runOnIdle { bottom = 300.dp }; rest(); assertFalse("keyboard", gravity.engaged)
        compose.runOnIdle { bottom = 0.dp }; compose.waitForIdle()
        assertTrue(drop()); compose.runOnIdle { side = 60.dp }; rest(); assertFalse("new width", gravity.engaged)
        compose.runOnIdle { side = 0.dp }; compose.waitForIdle()
        assertTrue(drop()); compose.runOnIdle { available = false }; rest(); assertFalse("another surface", gravity.engaged)
    }

    @Test fun aSmallHeightChangeOnlyMovesTheFloor() {
        show(conversation(2))
        assertTrue(drop()); rest()
        val low = drawn().values.maxOf { it.y }
        compose.runOnIdle { bottom = 40.dp }; rest()
        assertTrue(gravity.falling)
        assertTrue(drawn().values.maxOf { it.y } < low - 20f)
    }

    @Test fun backgroundingStopsEverythingAtOnce() {
        show(conversation(3))
        val before = drawn()
        assertTrue(drop())
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.runOnUiThread { assertFalse(gravity.engaged); assertFalse(gravity.running) }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertEquals(before, drawn())
        assertTrue("and works again", drop())
    }

    @Test fun repeatedUseAndDisposalLeaveNothingRunning() {
        show(conversation(5))
        val before = drawn()
        repeat(6) { assertTrue(drop()); assertFalse("no second release", drop()); tap(); rest() }
        assertEquals(before, drawn())
        assertTrue(drop())
        compose.runOnIdle { shown = false }
        compose.waitForIdle()
        assertFalse(gravity.engaged); assertFalse(gravity.running)
    }
}
