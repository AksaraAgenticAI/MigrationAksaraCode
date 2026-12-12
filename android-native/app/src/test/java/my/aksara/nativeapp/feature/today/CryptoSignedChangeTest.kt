package my.aksara.nativeapp.feature.today

import org.junit.Assert.assertEquals
import org.junit.Test

class CryptoSignedChangeTest {
    @Test fun directionIsVisibleWithoutColour(){
        assertEquals("+1.02%",cryptoSignedChange(1.02))
        assertEquals("−0.10%",cryptoSignedChange(-0.10))
        assertEquals("0.00%",cryptoSignedChange(0.0))
    }
}
