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
}
