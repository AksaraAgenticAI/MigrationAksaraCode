package my.aksara.nativeapp.feature.today

import org.junit.Assert.*
import org.junit.Test

class TodayAreaPolicyTest {
    @Test fun resolvesMostUsefulNonblankArea() {
        assertEquals("Simpang Ampat",TodayAreaPolicy.label(" ", "Simpang Ampat","Penang"))
        assertEquals("Penang",TodayAreaPolicy.label(null,null,null,"Penang"))
        assertNull(TodayAreaPolicy.label(null," "))
    }
    @Test fun retriesMissingNameAndRespectsRefresh() {
        val last=1000L
        assertFalse(TodayAreaPolicy.shouldResolve(null,last,last+60_000L,false,false))
        assertTrue(TodayAreaPolicy.shouldResolve(null,last,last+300_000L,false,false))
        assertFalse(TodayAreaPolicy.shouldResolve("Area",last,last+300_000L,false,false))
        assertTrue(TodayAreaPolicy.shouldResolve("Area",last,last+300_000L,true,false))
        assertTrue(TodayAreaPolicy.shouldResolve("Area",last,last+1,false,true))
        assertTrue(TodayAreaPolicy.shouldResolve(null,0,last,false,false))
    }
}
