package my.aksara.nativeapp.feature.explore

import my.aksara.nativeapp.feature.today.TutorialRegistry
import org.junit.Assert.*
import org.junit.Test

class ExploreEnginesTest {
    @Test fun exclusiveFrame(){
        assertEquals(960L,ExploreEngines.edgeMs(1000,true,25.0))
        assertEquals(0L,ExploreEngines.edgeMs(5,true,Double.NaN))
        assertEquals(1000L,ExploreEngines.edgeMs(1000,false,30.0))
    }
    @Test fun tableAndFormulaGuard(){
        assertEquals("' =1+1",ExploreEngines.field(" =1+1"))
        assertEquals("-1.2",ExploreEngines.field("-1.2"))
        assertEquals("a\t\"b\nc\"\n\"d\"\"e\"\tf",ExploreEngines.table(listOf(listOf("a","b\r\nc"),listOf("d\"e","f"))))
    }
    @Test fun quizGrading(){
        val q=ExploreEngines.quiz("Malaysia\tKuala Lumpur\nJapan\tTokyo").first()
        assertEquals("Kuala Lumpur",q.options[q.key.single()])
        assertTrue(q.correct(q.key))
        assertFalse(q.correct(emptyList()))
        assertFalse(q.copy(key=listOf("missing")).correct(q.key))
        assertTrue(q.copy(key=listOf("Kuala Lumpur")).correct(q.key))
        assertTrue(ExploreEngines.quiz("Hello there\nWelcome here").first().prompt.contains("____"))
    }
    @Test fun usgsValidation(){
        val row="""{"id":"q","geometry":{"type":"Point","coordinates":[100,3,4]},"properties":{"type":"earthquake","time":123,"mag":3.2,"place":"Test"}}"""
        fun parse(data:String)=ExploreEngines.earthquakes("""{"features":[$data]}""")
        assertEquals(3.0,parse(row).single().lat,0.0)
        assertTrue(parse(row.replace("3.2","2.4")).isEmpty())
        assertTrue(parse(row.replace("earthquake","quarry blast")).isEmpty())
        assertThrows(Exception::class.java){parse(row.replace("100","190"))}
        assertThrows(Exception::class.java){parse("$row,$row")}
    }
    @Test fun tutorialsAreReachable(){
        for(id in listOf("video","office","learning","world"))for(en in listOf(false,true))
            assertTrue(id,TutorialRegistry.search(id,en).take(3).any{it.lesson.id=="app-"+id})
    }
    @Test fun globeOccludesBackAndRotates(){
        assertNull(ExploreEngines.globe(0.0,180.0,0.0,0.0))
        val p=ExploreEngines.globe(3.0,101.0,101.0,3.0)!!
        assertEquals(0f,p.first,.001f)
        assertEquals(0f,p.second,.001f)
    }
    @Test fun simulationToReport(){
        val sample=ExploreEngines.fall("20","10")
        assertEquals(listOf("2.000","0.000","20.000"),sample.last())
        assertTrue(ExploreEngines.fall("NaN","1").isEmpty())
        assertTrue(ExploreEngines.fall("42","0").isEmpty())
        assertEquals(21,ExploreEngines.table(sample).lines().size)
    }
    @Test fun lessonAndTableFiles(){
        fun parts(write:(java.io.OutputStream)->Unit):Map<String,String>{
            val out=java.io.ByteArrayOutputStream()
            write(out)
            val map=mutableMapOf<String,String>()
            java.util.zip.ZipInputStream(out.toByteArray().inputStream()).use{zip->
                while(true){
                    val item=zip.nextEntry?:break
                    val bytes=zip.readBytes()
                    javax.xml.parsers.DocumentBuilderFactory.newInstance().apply{isNamespaceAware=true}.newDocumentBuilder().parse(bytes.inputStream())
                    map[item.name]=bytes.decodeToString()
                }
            }
            return map
        }
        val notes="A & B\n<study>"
        val slides=parts{OfficeFiles.slides(it,notes)}
        assertTrue(slides.getValue("ppt/slides/slide2.xml").contains("&lt;study&gt;"))
        val sheet=parts{OfficeFiles.workbook(it,List(27){"=2+2"}.joinToString("\t"))}.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("AA1"))
        assertFalse(sheet.contains("<f>"))
        assertFalse(OfficeFiles.html("<script>").contains("<script>"))
    }
    @Test fun officeRoundTrip(){
        val notes="α & β\t=1+1\t\tC\nD\tE"
        val out=java.io.ByteArrayOutputStream()
        OfficeFiles.workbook(out,notes)
        assertEquals(notes,OfficeFiles.readTableOrDeck(out.toByteArray()))
        out.reset()
        OfficeFiles.slides(out,notes)
        assertEquals(notes,OfficeFiles.readTableOrDeck(out.toByteArray()))
        out.reset()
        java.util.zip.ZipOutputStream(out).use{
            it.putNextEntry(java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"))
            it.write("<!DOCTYPE data><data/>".toByteArray())
        }
        assertThrows(IllegalArgumentException::class.java){OfficeFiles.readTableOrDeck(out.toByteArray())}
    }
    @Test fun courseAndQuizStaySeparate(){
        val notes="First lesson\nNext lesson\nA :: One\nB\tTwo\nC :: Three"
        assertEquals(listOf("First lesson","Next lesson"),LearningMaterial.pages(notes))
        assertEquals(listOf("A","B"),LearningMaterial.pages("A :: One\nB :: Two"))
        val start=StudyAttempt(LearningMaterial.questions(notes))
        assertEquals(3,start.order.size)
        val q=start.current!!
        val partial=start.answer(q.options.keys.first{it !in q.key})
        val (source,resumed)=StudyAttempt.restore(partial.save(notes))
        assertEquals(notes,source)
        assertEquals(partial,resumed)
        val second=resumed.answer(resumed.current!!.key.single())
        val complete=second.answer(second.current!!.key.single())
        assertNull(complete.current)
        assertEquals(listOf(0),complete.missed)
        val retry=complete.retry()
        assertEquals(2,retry.round)
        assertEquals(q,retry.current)
        val restored=StudyAttempt.restore(retry.save(notes)).second
        assertEquals(retry,restored)
        val result=restored.answer(q.key.single())
        assertTrue(result.missed.isEmpty())
        assertEquals(listOf("A","One","One"),result.result(0))
        assertThrows(IllegalArgumentException::class.java){result.retry()}
    }
    @Test fun invalidQuestionsAndProgressFailClosed(){
        assertThrows(IllegalArgumentException::class.java){LearningMaterial.questions("Q :: foo\nQ :: bar")}
        assertThrows(IllegalArgumentException::class.java){LearningMaterial.questions("A :: foo\nB :: foo")}
        val input="Q :: A\nR :: B"
        val start=StudyAttempt(LearningMaterial.questions(input))
        assertThrows(IllegalArgumentException::class.java){start.answer("Z")}
        val raw=org.json.JSONObject(start.save(input)).put("order",org.json.JSONArray(listOf(0,0)))
        assertThrows(IllegalArgumentException::class.java){StudyAttempt.restore(raw.toString())}
    }
}
