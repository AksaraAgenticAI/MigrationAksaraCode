package my.aksara.nativeapp
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
class AksaraWidgetSnapshotTest {
    private val first=LocalDate.of(2026,12,25)
    private val timetable=WidgetPrayer("SGR01",mapOf(first to listOf("05:58","13:12","16:35","19:07","20:22"),
        first.plusDays(1) to listOf("05:59","13:13","16:36","19:08","20:23")))
    private fun at(day:LocalDate,hour:Int,minute:Int)=day.atTime(hour,minute).atZone(WidgetPrayer.malaysia)
    @Test fun cacheAgeFailsClosed(){
        val age=AksaraWidgetSnapshot.MAX_WEATHER_AGE;val now=age*2
        assertTrue(AksaraWidgetSnapshot.fresh(now,now-1,age))
        assertFalse(AksaraWidgetSnapshot.fresh(now,0,age))
        assertFalse(AksaraWidgetSnapshot.fresh(now,now+1,age))
        assertFalse(AksaraWidgetSnapshot.fresh(now,now-age-1,age))
    }
    @Test fun marksTheNextPrayerAndTheOneAfterIt(){
        val now=timetable.at(at(first,14,0))!!
        assertEquals("Asar" to "16:35",now.next!!.name to now.next!!.time)
        assertEquals("Maghrib",now.after!!.name)
        // At its own time a prayer is no longer the next one.
        assertEquals("Maghrib",timetable.at(at(first,16,35))!!.next!!.name)
    }
    @Test fun afterIsyakTheNextIsTomorrowsSubuh(){
        val now=timetable.at(at(first,21,0))!!
        assertEquals("Subuh" to "05:59",now.next!!.name to now.next!!.time)
        assertEquals("05:58",now.today.first())
        assertNull(timetable.at(at(first.plusDays(1),21,0))!!.next)
    }
    @Test fun theDayIsMalaysiasAndAnUnknownDayShowsNothing(){
        // 16:30 UTC on the 25th is already the 26th in Malaysia.
        assertEquals("05:59",timetable.at(ZonedDateTime.of(2026,12,25,16,30,0,0,ZoneOffset.UTC))!!.today.first())
        assertNull(timetable.at(at(first.plusDays(2),8,0)))
    }
    @Test fun survivesStorageAndRejectsDamage(){
        assertEquals(timetable,WidgetPrayer.parse(timetable.json()))
        assertNull(WidgetPrayer.parse(null));assertNull(WidgetPrayer.parse("{}"))
        assertNull(WidgetPrayer.parse("""{"zone":"SGR01","days":{"2026-12-25":"05:58,99:99,16:35,19:07,20:22"}}"""))
    }
}
