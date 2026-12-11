package my.aksara.nativeapp

import org.junit.Assert.*
import org.junit.Test

class VaultCapturePolicyTest {
    @Test fun foregroundUnlockedAllowsCapture(){
        assertFalse(VaultCapturePolicy.blocks(false,false,false,false))
    }
    @Test fun eachProtectionReasonIndependentlyBlocksCapture(){
        assertTrue(VaultCapturePolicy.blocks(true,false,false,false))
        assertTrue(VaultCapturePolicy.blocks(false,true,false,false))
        assertTrue(VaultCapturePolicy.blocks(false,false,true,false))
        assertTrue(VaultCapturePolicy.blocks(false,false,false,true))
    }
    @Test fun unlockDoesNotOverrideAnIndependentSecret(){
        assertTrue(VaultCapturePolicy.blocks(false,false,true,false))
        assertFalse(VaultCapturePolicy.blocks(false,false,false,false))
    }
}
