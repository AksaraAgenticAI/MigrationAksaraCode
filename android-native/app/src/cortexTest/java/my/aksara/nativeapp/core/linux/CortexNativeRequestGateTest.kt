package my.aksara.nativeapp.core.linux

import org.junit.Assert.*
import org.junit.Test

class CortexNativeRequestGateTest {
    @Test fun sensitiveOperationsRequireOwnerAndMetadataRemainsDirect(){
        listOf("clipboard-get","clipboard-set","open","share","notify","notification-settings","storage-settings")
            .forEach{ assertTrue(it,CortexNativeRequestGate.requiresOwner(it)) }
        listOf("status","battery","storage").forEach{assertFalse(it,CortexNativeRequestGate.requiresOwner(it))}
        assertTrue(CortexNativeRequestGate.requiresOwner("unknown"))
    }

    @Test fun exactLiveRequestCanOnlyBeApprovedOnce(){
        val owner=Any()
        val gate=CortexNativeRequestGate(owner,100)
        assertFalse(gate.approve(Any(),101,true,true))
        assertFalse(gate.approve(owner,101,false,true))
        assertFalse(gate.approve(owner,101,true,false))
        assertTrue(gate.approve(owner,101,true,true))
        assertFalse(gate.approve(owner,102,true,true))
        assertFalse(gate.cancel())
    }

    @Test fun cancellationExpiryAndClockAnomalyDoNotAuthorize(){
        val owner=Any()
        val expired=CortexNativeRequestGate(owner,100,50)
        assertFalse(expired.approve(owner,99,true,true))
        assertFalse(expired.approve(owner,150,true,true))
        val revoked=CortexNativeRequestGate(owner,100)
        assertTrue(revoked.cancel())
        assertFalse(revoked.approve(owner,101,true,true))
        assertFalse(revoked.cancel())
    }
}
