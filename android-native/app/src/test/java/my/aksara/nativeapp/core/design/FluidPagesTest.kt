package my.aksara.nativeapp.core.design

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
