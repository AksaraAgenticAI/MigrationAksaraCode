package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraFocusStackMathTest {
    @Test fun contrastMetricPrefersSharpEdges() {
        val flat = IntArray(81) { 0xff808080.toInt() }
        val sharp = IntArray(81) { if (it%2 == 0) 0xff000000.toInt() else 0xffffffff.toInt() }
        assertEquals(0, CameraFusionMath.blockSharpness(flat,9,9,4,4))
        assertTrue(CameraFusionMath.blockSharpness(sharp,9,9,4,4) > 0)
    }
    @Test fun featheredTransitionPreservesEndpoints() {
        assertEquals(0xff000000.toInt(),CameraFocusStackMath.mix(0xff000000.toInt(),0xffffffff.toInt(),0f))
        assertEquals(0xff808080.toInt(),CameraFocusStackMath.mix(0xff000000.toInt(),0xffffffff.toInt(),0.5f))
        assertEquals(0xffffffff.toInt(),CameraFocusStackMath.mix(0xff000000.toInt(),0xffffffff.toInt(),1f))
    }
}
