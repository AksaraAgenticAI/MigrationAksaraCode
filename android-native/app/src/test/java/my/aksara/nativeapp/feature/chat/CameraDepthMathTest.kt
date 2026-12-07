package my.aksara.nativeapp.feature.chat
import org.junit.Assert.*
import org.junit.Test
class CameraDepthMathTest {
    @Test fun bracketAndNormalization() {
        val a=CameraDepthMath.bracket(listOf(0L,500_000L,1_000_000L),250_000L)
        assertEquals(0,a.a);assertEquals(1,a.b);assertEquals(0.5f,a.mix,0.0001f)
        assertEquals(128,CameraDepthMath.normalized(5f,0f,10f))
        assertEquals(255,CameraDepthMath.normalized(12f,0f,10f))
        assertEquals(2,CameraDepthMath.bracket(listOf(0L,500_000L,1_000_000L),2_000_000L).a)
    }
}
