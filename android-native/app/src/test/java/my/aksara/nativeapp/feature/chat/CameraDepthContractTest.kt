package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraDepthContractTest {
    @Test fun acceptsOnlyOneDenseMap() {
        assertEquals(518 to 518,CameraDepthMath.outputDimensions(longArrayOf(1,1,518,518)))
        assertEquals(160 to 200,CameraDepthMath.outputDimensions(longArrayOf(1,160,200,1)))
        assertEquals(160 to 200,CameraDepthMath.outputDimensions(longArrayOf(1,160,200)))
        assertThrows(IllegalStateException::class.java){CameraDepthMath.outputDimensions(longArrayOf(1,3,160,200))}
    }
    @Test fun uniformDepthDoesNotCrash() {
        val (low,high)=CameraDepthMath.range(FloatArray(64){1f})
        assertTrue(high>low)
        assertEquals(0,CameraDepthMath.normalized(1f,low,high))
    }
}
