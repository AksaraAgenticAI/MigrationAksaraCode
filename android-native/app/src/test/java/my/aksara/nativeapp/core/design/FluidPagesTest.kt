package my.aksara.nativeapp.core.design

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import my.aksara.nativeapp.feature.chat.flowsAway
import my.aksara.nativeapp.feature.chat.overlayFamily
import org.junit.Assert.*
import org.junit.Test

class FluidPagesTest {
    private val pages = FluidPages(CoroutineScope(Dispatchers.Unconfined))
    private fun show(kind: String?, returning: Boolean = false, origin: Offset? = null) =
        pages.present(kind, kind?.let(::overlayFamily), kind?.let(::flowsAway) == true, returning, origin)
    private fun kinds() = pages.pages.map { it.kind + if (it.live) "" else " leaving" }

    @Test fun aClosedPageStaysUntilItHasGoneAndIsTheSameOneWhenOpenedAgain() {
        show("settings", origin = Offset(9f, 9f)); val page = pages.live
        show(null)
        assertEquals(listOf("settings leaving"), kinds()); assertNull(pages.live)
        show("settings:privacy")
        assertSame(page, pages.live); assertEquals("settings:privacy", page?.kind); assertEquals(Offset(9f, 9f), page?.origin)
    }

    @Test fun theUncoveredPageIsAlreadyInPlaceBelowTheOneThatLeaves() {
        show("dashboard"); show("weather", origin = Offset(5f, 5f))
        assertEquals(listOf("dashboard leaving", "weather"), kinds()); assertFalse(pages.pages.first().above)
        pages.pages.removeAt(0)
        show("dashboard", returning = true)
        assertTrue(pages.pages.first { it.kind == "weather" }.above); assertTrue(pages.live!!.uncovered)
    }

    @Test fun voiceAndActionsEndAtOnceAndChangesWithinAPageOpenNothing() {
        show("voice"); show(null); assertEquals(emptyList<String>(), kinds())
        show("message-actions"); show(null); assertEquals(emptyList<String>(), kinds())
        show("studio"); show("studio-video"); assertEquals(listOf("studio-video"), kinds())
    }

    @Test fun settledAndAlreadyMovingLayersDoNotRestart() {
        assertFalse(FluidMotion.needsMove(1f, 1f, false, 1f, true))
        assertFalse(FluidMotion.needsMove(.4f, 1f, true, 1f, true))
        assertFalse(FluidMotion.needsMove(.6f, 0f, true, 0f, true))
        assertTrue(FluidMotion.needsMove(.6f, 0f, true, 1f, true))
        assertTrue(FluidMotion.needsMove(.4f, 1f, true, 0f, true))
        assertTrue(FluidMotion.needsMove(.8f, .8f, false, 1f, true))
        assertTrue(FluidMotion.needsMove(.4f, 1f, true, 1f, false))
    }

    @Test fun aPageClosedInTheLastFrameOfItsWayInStillLeaves() = runBlocking {
        val clock = BroadcastFrameClock()
        withTimeout(5_000L) {
            withContext(clock) {
                val job = SupervisorJob()
                try {
                    val pages = FluidPages(CoroutineScope(coroutineContext + job))
                    pages.present("settings", "settings", true, false, null); pages.move(true)
                    repeat(4) { yield() }
                    val page = pages.live!!
                    var time = 0L
                    while (time < 2_000_000_000L) {
                        time += 8_333_333L; clock.sendFrame(time)
                        if (!page.shown.isRunning || page.shown.value == 1f && time > 300_000_000L) break
                        repeat(4) { yield() }
                    }
                    assertEquals("opening spring reached its last frame", 1f, page.shown.value, 0f)
                    // Composition closes it before the finished opening coroutine can continue.
                    pages.present(null, null, true, true, null)
                    yield()
                    assertTrue("only the exit may remove a page", page in pages.pages)
                    pages.move(true)
                    repeat(240) {
                        time += 8_333_333L; clock.sendFrame(time)
                        repeat(4) { yield() }
                    }
                    assertFalse("completed exit removes its page", page in pages.pages)
                } finally { job.cancel() }
            }
        }
    }

    @Test fun reducedMotionSettlesAndRemovesPagesWithoutAFrameClock() {
        show("settings"); pages.move(false)
        assertEquals(1f, pages.focus.value, 0f)
        assertEquals(1f, pages.live!!.shown.value, 0f)
        show("dashboard"); pages.move(false)
        assertEquals(listOf("dashboard"), kinds())
        assertEquals(1f, pages.live!!.shown.value, 0f)
        show(null); pages.move(false)
        assertTrue(pages.pages.isEmpty())
        assertEquals(0f, pages.focus.value, 0f)
    }

    @Test fun aNewGestureCancelsThePreviousReturnBeforeItCanMoveThePage() = runBlocking {
        val clock = BroadcastFrameClock()
        withTimeout(5_000L) {
            withContext(clock) {
                val job = SupervisorJob()
                try {
                    val pages = FluidPages(CoroutineScope(coroutineContext + job))
                    pages.present("settings", "settings", true, false, null); pages.move(false)
                    repeat(4) { yield() }
                    val page = pages.live!!
                    pages.drag(page, .6f)
                    pages.release(page, 0f)
                    yield()
                    clock.sendFrame(8_333_333L); yield()
                    pages.drag(page, .9f)
                    repeat(12) { frame ->
                        clock.sendFrame((frame + 2L) * 8_333_333L)
                        repeat(4) { yield() }
                    }
                    assertEquals(FluidMotion.dragged(.9f), page.shown.value, 0f)
                    assertEquals(page.shown.value, pages.focus.value, 0f)
                    assertFalse(page.shown.isRunning)
                } finally { job.cancel() }
            }
        }
    }

    @Test fun disablingMotionWhileGestureReturnIsPendingSettlesWithoutRestart() = runBlocking {
        val clock = BroadcastFrameClock()
        withTimeout(5_000L) {
            withContext(clock) {
                val job = SupervisorJob()
                try {
                    val pages = FluidPages(CoroutineScope(coroutineContext + job))
                    pages.present("settings", "settings", true, false, null); pages.move(false)
                    repeat(4) { yield() }
                    val page = pages.live!!
                    pages.drag(page, .8f); pages.release(page, 0f)
                    yield()
                    pages.move(false)
                    repeat(16) { frame ->
                        clock.sendFrame((frame + 1L) * 8_333_333L)
                        repeat(4) { yield() }
                    }
                    assertEquals(1f, page.shown.value, 0f)
                    assertEquals(1f, pages.focus.value, 0f)
                    assertFalse(page.shown.isRunning)
                    assertFalse(pages.focus.isRunning)
                } finally { job.cancel() }
            }
        }
    }

    @Test fun theWayOutBeginsWhereTheFingerLeftThePage() {
        assertEquals(1f, FluidMotion.dragged(0f), 0f)
        assertEquals("solid under the finger", 1f, FluidMotion.alpha(FluidMotion.dragged(1f)), 0f)
        assertEquals(1f, FluidMotion.scale(1f, true), 0f); assertTrue(FluidMotion.scale(0f, true) < FluidMotion.scale(0f, false))
        assertEquals(1f, FluidMotion.cover(FluidMotion.COVERED), 0f); assertEquals(0f, FluidMotion.cover(0f), 0f)
        val slow = GestureSpeed(); val fast = GestureSpeed()
        for (n in 0..10) { slow.add(n * .02f, 1_000L + n * 16); fast.add(n * .08f, 1_000L + n * 16) }
        assertTrue(FluidMotion.carried(fast.speed) < FluidMotion.carried(slow.speed) && FluidMotion.carried(slow.speed) < 0f)
        assertEquals(-FluidMotion.FASTEST, FluidMotion.carried(99f), 0f); assertEquals("never the wrong way", 0f, FluidMotion.carried(-3f), 0f)
    }
}
