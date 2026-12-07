package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraFusionMathTest {
    private fun gray(v: Int) = 0xff000000.toInt() or (v shl 16) or (v shl 8) or v
    @Test fun integerTranslationIsRecovered() {
        val w = 32; val h = 32
        val reference = IntArray(w*h) { i -> gray((i*73 + (i/w)*19) % 256) }
        val moved = IntArray(w*h) { i ->
            val x = i%w; val y = i/w
            if (x>=2 && y+1<h) reference[(y+1)*w+x-2] else gray(0)
        }
        val shift = CameraFusionMath.align(reference,moved,w,h,3)
        assertEquals(2,shift.x)
        assertEquals(-1,shift.y)
    }
    @Test fun movingSubjectIsRejectedButSimilarPixelsAverage() {
        assertEquals(gray(100),CameraFusionMath.blend(gray(100),intArrayOf(gray(255)),1))
        assertEquals(gray(104),CameraFusionMath.blend(gray(100),intArrayOf(gray(108),gray(255)),2))
    }
}
