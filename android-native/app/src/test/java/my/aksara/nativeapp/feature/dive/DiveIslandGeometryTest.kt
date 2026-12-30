package my.aksara.nativeapp.feature.dive

import org.junit.Assert.*
import org.junit.Test

class DiveIslandGeometryTest {
    @Test fun closestTopPunchHoleIsSelectedWithoutWideNotchOrSideCutouts() {
        val center = DiveIslandGeometry.Cutout(170, 0, 190, 24)
        val left = DiveIslandGeometry.Cutout(20, 0, 40, 24)
        val broad = DiveIslandGeometry.Cutout(50, 0, 310, 32)
        val bottom = DiveIslandGeometry.Cutout(170, 500, 190, 524)
        assertEquals(center, DiveIslandGeometry.selectPunchHole(listOf(broad, left, bottom, center), 360, 24))
        assertNull(DiveIslandGeometry.selectPunchHole(listOf(broad, bottom), 360, 24))
    }

    @Test fun topPanelAvoidsStatusAndNotchAndCentersOnOrdinaryPhone() {
        val notch = DiveIslandGeometry.Cutout(90, 0, 270, 36)
        val position = DiveIslandGeometry.position(360, 24, 0, 0, listOf(notch), 320, 8)
        assertEquals(0, position.centerOffset)
        assertEquals(44, position.top)
        assertEquals(320, position.maximumWidth)
    }

    @Test fun lateralHoleCannotPushPanelIntoNavigationOrUnsafeEdge() {
        val left = DiveIslandGeometry.Cutout(50, 0, 74, 24)
        val position = DiveIslandGeometry.position(360, 24, 24, 10, listOf(left), 320, 8)
        assertEquals(310, position.maximumWidth)
        val center = 180 + position.centerOffset
        assertTrue(center - position.maximumWidth / 2 >= 32)
        assertTrue(center + position.maximumWidth / 2 <= 342)
        assertTrue(position.top > 24)
    }
}
