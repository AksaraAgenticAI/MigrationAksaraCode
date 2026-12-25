package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class EngineeringRoutePolicyTest {
    @Test fun onlyAStoppedStepAndAnIntegerZeroFinishATurn(){
        assertTrue(EngineeringRoutePolicy.completedOpenCodeStep("stop"))
        for(reason in listOf("","tool-calls","length","error"))assertFalse(reason,EngineeringRoutePolicy.completedOpenCodeStep(reason))
        assertTrue(EngineeringRoutePolicy.completedExit(0))
        for(code in listOf("0",null,1,false,0L))assertFalse("$code",EngineeringRoutePolicy.completedExit(code))
    }

    @Test fun receiptMustMatchPinnedSessionAndAdmission(){
        val identity=EngineeringReceiptIdentity("job","session-1")
        assertFalse(identity.accepts("session-1"))
        assertTrue(identity.bind("job","session-1"))
        assertTrue(identity.ownsSession("session-1"))
        assertFalse(identity.ownsSession("session-2"))
        assertFalse(identity.accepts("session-1"))
        assertTrue(identity.admit("job","session-1","admission-1"))
        assertTrue(identity.accepts("job","session-1","admission-1"))
        assertFalse(identity.accepts("job","session-1","admission-2"))
        assertFalse(identity.accepts("foreign","session-1","admission-1"))
        assertFalse(identity.accepts("session-2"))
        assertFalse(identity.bind("job","session-2"))
        assertFalse(identity.accepts("session-1"))
    }
    @Test fun missingOrForeignAdmissionCannotBeRepairedByLaterReceipt(){
        val identity=EngineeringReceiptIdentity("job")
        assertFalse(identity.admit("job","session-1","admission-1"))
        assertFalse(identity.bind("job","session-1"))
        assertFalse(identity.admit("job","session-1","admission-1"))
        assertFalse(identity.accepts("session-1"))
    }
}
