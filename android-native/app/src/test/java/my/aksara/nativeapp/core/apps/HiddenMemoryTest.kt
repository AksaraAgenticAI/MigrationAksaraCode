package my.aksara.nativeapp.core.apps

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenMemoryTest {
    @Test fun aQuickLookAtAnotherAppCostsNothing() {
        assertFalse(HiddenMemory.frees(20)); assertFalse(HiddenMemory.frees(15))
        assertTrue(HiddenMemory.frees(40)); assertTrue(HiddenMemory.frees(80))
    }
}
