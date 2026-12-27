package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GatewayRouteMemoryTest {
    private var clock=1_800_000_000_000L
    private var saved:String?=null
    private var rated=HashMap<String,Pair<Int,Int>>()
    private fun memory()=GatewayRouteMemory({clock},{saved=it},saved){rated[it]?:(0 to 0)}
    private fun told(vararg rows:String)=JSONArray("["+rows.joinToString(",")+"]")
    private fun JSONArray.of(id:String)=(0 until length()).map{getJSONObject(it)}.firstOrNull{it.getString("provider")==id}
    private val groq="""{"provider":"groq","ok":5,"fail":1,"ms":900,"firstMs":400,"age":1000,"askedAge":2000,"wait":60000,"refused":false,"secret":"never kept"}"""

    @Test fun numbersComeBackOlderAfterARestartAndPausesRunOut(){
        memory().run{rows(emptyMap());learn(told(groq,"""{"provider":"stranger","ok":1}"""),emptyMap(),true)}
        clock+=20_000
        val row=memory().rows(emptyMap()).of("groq")!!
        assertEquals(5,row.getInt("ok"));assertEquals(400,row.getInt("firstMs"));assertEquals(21_000,row.getInt("age"));assertEquals(22_000,row.getInt("askedAge"));assertEquals(40_000,row.getInt("wait"))
        assertFalse(saved!!.contains("never kept"));assertFalse(saved!!.contains("stranger"))
        clock+=60_000
        assertFalse("The pause is over",memory().rows(emptyMap()).of("groq")!!.has("wait"))
        clock+=GatewayRouteMemory.LASTS_MS
        assertNull("Yesterday's numbers are measured again",memory().rows(emptyMap()).of("groq"))
    }
    @Test fun anotherKeyStartsWithoutThePauseOfTheOldOne(){
        memory().run{rows(mapOf("groq" to "first"));learn(told(groq),mapOf("groq" to "first"),true)}
        assertNotNull(memory().rows(mapOf("groq" to "first")).of("groq"))
        assertNull(memory().rows(mapOf("groq" to "second")).of("groq"))
    }
    @Test fun anAnswerForAReplacedKeyTeachesNothingAboutTheNewOne(){
        val memory=memory()
        memory.rows(mapOf("groq" to "first"));memory.rows(mapOf("groq" to "second"))
        memory.learn(told(groq),mapOf("groq" to "first"),true)
        assertNull(memory.rows(mapOf("groq" to "second")).of("groq"))
        memory.learn(told(groq),mapOf("groq" to "second"),true)
        assertEquals(5,memory.rows(mapOf("groq" to "second")).of("groq")!!.getInt("ok"))
    }
    @Test fun theOwnersRatingsTravelAsOneNumber(){
        rated["gemini"]=1 to 4;rated["groq"]=9 to 0
        val rows=memory().rows(emptyMap())
        assertEquals(0.5,rows.of("gemini")!!.getDouble("quality"),0.001);assertEquals(setOf("provider","quality"),rows.of("gemini")!!.keys().asSequence().toSet())
        assertNull("Praise alone changes nothing",rows.of("groq"))
    }
    @Test fun damagedStorageStartsEmpty(){saved="{broken";assertEquals(0,memory().rows(emptyMap()).length())}
}
