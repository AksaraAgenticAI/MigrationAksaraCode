package my.aksara.nativeapp.feature.explore

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.feature.chat.ExploreContent
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExploreAdvancedDeviceTest{
    @Test fun persistsLearningAndWorldAndReadsSameSavedContent()=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val keys=listOf("classroom","inquiry","events","thermal")
        val prior=keys.associateWith{ExploreStore.read(context,it)}
        try{
            val teaching=Classroom("Gravity").request()
            val taught=teaching.receive(JSONObject().put("token",teaching.token).put("role","TEACHER")
                .put("content","Free fall lesson").put("question","What falls first?").toString())
            ExploreStore.save(context,"classroom",taught.save())
            assertEquals(taught,Classroom.restore(ExploreStore.read(context,"classroom")))
            val inquiry=Inquiry("5","10").predict("Both").observe("Same time").explain("No air")
            ExploreStore.save(context,"inquiry",inquiry.save())
            assertTrue(ExploreContent.read(context,"learning","classroom").text.contains("Free fall lesson"))
            assertTrue(ExploreContent.read(context,"learning","inquiry").text.contains("Same time"))
            val now=System.currentTimeMillis()
            val raw="""{"features":[{"id":"sample","geometry":{"type":"Point","coordinates":[101,3,10]},"properties":{"type":"earthquake","time":$now,"mag":3.2,"place":"Fixture region"}}]}"""
            val snapshot=WorldSnapshot(now,1,raw)
            ExploreStore.save(context,"events",snapshot.save())
            val restored=WorldSnapshot.restore(ExploreStore.read(context,"events"))
            assertEquals(snapshot.events,restored.events)
            val read=ExploreContent.read(context,"world","")
            assertTrue(read.found)
            assertTrue(read.text.contains("Fixture region")&&read.text.contains("Shallow"))
            val date=java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
            val thermal=WorldThermal.parse("latitude,longitude,acq_date,acq_time,confidence,frp\n3.1,101.2,$date,0,n,10",now)
            ExploreStore.save(context,"thermal",thermal.save())
            assertEquals(thermal,WorldThermal.restore(ExploreStore.read(context,"thermal")))
            val thermalRead=ExploreContent.read(context,"world","thermal")
            assertTrue(thermalRead.found&&thermalRead.text.contains("not confirmed fires"))
            assertFalse(thermalRead.text.contains("101.2"))
            val rings=context.assets.open("world/ne_110m_land.geojson").bufferedReader().use{WorldLand.rings(it.readText())}
            assertTrue(rings.size>=127&&rings.sumOf{it.size}>5000)
        }finally{prior.forEach{(k,v)->ExploreStore.save(context,k,v)}}
    }
}
