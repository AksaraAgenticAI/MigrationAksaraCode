package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class SaraCalendarProjectionTest {
    @Test fun upcomingUsesActualWindow(){
        val now=1_000_000L
        val near=SaraCalendarProjection.Event(1,now+60_000,now+120_000,false)
        val far=SaraCalendarProjection.Event(2,now+31*60_000,now+32*60_000,false)
        assertEquals(near,SaraCalendarProjection.upcoming(listOf(far,near),now))
        assertNull(SaraCalendarProjection.upcoming(listOf(far),now))
    }
    @Test fun changeRequiresSameNonRecurringEvent(){
        val old=SaraCalendarProjection.Event(1,100,200,false)
        val moved=old.copy(begin=150,end=250)
        assertEquals(listOf(moved),SaraCalendarProjection.changed(mapOf(1L to old),listOf(moved)))
        assertTrue(SaraCalendarProjection.changed(emptyMap(),listOf(moved)).isEmpty())
        assertTrue(SaraCalendarProjection.changed(mapOf(1L to old),listOf(moved.copy(recurring=true))).isEmpty())
        assertTrue(SaraCalendarProjection.changed(mapOf(1L to old),listOf(old)).isEmpty())
    }
}
