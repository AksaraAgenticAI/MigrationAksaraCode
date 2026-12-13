package my.aksara.nativeapp.feature.today

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class OfficialWeatherWarningTest {
    private val now=Instant.parse("2026-12-13T23:10:00Z")
    private val fixture="""{"type":"FeatureCollection","features":[{"geometry":{"type":"Polygon","coordinates":[
        [[-96,30],[-95,30],[-95,31],[-96,31],[-96,30]],
        [[-95.2,30.1],[-95.1,30.1],[-95.1,30.2],[-95.2,30.2],[-95.2,30.1]]]},
        "properties":{"id":"urn:oid:1","senderName":"NWS Test","event":"Flash Flood Warning",
        "status":"Actual","messageType":"Alert","severity":"Severe","category":"Met",
        "urgency":"Immediate","certainty":"Observed","instruction":"Example instructions",
        "sent":"2026-12-13T17:02:00-06:00","effective":"2026-12-13T17:02:00-06:00",
        "onset":"2026-12-13T17:02:00-06:00","expires":"2026-12-13T17:45:00-06:00",
        "ends":"2026-12-13T17:30:00-06:00"}}]}"""
    private fun parse(text:String=fixture,lat:Double=30.5,lon:Double=-95.5,time:Instant=now)=
        OfficialWeatherWarning.parse(text,lat,lon,200.0,time)
    @Test fun actualSevereWarningsOnly(){
        assertTrue(parse().single().flood)
        assertFalse(parse(fixture.replace("Flash Flood","Tornado")).single().flood)
        for((key,value) in mapOf("status" to "Test","messageType" to "Cancel","severity" to "Minor",
            "event" to "Flood Watch","category" to "Other","onset" to "invalid","senderName" to "Untrusted")){
            val root=JSONObject(fixture)
            root.getJSONArray("features").getJSONObject(0).getJSONObject("properties").put(key,value)
            assertTrue(key,parse(root.toString()).isEmpty())
        }
    }
    @Test fun rejectsOutsideHoleBoundaryAndZoneOnly(){
        assertTrue(parse(lat=29.0).isEmpty())
        assertTrue(parse(lat=30.15,lon=-95.15).isEmpty())
        assertTrue(parse(lon=-95.0001).isEmpty())
        assertTrue(parse(fixture.replace("Polygon","Point")).isEmpty())
    }
    @Test fun bothExpiryAndEarlierEndEnforced(){
        assertTrue(parse(time=now.minusSeconds(481)).isEmpty())
        assertTrue(parse(time=now.plusSeconds(1200)).isEmpty())
        assertTrue(parse(fixture.replace("17:45","17:09")).isEmpty())
    }
}
