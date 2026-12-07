package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraImageMathTest {
    @Test fun blackAndWhiteHistogramAndThreshold() {
        val p = intArrayOf(0xff000000.toInt(), 0xffffffff.toInt(), 0xff000000.toInt(), 0xffffffff.toInt())
        val h = CameraImageMath.histogram(p)
        assertEquals(2, h[0])
        assertEquals(2, h[255])
        assertEquals(0, CameraImageMath.percentile(h, 0.01))
        assertEquals(255, CameraImageMath.percentile(h, 0.99))
        val t = CameraImageMath.otsu(h)
        assertTrue(t in 0..254)
        assertEquals(p[0], CameraImageMath.transform(p[0], CameraImageEffect.DOCUMENT, 0, 255, t))
        assertEquals(p[1], CameraImageMath.transform(p[1], CameraImageEffect.DOCUMENT, 0, 255, t))
    }
    @Test fun flatImageHasZeroContrastAndDetail() {
        val result = CameraImageMath.metrics(IntArray(16) { 0xff808080.toInt() }, 4, 4)
        assertEquals(50, result.brightness)
        assertEquals(0, result.contrast)
        assertEquals(0, result.detail)
        assertEquals(0, result.clippedPercent)
    }
    @Test fun enhancementClampsChannelsAndKeepsAlphaOpaque() {
        val p = CameraImageMath.transform(0xfffafafa.toInt(), CameraImageEffect.ENHANCE, 0, 64, 127, 300)
        assertEquals(255, p ushr 24)
        assertTrue(CameraImageMath.luma(p) in 0..255)
    }
}
