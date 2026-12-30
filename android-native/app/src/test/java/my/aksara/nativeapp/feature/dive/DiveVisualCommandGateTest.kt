package my.aksara.nativeapp.feature.dive

import org.junit.Assert.*
import org.junit.Test

class DiveVisualCommandGateTest {
    private fun claimed(): DiveVisualCommandGate = DiveVisualCommandGate("action-a").also {
        assertTrue(it.observe(10))
        assertTrue(it.freshProof(20))
        assertTrue(it.claim("action-a"))
    }

    @Test fun actualSequenceRequiresStrictlyNewerFramesAfterMatchingCompletion() {
        val gate = DiveVisualCommandGate("action-a")
        assertFalse(gate.claim("action-a"))
        assertFalse(gate.observe(-1))
        assertTrue(gate.observe(10))
        assertFalse(gate.observe(11))
        assertFalse(gate.freshProof(10))
        assertFalse(gate.freshProof(9))
        assertTrue(gate.freshProof(20))
        assertFalse(gate.freshProof(21))
        assertFalse(gate.claim("wrong"))
        assertTrue(gate.claim("action-a"))
        assertFalse(gate.claim("action-a"))
        assertFalse(gate.postProof("action-a", 30))
        assertFalse(gate.acknowledge("wrong", true, 25))
        assertTrue(gate.acknowledge("action-a", true, 25))
        assertFalse(gate.acknowledge("action-a", true, 25))
        assertFalse(gate.postProof("action-a", 20))
        assertFalse(gate.postProof("action-a", 24)) // newer than preflight, before completion
        assertFalse(gate.postProof("wrong", 30))
        assertTrue(gate.postProof("action-a", 25))
        assertFalse(gate.postProof("action-a", 26))
        assertFalse(gate.claim("action-a"))
    }

    @Test fun canceledCallbackCannotBecomeSuccessfulByLateCompletion() {
        val gate = claimed()
        assertTrue(gate.acknowledge("action-a", false, 25))
        assertFalse(gate.acknowledge("action-a", true, 26))
        assertFalse(gate.postProof("action-a", 30))
        assertFalse(gate.claim("action-a"))
    }

    @Test fun invalidCallbackClockIsTerminal() {
        val gate = claimed()
        assertFalse(gate.acknowledge("action-a", true, 19))
        assertFalse(gate.acknowledge("action-a", true, 30))
        assertFalse(gate.postProof("action-a", 31))
    }

    @Test fun equalTimestampsCannotProvidePostProof() {
        val gate = claimed()
        assertTrue(gate.acknowledge("action-a", true, 20))
        assertFalse(gate.postProof("action-a", 20))
        assertTrue(gate.postProof("action-a", 21))
    }
}
