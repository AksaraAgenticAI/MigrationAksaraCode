package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraEsrganMathTest {
    @Test fun layoutsAndClamping() {
        assertEquals(6,CameraEsrganMath.index(true,2,0,1,0))
        assertEquals(10,CameraEsrganMath.index(false,2,0,1,2))
        assertEquals(255,CameraEsrganMath.channel(1.2f))
        assertEquals(0,CameraEsrganMath.channel(-0.2f))
        assertThrows(IllegalArgumentException::class.java) { CameraEsrganMath.channel(Float.NaN) }
    }
}
