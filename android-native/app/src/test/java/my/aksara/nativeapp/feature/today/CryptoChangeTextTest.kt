package my.aksara.nativeapp.feature.today

import org.junit.Assert.assertEquals
import org.junit.Test

class CryptoChangeTextTest {
    @Test fun visualMagnitudeDoesNotChangeSignedData(){
        assertEquals("2.41%",cryptoChangeMagnitude(2.41))
        assertEquals("1.82%",cryptoChangeMagnitude(-1.82))
        assertEquals("0.00%",cryptoChangeMagnitude(0.0))
    }
}
