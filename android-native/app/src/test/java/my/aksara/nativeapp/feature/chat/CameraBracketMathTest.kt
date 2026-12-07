package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CameraBracketMathTest {
    @Test fun normalThirdStopBrackets() {
        assertEquals(listOf(-5,0,5),CameraBracketMath.indices(-9,9,0.3))
        assertEquals(listOf(-2,0,3),CameraBracketMath.indices(-2,3,0.5))
    }
    @Test fun unavailableOrInsufficientRangeDoesNotAdvertiseHdr() {
        assertNull(CameraBracketMath.indices(0,0,0.0))
        assertNull(CameraBracketMath.indices(-1,1,0.1))
        assertNull(CameraBracketMath.indices(-5,5,Double.NaN))
    }
}
