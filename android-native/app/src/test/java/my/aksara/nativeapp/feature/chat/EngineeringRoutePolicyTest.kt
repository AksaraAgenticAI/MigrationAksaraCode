package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class EngineeringRoutePolicyTest {
    @Test fun engineeringStartsOnTheCodingAgentAndOnlyTypedGeneralJobsUseTheGeneralAgent(){
        assertEquals(EngineeringRoutePolicy.Engine.OPENCODE,EngineeringRoutePolicy.preferred())
        assertEquals(EngineeringRoutePolicy.Engine.HERMES,EngineeringRoutePolicy.preferred(generalPurposeTask=true))
    }
    @Test fun fallbackOnlyBeforeStartAndNotAcrossPinnedSession(){
        val o=EngineeringRoutePolicy.Engine.OPENCODE
        val h=EngineeringRoutePolicy.Engine.HERMES
        assertEquals(h,EngineeringRoutePolicy.select(o,setOf(h)))
        assertNull(EngineeringRoutePolicy.select(o,setOf(h),pinned=o))
        assertNull(EngineeringRoutePolicy.select(o,setOf(h),requirePreferred=true))
        assertEquals(h,EngineeringRoutePolicy.select(o,setOf(o,h),pinned=h))
        assertNull(EngineeringRoutePolicy.select(o,emptySet()))
    }

    @Test fun hermesProtocolKeepsPromptOutOfArgvAndRejectsInvalidExit(){
        val args=EngineeringRoutePolicy.hermesStreamArgs("/home/work space","session-1")
        assertEquals(listOf("--in","/home/work space","chat","--oneshot","--format","stream-json","--query-file","-","--resume","session-1"),args)
        assertFalse(EngineeringRoutePolicy.hermesStreamArgs("").contains("--resume"))
        assertTrue(EngineeringRoutePolicy.completedHermesResult(0))
        assertFalse(EngineeringRoutePolicy.completedHermesResult("0"))
        assertFalse(EngineeringRoutePolicy.completedHermesResult(null))
        assertFalse(EngineeringRoutePolicy.completedHermesResult(1))
        assertTrue(runCatching{EngineeringRoutePolicy.hermesStreamArgs("","-- bad")}.isFailure)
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
