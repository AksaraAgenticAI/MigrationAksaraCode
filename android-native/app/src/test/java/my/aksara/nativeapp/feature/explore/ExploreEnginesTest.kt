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
}
