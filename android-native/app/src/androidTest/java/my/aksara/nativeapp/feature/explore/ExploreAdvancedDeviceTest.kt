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
    @Test fun namedAndSelectedWorkspaceReadersNeverReturnUnselectedContent()=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val keys=listOf("office","timeline","video","learning","lesson","attempt","classroom","inquiry")
        val legacy=keys.associateWith{ExploreStore.read(context,it)}
        val files=listOf("explore-video-projects.json","explore-learning-library.json").map{java.io.File(context.noBackupFilesDir,it)}
        val prior=files.associateWith{if(it.isFile)it.readBytes() else null}
        try{
            // The saved workbook contains two distinct sheets; empty selector returns only active one.
            val office=OfficeDraft.book(listOf(
                OfficeSheet("Income",OfficeGrid.encode(listOf(listOf("Fixture income")))),
                OfficeSheet("Expenses",OfficeGrid.encode(listOf(listOf("Fixture expenses"))))),0)
            ExploreStore.save(context,"office",office.saved())
            val sheets=ExploreContent.read(context,"office","worksheets")
            assertTrue(sheets.found&&sheets.text.contains("Income")&&sheets.text.contains("Expenses"))
            assertFalse(sheets.text.contains("Fixture expenses"))
            val selected=ExploreContent.read(context,"office","")
            assertTrue(selected.text.contains("Fixture income"));assertFalse(selected.text.contains("Fixture expenses"))
            val exact=ExploreContent.read(context,"office","sheet:Expenses")
            assertTrue(exact.found&&exact.text.contains("Fixture expenses"));assertFalse(exact.text.contains("Fixture income"))

            val first=VideoProject(name="Fixture Alpha");val second=VideoProject(name="Fixture Beta")
            VideoProjectStore.save(context,VideoCatalog(second.id,listOf(first,second)))
            val projects=ExploreContent.read(context,"video","projects")
            assertTrue(projects.found&&projects.text.contains("Fixture Alpha")&&projects.text.contains("Fixture Beta"))
            val active=ExploreContent.read(context,"video","timeline")
            assertTrue(active.found&&active.text.contains("Fixture Beta"));assertFalse(active.text.contains("Fixture Alpha"))
            val alpha=ExploreContent.read(context,"video","project:Fixture Alpha")
            assertTrue(alpha.found&&alpha.text.contains("Fixture Alpha"));assertFalse(alpha.text.contains("content://"))
            assertFalse(ExploreContent.read(context,"video","project:missing").found)

            val study=LearningLibrary().import("Fixture mathematics notes","Mathematics").import("Fixture physics notes","Physics")
            LearningLibraryStore.save(context,study)
            val labels=ExploreContent.read(context,"learning","lessons")
            assertTrue(labels.found&&labels.text.contains("Mathematics")&&labels.text.contains("Physics"))
            assertFalse(labels.text.contains("Fixture physics notes"))
            val activeLesson=ExploreContent.read(context,"learning","")
            assertTrue(activeLesson.found&&activeLesson.text.contains("Fixture physics notes"))
            assertFalse(activeLesson.text.contains("Fixture mathematics notes"))
            val namedLesson=ExploreContent.read(context,"learning","lesson:Mathematics")
            assertTrue(namedLesson.found&&namedLesson.text.contains("Fixture mathematics notes"))
            assertFalse(namedLesson.text.contains("Fixture physics notes"))
            assertFalse(ExploreContent.read(context,"learning","lesson:Missing").found)
        }finally{
            prior.forEach{(file,bytes)->if(bytes==null)file.delete() else file.writeBytes(bytes)}
            legacy.forEach{(k,v)->ExploreStore.save(context,k,v)}
        }
    }

}
