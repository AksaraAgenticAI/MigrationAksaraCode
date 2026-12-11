package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class EngineeringRoutePolicyTest {
    @Test fun distinguishesEngineeringAndGeneralTasks(){
        assertEquals(EngineeringRoutePolicy.Engine.OPENCODE,EngineeringRoutePolicy.preferred("debug Kotlin compiler"))
        assertEquals(EngineeringRoutePolicy.Engine.HERMES,EngineeringRoutePolicy.preferred("summarize local notes"))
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
}
