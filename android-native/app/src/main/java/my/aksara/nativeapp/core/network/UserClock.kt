package my.aksara.nativeapp.core.network

import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The time where the person is, in words. A bare "22:15" makes a model guess a greeting, so the part of the day is named.
 * The gateway says the same from the zone that the request carries: clockNote() in lib/native-prompt.js.
 */
internal object UserClock {
    fun zone():ZoneId=runCatching{ZoneId.systemDefault()}.getOrDefault(ZoneId.of("Asia/Kuala_Lumpur"))
    /** The name that goes with a request. Only a named region or an offset, as the gateway checks it. */
    fun zoneId():String=zone().id

    fun part(hour:Int)=when(hour){in 0..4->"late night, before dawn";in 5..11->"morning";in 12..13->"midday";in 14..18->"afternoon";else->"night"}
    private fun malay(hour:Int)=when(hour){in 0..4->"awal pagi, masih gelap";in 5..11->"pagi";in 12..13->"tengah hari";in 14..18->"petang";else->"malam"}

    fun note(now:ZonedDateTime=ZonedDateTime.now(zone())):String="Current time where the user is ("+now.zone.id+"): "+
        now.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm",Locale.ENGLISH))+", "+part(now.hour)+" (Malay: "+malay(now.hour)+")."+
        " Use it for date, day and time questions, and let every greeting or mention of the time of day agree with it, whatever an earlier message said. Do not bring it up otherwise."
}
