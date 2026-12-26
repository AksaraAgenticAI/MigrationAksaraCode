package my.aksara.nativeapp.feature.prayer

import java.time.LocalDate
import java.time.ZonedDateTime
import my.aksara.nativeapp.WidgetPrayer
import org.junit.Assert.*
import org.junit.Test

class PrayerTest {
    private val day=LocalDate.of(2026,12,26)
    private val table=WidgetPrayer("SGR01",mapOf(day to listOf("05:58","13:12","16:35","19:07","20:22"),day.plusDays(1) to listOf("05:59","13:13","16:36","19:08","20:23")))
    private fun at(hour:Int,minute:Int,second:Int=0):ZonedDateTime=day.atTime(hour,minute,second).atZone(WidgetPrayer.malaysia)
    private val on=PrayerChoice(enabled=true)

    @Test fun nothingIsAnnouncedUntilItIsTurnedOn() {
        assertFalse(PrayerChoice().enabled)
        assertNull(nextPrayerEvent(table,PrayerChoice(),at(5,0)))
    }
    @Test fun theNextPrayerFollowsTheOneThatHasBegun() {
        assertEquals(PrayerEvent(0,at(5,58),false),nextPrayerEvent(table,on,at(5,0)))
        assertEquals("the moment itself has passed",PrayerEvent(1,at(13,12),false),nextPrayerEvent(table,on,at(5,58)))
        assertEquals("after Isyak comes tomorrow",PrayerEvent(0,at(5,59).plusDays(1),false),nextPrayerEvent(table,on,at(20,22)))
        assertNull("no time is made up beyond the timetable",nextPrayerEvent(table,on,at(20,23).plusDays(1)))
    }
    @Test fun aPrayerThatIsOffIsPassedOverWithItsReminder() {
        val choice=on.with(1,PrayerMode.OFF).copy(early=true)
        assertEquals(PrayerEvent(2,at(16,25),true),nextPrayerEvent(table,choice,at(6,0)))
        assertEquals(PrayerEvent(2,at(16,35),false),nextPrayerEvent(table,choice,at(16,25)))
        assertEquals(listOf(PrayerMode.SOUND,PrayerMode.OFF),choice.modes.take(2))
    }
    @Test fun theClockOfAnotherCountryDoesNotMoveAPrayer() {
        val london=at(5,0).withZoneSameInstant(java.time.ZoneId.of("Europe/London"))
        assertEquals(at(5,58).toInstant(),nextPrayerEvent(table,on,london)!!.at.toInstant())
    }
    @Test fun theQiblaIsKnownFromAnywhere() {
        assertEquals("Kuala Lumpur",292.5,QiblaMath.bearing(3.139,101.6869),.3)
        assertEquals("Jakarta",295.1,QiblaMath.bearing(-6.2088,106.8456),.3)
        assertEquals("London",119.0,QiblaMath.bearing(51.5074,-.1278),.3)
        assertEquals(6974.0,QiblaMath.distanceKm(3.139,101.6869),40.0)
        assertEquals(0.0,QiblaMath.distanceKm(QiblaMath.KAABA_LATITUDE,QiblaMath.KAABA_LONGITUDE),.01)
    }
    @Test fun theNeedleTakesTheShortWayRound() {
        assertEquals(20f,QiblaMath.turn(350f,10f),.01f)
        assertEquals(-20f,QiblaMath.turn(10f,350f),.01f)
        assertEquals(-20f,QiblaMath.turn(370f,350f),.01f)
        assertEquals(0f,QiblaMath.turn(-67.5f,292.5f),.01f)
    }
    @Test fun aTremblingHandDoesNotFlicker() {
        val facing=QiblaFacing()
        assertFalse(facing.update(4f))
        assertTrue(facing.update(-2f));assertTrue(facing.update(6f))
        assertFalse(facing.update(8f));assertFalse(facing.update(5f))
    }
}
