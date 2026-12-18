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
    @Test fun workingSetEstimatesUseActualResolution(){
        assertEquals(192000000L,CameraWorkingSet.bytes(4000,3000,16L))
        assertEquals(912001024L,CameraWorkingSet.bytes(4000,3000,76L,1024L))
        assertEquals(768000000L,CameraWorkingSet.bytes(8000,6000,16L))
        assertTrue(runCatching{CameraWorkingSet.bytes(0,3000,16L)}.isFailure)
        assertTrue(runCatching{CameraWorkingSet.bytes(4000,3000,Long.MAX_VALUE)}.isFailure)
    }
    @Test fun rowKernelIsPixelEquivalentAtEdgesAndInterior() {
        val w=7; val h=5
        val pixels=IntArray(w*h){i->0xff000000.toInt() or ((i*37 and 255) shl 16) or ((i*13 and 255) shl 8) or (i*59 and 255)}
        val histogram=CameraImageMath.histogram(pixels)
        val low=CameraImageMath.percentile(histogram,.01);val high=CameraImageMath.percentile(histogram,.99);val threshold=CameraImageMath.otsu(histogram)
        for(effect in listOf(CameraImageEffect.ENHANCE,CameraImageEffect.MONO,CameraImageEffect.DOCUMENT)){
            for(y in 0 until h){
                fun row(index:Int)=pixels.copyOfRange(index*w,(index+1)*w)
                val actual=IntArray(w)
                CameraImageMath.transformRow(if(y>0)row(y-1) else null,row(y),if(y<h-1)row(y+1) else null,actual,effect,low,high,threshold)
                val expected=IntArray(w){x->
                    val i=y*w+x
                    val detail=if(x>0&&x<w-1&&y>0&&y<h-1)CameraImageMath.luma(pixels[i])-(CameraImageMath.luma(pixels[i-1])+CameraImageMath.luma(pixels[i+1])+CameraImageMath.luma(pixels[i-w])+CameraImageMath.luma(pixels[i+w]))/4 else 0
                    CameraImageMath.transform(pixels[i],effect,low,high,threshold,detail)
                }
                assertArrayEquals(expected,actual)
            }
        }
    }
    @Test fun enhancementClampsChannelsAndKeepsAlphaOpaque() {
        val p = CameraImageMath.transform(0xfffafafa.toInt(), CameraImageEffect.ENHANCE, 0, 64, 127, 300)
        assertEquals(255, p ushr 24)
        assertTrue(CameraImageMath.luma(p) in 0..255)
    }
}
