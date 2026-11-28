package my.aksara.nativeapp
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
class AksaraWidgetSnapshotTest {
    @Test fun cacheAgeFailsClosed(){
        val now=2_000_000L
        assertTrue(AksaraWidgetSnapshot.fresh(now,now-1,AksaraWidgetSnapshot.MAX_WEATHER_AGE))
        assertFalse(AksaraWidgetSnapshot.fresh(now,0,AksaraWidgetSnapshot.MAX_WEATHER_AGE))
        assertFalse(AksaraWidgetSnapshot.fresh(now,now+1,AksaraWidgetSnapshot.MAX_WEATHER_AGE))
        assertFalse(AksaraWidgetSnapshot.fresh(now,now-AksaraWidgetSnapshot.MAX_WEATHER_AGE-1,AksaraWidgetSnapshot.MAX_WEATHER_AGE))
    }
    @Test fun prayerDayUsesMalaysiaTime(){
        val before=Instant.parse("2026-11-27T15:59:59Z").toEpochMilli()
        val after=Instant.parse("2026-11-27T16:00:00Z").toEpochMilli()
        assertFalse(AksaraWidgetSnapshot.sameDay(after,before))
        assertTrue(AksaraWidgetSnapshot.sameDay(after,after+1000))
    }
}
