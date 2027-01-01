package my.aksara.nativeapp.core.network

import java.time.ZonedDateTime
import java.util.TimeZone
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UserClockTest {
    private fun at(text:String)=UserClock.note(ZonedDateTime.parse(text))

    @Test fun theNoteNamesThePartOfTheDayForAGreeting() {
        val night=at("2027-01-01T22:15+08:00[Asia/Kuala_Lumpur]")
        assertTrue(night,night.contains("Friday, 1 January 2027, 22:15, night (Malay: malam)"))
        assertTrue(night.contains("every greeting"))
        assertTrue(at("2027-01-01T08:00+08:00[Asia/Kuala_Lumpur]").contains("(Malay: pagi)"))
        assertTrue(at("2027-01-01T12:30+08:00[Asia/Kuala_Lumpur]").contains("(Malay: tengah hari)"))
        assertTrue(at("2027-01-01T17:00+08:00[Asia/Kuala_Lumpur]").contains("(Malay: petang)"))
        assertTrue(at("2027-01-01T02:00+08:00[Asia/Kuala_Lumpur]").contains("masih gelap"))
    }

    @Test fun aChatCarriesTheZoneOfThePhoneAndOtherWorkDoesNot() {
        val before=TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
            val chat=NativeRequestPolicy.prepare(JSONObject().put("question","hai"))
            assertEquals("chat",chat.getJSONObject("nativePlan").getString("purpose"))
            assertEquals("Europe/London",chat.getString("timeZone"))
            assertTrue(UserClock.note().contains("(Europe/London)"))
            assertFalse(NativeRequestPolicy.prepare(JSONObject().put("question","hai").put("summarize",true)).has("timeZone"))
        } finally { TimeZone.setDefault(before) }
    }
}
