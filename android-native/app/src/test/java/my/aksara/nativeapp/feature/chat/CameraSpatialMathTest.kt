package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraSpatialMathTest {
    @Test fun distanceInMeters() {
        assertEquals(5f,CameraSpatialMath.distance(floatArrayOf(0f,0f,0f),floatArrayOf(3f,4f,0f)),0.0001f)
    }
}
