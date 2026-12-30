package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class CortexRuntimeLeaseTest {
    @Test fun onlyActualOwnersHoldLease() {
        val lease=CortexRuntimeLease()
        assertFalse(lease.update(0,0))
        assertTrue(lease.update(0,1)) // installation/preparation
        assertTrue(lease.update(1,1))
        assertTrue(lease.update(1,0)) // terminal
        assertFalse(lease.update(0,0))
    }
    @Test fun stoppedOwnersCannotRestartOnCleanup() {
        val lease=CortexRuntimeLease()
        assertTrue(lease.update(2,1))
        lease.stop()
        assertFalse(lease.update(1,1))
        assertFalse(lease.update(0,1))
        assertFalse(lease.update(0,0))
        assertTrue(lease.update(0,1)) // new explicit operation
    }
}
