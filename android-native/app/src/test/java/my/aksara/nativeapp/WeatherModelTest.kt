package my.aksara.nativeapp

import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import my.aksara.nativeapp.feature.today.*
import my.aksara.nativeapp.feature.weather.*
import org.junit.Assert.*
import org.junit.Test

class WeatherModelTest {
    private fun hour(time:String,celsius:Double=30.0,wind:Double?=null,uv:Double?=null)=TodayForecastHour(time,celsius,celsius,70,20,windKmh=wind,uv=uv)
    private val days=listOf("2026-12-23","2026-12-24","2026-12-25")
    private val timeline=ForecastTimeline(TodayForecast(days.take(2).flatMap{d->(0..23).map{hour("%sT%02d:00".format(d,it),20.0+it)}},
        days.map{TodayForecastDay(it,33.0,24.0,40)},28_800))
    private fun scene(code:Int?,minute:Int=720,day:Boolean?=null,wind:Double?=null,from:Int?=null,rain:Double?=null)=
        weatherScene(code,minute,day,"2026-12-23T07:00","2026-12-23T19:00",wind,from,rain)

    @Test fun onlyReportedWaterFalls(){
        listOf(0,1,3,45,null,-1).forEach{assertEquals(0f,scene(it,rain=4.0).rain,0f)}
        assertTrue(scene(65).rain>scene(61).rain);assertTrue(scene(61,rain=8.0).rain>=1f)
        assertEquals(0f,scene(73).rain,0f);assertTrue(scene(73).snow>0f);assertTrue(scene(95).thunder);assertEquals(1f,scene(45).fog,0f)
        assertEquals(SkyCondition.UNKNOWN,scene(null).condition)
    }
    @Test fun sunFollowsTheReportedDay(){
        val noon=scene(0,13*60);assertEquals(1f,noon.daylight,0f);assertEquals(1f,noon.sunHeight,.001f);assertEquals(.5f,noon.sunX,.001f)
        assertEquals(0f,scene(0,2*60).daylight,0f);assertEquals(0f,scene(0,720,day=false).daylight,0f)
        assertEquals(0f,scene(0,7*60).sunHeight,.001f)
    }
    @Test fun windLeansAwayFromWhereItComes(){
        assertTrue(scene(0,wind=30.0,from=270).drift>.4f);assertTrue(scene(0,wind=30.0,from=90).drift< -.4f)
        assertEquals(0f,scene(0).drift,0f);assertEquals(1f,scene(0,wind=200.0,from=270).wind,0f)
    }
    @Test fun nowUsesThePlacesClockAndExpires(){
        assertEquals(14,timeline.nowIndex(Instant.parse("2026-12-23T06:59:00Z")))
        assertNull(timeline.nowIndex(Instant.parse("2026-12-30T06:00:00Z")))
    }
    @Test fun daysOpenAtTheSameHourAndTodayAtNow(){
        assertEquals(24..47,timeline.hoursOf("2026-12-24"))
        assertEquals(24+9,timeline.openDay(1,9,14));assertEquals(14,timeline.openDay(0,30,14))
        assertNull(timeline.openDay(2,9,14));assertNull(timeline.openDay(9,9,14))
        assertEquals(1,timeline.dayOf(30));assertEquals(-1,timeline.dayOf(400))
    }
    @Test fun scrubbingIsClampedToTheDay(){
        assertEquals(24,scrubIndex(-40f,230f,24..47));assertEquals(47,scrubIndex(999f,230f,24..47))
        assertEquals(34,scrubIndex(100f,230f,24..47));assertEquals(24,scrubIndex(10f,0f,24..47))
    }
    @Test fun metricsExistOnlyWithRealSamples(){
        val old=listOf(hour("a"),hour("b"))
        assertEquals(listOf(WeatherMetric.TEMPERATURE,WeatherMetric.RAIN,WeatherMetric.HUMIDITY),availableMetrics(old))
        assertTrue(WeatherMetric.WIND in availableMetrics(listOf(hour("a",wind=1.0),hour("b",wind=2.0))))
        assertEquals(28.0 to 32.0,WeatherMetric.TEMPERATURE.bounds(listOf(30.0,30.0)))
    }
    @Test fun dayNames(){
        val today=LocalDate.parse("2026-12-23")
        assertEquals("Today",dayLabel("2026-12-23",today,Locale.ENGLISH,"Today"));assertEquals("Thu",dayLabel("2026-12-24",today,Locale.ENGLISH,"Today"));assertEquals("?",dayLabel("?",today,Locale.ENGLISH,"Today"))
    }
    @Test fun parserReadsExtendedFieldsAndStillAcceptsAnOlderCache(){
        val core=""""time":["2026-12-23T00:00","2026-12-23T01:00"],"temperature_2m":[27,28],"apparent_temperature":[30,31],"relative_humidity_2m":[80,81],"precipitation_probability":[10,20]"""
        val daily=""""time":["2026-12-23"],"temperature_2m_max":[33],"temperature_2m_min":[24],"precipitation_probability_max":[60]"""
        val old=TodayDetailParsers.forecast("""{"hourly":{$core},"daily":{$daily}}""")
        assertNull(old.hours[0].uv);assertNull(old.hours[0].isDay);assertNull(old.days[0].sunrise);assertNull(old.utcOffsetSeconds)
        val new=TodayDetailParsers.forecast("""{"utc_offset_seconds":28800,"hourly":{$core,"weather_code":[61,null],"is_day":[0,1],"uv_index":[0,1.5],"wind_speed_10m":[4,5]},"daily":{$daily,"sunrise":["2026-12-23T07:01"]}}""",168)
        assertEquals(61,new.hours[0].code);assertNull(new.hours[1].code);assertEquals(false,new.hours[0].isDay);assertEquals(1.5,new.hours[1].uv!!,0.0)
        assertEquals("2026-12-23T07:01",new.days[0].sunrise);assertEquals(28800,new.utcOffsetSeconds)
    }
}
