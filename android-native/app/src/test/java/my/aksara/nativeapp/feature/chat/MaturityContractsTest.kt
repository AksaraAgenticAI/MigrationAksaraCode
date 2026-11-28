package my.aksara.nativeapp.feature.chat

import org.junit.Assert.assertTrue
import org.junit.Test

class MaturityContractsTest {
    @Test fun fixedLocalFixtures(){
        MaturityContracts.evaluate().forEach{(name,passed)->assertTrue(name,passed)}
    }
}
