package my.aksara.nativeapp

import my.aksara.nativeapp.feature.today.TodayParsers
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PhaseThreeReliabilityTest {
    private val day=LocalDate.of(2026,12,2)
    private val valid="""{"zone":"SGR01","aksaraSource":"JAKIM melalui Solat.my","prayerTime":[{"date":"2026-12-02","fajr":"05:48:00","dhuhr":"13:00:00","asr":"16:21:00","maghrib":"18:58:00","isha":"20:10:00"}]}"""
    @Test fun isoDateAndSourceAreRetained() {
        val row=TodayParsers.prayer(valid,"SGR01",day)
        assertEquals(day,row.date)
        assertEquals("JAKIM melalui Solat.my",row.source)
        assertNull(row.nextDaySubuh)
    }
    @Test fun wrongZoneAndMissingDateAreRejected() {
        assertTrue(runCatching{TodayParsers.prayer(valid,"SGR02",day)}.isFailure)
        assertTrue(runCatching{TodayParsers.prayer(valid.replace("2026-12-02",""),"SGR01",day)}.isFailure)
    }
    @Test fun zoneParserRejectsIncidentalCodesInErrorText() {
        assertTrue(runCatching{TodayParsers.zone("""{"error":"SGR01 is unavailable"}""")}.isFailure)
        assertEquals("SGR01",TodayParsers.zone("""{"data":{"zone":{"code":"sgr01"}}}"""))
    }
}
