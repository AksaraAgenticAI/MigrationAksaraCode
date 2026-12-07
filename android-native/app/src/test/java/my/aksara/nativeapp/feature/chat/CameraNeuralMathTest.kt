package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraNeuralMathTest {
    @Test fun blackWhiteAndFiniteOutput() {
        assertEquals(0xff000000.toInt(),CameraNeuralMath.replaceLuma(0xff808080.toInt(),0f))
        assertEquals(0xffffffff.toInt(),CameraNeuralMath.replaceLuma(0xff808080.toInt(),1f))
        assertThrows(IllegalArgumentException::class.java) { CameraNeuralMath.replaceLuma(0,Float.NaN) }
    }
}
