package my.aksara.nativeapp.feature.dive

import my.aksara.nativeapp.feature.dive.DiveVisualGeometry.Bounds
import my.aksara.nativeapp.feature.dive.DiveVisualGeometry.Point
import org.junit.Assert.*
import org.junit.Test

class DiveVisualGeometryTest {
    private val window = Bounds(200, 100, 1200, 2100)

    @Test fun normalizedPointUsesWindowOriginAndExclusiveEdges() {
        assertEquals(Point(700, 1100), DiveVisualGeometry.mapPoint(window, 500, 500))
        assertEquals(Point(200, 100), DiveVisualGeometry.mapPoint(window, 0, 0))
        assertEquals(Point(1199, 2099), DiveVisualGeometry.mapPoint(window, 1000, 1000))
        assertNull(DiveVisualGeometry.mapPoint(window, -1, 0))
        assertNull(DiveVisualGeometry.mapPoint(window, 1001, 500))
    }

    @Test fun boxesRoundOutwardsWithoutLeavingWindow() {
        assertEquals(window, DiveVisualGeometry.mapBox(window, 0, 0, 1000, 1000))
        assertEquals(Bounds(201, 102, 202, 104),
            DiveVisualGeometry.mapBox(window, 1, 1, 2, 2))
        val odd = Bounds(50, 50, 53, 57)
        assertEquals(Bounds(50, 50, 51, 51),
            DiveVisualGeometry.mapBox(odd, 1, 1, 2, 2))
        assertNull(DiveVisualGeometry.mapBox(window, 5, 0, 5, 20))
        assertNull(DiveVisualGeometry.mapBox(window, 0, 0, 1001, 1000))
    }

    @Test fun boxCenterStaysInsideOddNegativeOrSinglePixelBounds() {
        assertEquals(Point(-5, -5), DiveVisualGeometry.center(Bounds(-5, -5, -4, -4)))
        assertEquals(Point(201, 101), DiveVisualGeometry.center(Bounds(200, 100, 203, 103)))
        assertNull(DiveVisualGeometry.center(Bounds(1, 1, 1, 2)))
    }

    @Test fun noOverflowAtExtremeCoordinates() {
        val extreme = Bounds(Int.MIN_VALUE, Int.MIN_VALUE, -1, -1)
        assertTrue(extreme.valid)
        assertEquals(Point(-2, -2), DiveVisualGeometry.mapPoint(extreme, 1000, 1000))
        assertEquals(extreme, DiveVisualGeometry.mapBox(extreme, 0, 0, 1000, 1000))
        assertNull(DiveVisualGeometry.mapPoint(Bounds(Int.MIN_VALUE, 0, Int.MAX_VALUE, 1), 500, 0))
        assertNull(DiveVisualGeometry.corridor(extreme, Point(Int.MIN_VALUE, Int.MIN_VALUE), radiusPx = 1))
    }

    @Test fun higherWindowKeyboardOverlayOrMaskBlocksEntireContact() {
        val click = Bounds(250, 150, 260, 160)
        assertTrue(DiveVisualGeometry.isUnobscured(window, click, emptyList()))
        for (blocker in listOf(Bounds(255, 155, 400, 400), window,
            Bounds(245, 145, 260, 151), Bounds(260, 200, 250, 201))) {
            assertFalse(DiveVisualGeometry.isUnobscured(window, click, listOf(blocker)))
        }
        assertTrue(DiveVisualGeometry.isUnobscured(window, click, listOf(Bounds(260, 150, 300, 160))))
        assertFalse(DiveVisualGeometry.isUnobscured(window, Bounds(199, 150, 205, 160), emptyList()))
    }

    @Test fun swipeCorridorCannotCrossKeyboardOrLeaveWindow() {
        val corridor = DiveVisualGeometry.corridor(window, Point(700, 1700), Point(700, 300), radiusPx = 5)!!
        assertEquals(Bounds(695, 295, 706, 1706), corridor)
        assertFalse(DiveVisualGeometry.isUnobscured(window, corridor,
            listOf(Bounds(200, 1500, 1200, 2100))))
        assertTrue(DiveVisualGeometry.isUnobscured(window, corridor,
            listOf(Bounds(200, 100, 1200, 200))))
        assertNull(DiveVisualGeometry.corridor(window, Point(200, 100), radiusPx = 1))
    }

    @Test fun maskingUsesNativeWindowRelativeCoordinatesBeforeScaling() {
        assertEquals(Bounds(0, 0, 100, 200),
            DiveVisualGeometry.safeMaskRelative(window, Bounds(0, 0, 300, 300)))
        assertEquals(Bounds(900, 1900, 1000, 2000),
            DiveVisualGeometry.safeMaskRelative(window, Bounds(1100, 2000, 1400, 2400)))
        assertNull(DiveVisualGeometry.safeMaskRelative(window, Bounds(0, 0, 10, 10)))
    }

    @Test fun futureOrStaleFramesNeverFresh() {
        assertTrue(DiveVisualGeometry.isFresh(100, 100, 600))
        assertTrue(DiveVisualGeometry.isFresh(100, 700, 600))
        assertFalse(DiveVisualGeometry.isFresh(100, 701, 600))
        assertFalse(DiveVisualGeometry.isFresh(100, 99, 600))
        assertFalse(DiveVisualGeometry.isFresh(-1, Long.MAX_VALUE, Long.MAX_VALUE))
        assertFalse(DiveVisualGeometry.isFresh(0, Long.MAX_VALUE, 600))
    }
}
