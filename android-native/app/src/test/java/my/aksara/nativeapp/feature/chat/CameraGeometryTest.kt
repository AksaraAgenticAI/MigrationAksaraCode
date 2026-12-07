package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraGeometryTest {
    @Test fun unorderedCornersBecomeClockwise() {
        val points = listOf(CameraCorner(100.0,80.0), CameraCorner(0.0,0.0),
            CameraCorner(0.0,80.0),CameraCorner(100.0,0.0))
        assertEquals(listOf(points[1],points[3],points[0],points[2]),CameraGeometry.order(points))
    }
    @Test fun degenerateAndConcaveShapesAreRejected() {
        assertNull(CameraGeometry.order(List(4) { CameraCorner(it.toDouble(),0.0) }))
        assertNull(CameraGeometry.order(listOf(CameraCorner(0.0,0.0),CameraCorner(100.0,0.0),
            CameraCorner(50.0,10.0),CameraCorner(0.0,100.0))))
    }
}
