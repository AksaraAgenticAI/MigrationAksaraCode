package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PublicUsageTest {
    private val week="""{"version":1,"summary":{"since":"2026-11-02","week":{"start":"2026-12-28","answers":4100,"pictures":90,"phones":320},"total":{"answers":52000,"pictures":90}}}"""
    private fun parse(json:String)=PublicUsage.parse(JSONObject(json))

    @Test fun onlyWhatWasCountedIsShown(){
        val usage=parse(week)!!
        assertEquals(listOf("Phones 320 null","Answers 4,100 52000","Pictures 90 90"),
            usage.rows.map{PublicUsage.name(it.kind){english,_->english}+" "+PublicUsage.count(it.week)+" "+it.total})
        assertEquals("28 Dec – 3 Jan",usage.days("en"))
        assertEquals("Telefon",PublicUsage.name(PublicUsage.Kind.PHONES){_,malay->malay})
    }
    @Test fun zerosAndPreviousWeekSurvive(){
        val live=parse("""{"version":1,"summary":{"week":{"start":"2027-01-04","answers":0,"phones":1},"previous":{"start":"2026-12-28","answers":19},"total":{"answers":19}}}""")!!
        assertEquals(PublicUsage.Row(PublicUsage.Kind.ANSWERS,0L,19L,19L),live.rows.last())
    }
    @Test fun nothingToShowIsNothing(){
        for(json in listOf("{}","""{"version":1,"summary":null}""","""{"version":2,"summary":{"week":{"start":"2026-12-28","answers":40}}}""",
            """{"version":1,"summary":{"week":{"start":"2026-12-28"},"total":{}}}""","""{"version":1,"summary":{"week":{"start":"soon","answers":40}}}"""))assertNull(json,parse(json))
    }
    @Test fun theReadCarriesNothingOfThisPhoneAndAFailureIsSilent()=MockWebServer().use{server->
        server.enqueue(MockResponse().setBody(week))
        server.enqueue(MockResponse().setResponseCode(503).setBody("{}"))
        server.enqueue(MockResponse().setBody("<html>"))
        server.enqueue(MockResponse().setBody("x".repeat(9000)))
        val origin=server.url("/").toString()
        runBlocking{
            assertNotNull(PublicUsage.read(origin,OkHttpClient()))
            repeat(3){assertNull(PublicUsage.read(origin,OkHttpClient()))}
        }
        val sent=server.takeRequest()
        assertEquals("GET",sent.method);assertEquals("/.netlify/functions/aksara-public-usage",sent.path);assertEquals(0L,sent.bodySize)
        assertTrue(sent.headers.names().toString(),sent.headers.names().map{it.lowercase()}.all{it in setOf("host","connection","accept-encoding","user-agent")})
    }
}
