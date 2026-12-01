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
    @Test fun explicitMonthEpochFallbackValidatesDateAndZone() {
        val day=LocalDate.of(2026,12,2)
        val zone=java.time.ZoneId.of("Asia/Kuala_Lumpur")
        fun epoch(d:LocalDate,hour:Int)=d.atTime(hour,0).atZone(zone).toEpochSecond()
        fun row(d:LocalDate)=org.json.JSONObject().put("day",d.dayOfMonth).put("hijri","1448-06-22")
            .put("fajr",epoch(d,6)).put("dhuhr",epoch(d,13)).put("asr",epoch(d,16))
            .put("maghrib",epoch(d,19)).put("isha",epoch(d,20))
        val raw=org.json.JSONObject().put("zone","SGR01").put("year",2026).put("month_number",12)
            .put("prayers",org.json.JSONArray().put(row(day)).put(row(day.plusDays(1))))
        val normalized=TodayParsers.normalizePrayerPayload(raw.toString(),"SGR01",day)
        val parsed=TodayParsers.prayer(normalized,"SGR01",day)
        assertEquals(day,parsed.date)
        assertEquals("06:00",parsed.nextDaySubuh)
        assertTrue(runCatching{TodayParsers.normalizePrayerPayload(raw.toString(),"SGR02",day)}.isFailure)
        assertTrue(runCatching{TodayParsers.normalizePrayerPayload(raw.toString(),"SGR01",day.minusMonths(1))}.isFailure)
        raw.getJSONArray("prayers").getJSONObject(0).put("fajr",epoch(day.minusDays(1),6))
        assertTrue(runCatching{TodayParsers.normalizePrayerPayload(raw.toString(),"SGR01",day)}.isFailure)
    }
    @Test fun zoneParserRejectsIncidentalCodesInErrorText() {
        assertTrue(runCatching{TodayParsers.zone("""{"error":"SGR01 is unavailable"}""")}.isFailure)
        assertEquals("SGR01",TodayParsers.zone("""{"data":{"zone":{"code":"sgr01"}}}"""))
    }
}
