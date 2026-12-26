package my.aksara.nativeapp.core.design

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollEdgesTest {
    private val density = Density(2f)

    @Test fun anEdgeWithNothingBeyondItIsNotSoftened() {
        val edge = ScrollEdge(top = 100.dp, bottom = 80.dp)
        assertEquals(0f, edge.zone(0f, edge.top, edge.topSoft, density), 0f)
        // It opens with the scroll, so what lies at the edge does not change all at once.
        assertEquals(161f, edge.zone(1f, edge.bottom, edge.bottomSoft, density), 0f)
        assertEquals(212f, edge.zone(5_000f, edge.bottom, edge.bottomSoft, density), 0f)
    }
    @Test fun aPageDissolvesBeforeTheEndOfALongEdge() {
        assertEquals(220f, ScrollEdge(top = 100.dp).span(220f, density), 0f)
        assertEquals(100f, ScrollEdge(top = 100.dp, dissolve = 50.dp).span(220f, density), 0f)
        assertEquals(30f, ScrollEdge(top = 10.dp, dissolve = 50.dp).span(30f, density), 0f)
    }
    @Test fun aPullAtTheTopRefreshesAndOneThatComesBackDoesNot() {
        val pull = PullGesture(100f)
        assertEquals(60f, pull.after(0f, 60f), 0f)
        assertFalse(pull.armed)
        pull.after(0f, 60f)
        assertTrue(pull.armed)
        assertEquals(-50f, pull.before(-50f), 0f)
        assertFalse(pull.release())
        // Only the pull is taken back; the rest scrolls the page.
        pull.after(0f, 120f)
        assertEquals(-120f, pull.before(-200f), 0f)
        pull.after(0f, 130f)
        assertTrue(pull.release())
        assertFalse(pull.release())
    }
    @Test fun aScrollThatReachesTheTopDoesNotRefresh() {
        val pull = PullGesture(100f)
        pull.after(40f, 0f)
        assertEquals(0f, pull.after(0f, 300f), 0f)
        assertFalse(pull.release())
        // The next gesture starts at the top.
        pull.after(0f, 300f)
        assertTrue(pull.release())
    }
}
