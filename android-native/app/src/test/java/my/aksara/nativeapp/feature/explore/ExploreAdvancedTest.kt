package my.aksara.nativeapp.feature.explore

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*

class ExploreAdvancedTest {
    private fun response(c:Classroom,content:String)=JSONObject().put("token",c.token).put("role",c.stage.name).put("content",content)
    @Test fun explicitNumericPreviewNeverRunsExternalOrChainedFormulas(){
        val rows=listOf(listOf("2","3"),listOf("4",""),listOf("=1+1"))
        assertEquals("14",OfficeCalculation.calculate("=SUM(A1:B2)+A1*2+1",rows))
        assertEquals("3",OfficeCalculation.calculate("=AVERAGE(A1:B2)",rows))
        assertEquals("3",OfficeCalculation.calculate("=COUNT(A1:B2)",rows))
        assertEquals("1.5",OfficeCalculation.calculate("=(A1+4)/A2",rows))
        assertThrows(IllegalArgumentException::class.java){OfficeCalculation.calculate("=WEBSERVICE(A1)",rows)}
        assertThrows(IllegalArgumentException::class.java){OfficeCalculation.calculate("=A3",rows)}
        assertThrows(ArithmeticException::class.java){OfficeCalculation.calculate("=1/0",rows)}
        assertThrows(IllegalArgumentException::class.java){OfficeCalculation.calculate("=SUM(A1:IV10000)",rows)}
    }
    @Test fun classroomGatesPersistAndAdapt(){
        val start=Classroom("Gravity").request()
        assertEquals(start,Classroom.restore(start.save()))
        assertThrows(IllegalArgumentException::class.java){start.submit("guess")}
        val teacher=response(start,"Gravity acts on mass").put("question","What falls first?")
        val newer=start.request()
        assertThrows(IllegalArgumentException::class.java){newer.receive(teacher.toString())}
        assertThrows(IllegalArgumentException::class.java){start.receive(teacher.put("role","PEER").toString())}
        teacher.put("role","TEACHER")
        assertThrows(IllegalArgumentException::class.java){start.receive(teacher.toString()+" more")}
        val taught=start.receive(teacher.toString())
        assertEquals(Classroom.Stage.LEARNER,taught.stage)
        val peer=taught.submit("Without drag, both").request()
        assertTrue(peer.prompt().contains("Gravity acts on mass"))
        assertTrue(peer.prompt().contains("Without drag, both"))
        val reviewed=peer.receive(response(peer,"Compare a feather in vacuum").toString()).request()
        assertTrue(reviewed.prompt().contains("Compare a feather in vacuum"))
        val complete=reviewed.receive(response(reviewed,"Correct in ideal model").put("nextTopic","Air resistance").toString())
        assertEquals(Classroom.Stage.COMPLETE,complete.stage)
        assertEquals(complete,Classroom.restore(complete.save()))
        assertEquals("Air resistance",complete.next().topic)
        assertEquals(2,complete.next().round)
        assertFalse(complete.summary().contains(peer.token))
    }
    @Test fun inquiryRequiresPredictionAndObservation(){
        val initial=Inquiry("5","10")
        assertThrows(IllegalArgumentException::class.java){initial.observe("same")}
        val prediction=initial.predict("Heavy first")
        assertThrows(IllegalArgumentException::class.java){prediction.explain("same")}
        val observation=prediction.observe("Both at 0m in 1s")
        val done=observation.explain("Model ignores drag")
        assertEquals(done,Inquiry.restore(done.save()))
        assertTrue(done.summary().contains("Heavy first"))
        assertEquals(listOf("1.000","0.000","10.000"),ExploreEngines.fall(done.height,done.gravity).last())
    }
    @Test fun worldCoverageDepthDatelineAndAtomicSerialization(){
        val now=1_800_000_000_000L
        fun row(id:String,time:Long,lon:Double,depth:String,mag:Double)=
            """{"id":"$id","geometry":{"type":"Point","coordinates":[$lon,0,$depth]},"properties":{"type":"earthquake","time":$time,"mag":$mag,"place":"Test $id"}}"""
        val a=row("a",now-1000,179.5,"69",3.1)
        val b=row("b",now-2*86_400_000L,-179.5,"70",5.1)
        val c=row("c",now-10*86_400_000L,1.0,"300",4.0)
        val d=row("d",now-1000,1.0,"null",3.0)
        val raw="""{"features":[$a,$b,$c,$d]}"""
        val day=WorldSnapshot(now,1,raw)
        assertEquals(setOf("a","d"),day.events.map{it.id}.toSet())
        val week=WorldSnapshot(now,7,raw)
        assertEquals(setOf("a","b","d"),week.events.map{it.id}.toSet())
        assertEquals("2.5_month.geojson",WorldSnapshot.feed(30))
        assertEquals(week.events,WorldSnapshot.restore(week.save()).events)
        assertTrue(week.status(now+3_600_000L).contains("stale"))
        assertEquals("Unknown",WorldSnapshot.depthBand(null))
        assertEquals("Deep",WorldSnapshot.depthBand(300.0))
        assertEquals(listOf("b"),WorldSnapshot.select(week.events,"",2.5,"Intermediate",0.0,179.5,150.0).map{it.id})
        assertEquals(111.195,WorldSnapshot.distanceKm(0.0,179.5,0.0,-179.5),0.01)
        assertEquals(20_015.114,WorldSnapshot.distanceKm(0.0,0.0,0.0,180.0),0.02)
        assertTrue(WorldSnapshot.distanceKm(91.0,0.0,0.0,0.0).isInfinite())
        assertTrue(WorldSnapshot(now,1,"""{"features":[]}""").events.isEmpty())
        assertThrows(IllegalArgumentException::class.java){WorldSnapshot(now,1,"""{"features":[$a,$a]}""").events}
        assertTrue(week.table(week.events,now).contains("USGS M2.5+"))
    }
    @Test fun thermalLayerUsesValidatedDatesAndCoarseCells(){
        val source="latitude,longitude,acq_date,acq_time,confidence,frp\n3.1,101.2,2026-12-30,45,n,10\n3.2,101.3,2026-12-30,0030,h,2\n91,11,2026-12-30,0030,h,2"
        val imported=WorldThermal.parse(source,java.time.Instant.parse("2026-12-31T00:00:00Z").toEpochMilli())
        assertEquals(listOf(WorldThermal.Bin(0,100,2)),imported.bins)
        assertEquals(1,imported.rejected)
        assertEquals(imported,WorldThermal.restore(imported.save()))
        assertFalse(imported.save().contains("101.2"))
        assertTrue(imported.status().contains("not confirmed fires"))
        assertThrows(IllegalArgumentException::class.java){WorldThermal.parse("<html>error</html>",imported.importedAt)}
    }
    @Test fun landPolygonsAreBounded(){
        val raw="""{"features":[{"geometry":{"type":"Polygon","coordinates":[[[0,0],[1,1],[1,0],[0,0]]]}}]}"""
        assertEquals(4,WorldLand.rings(raw).single().size)
        assertThrows(IllegalArgumentException::class.java){WorldLand.rings(raw.replace("[1,1]","[181,1]"))}
    }
}
