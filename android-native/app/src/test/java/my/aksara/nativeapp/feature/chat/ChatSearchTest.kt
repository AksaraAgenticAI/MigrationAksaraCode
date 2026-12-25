package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.nativeapp.core.storage.SessionMarks
import org.junit.Assert.*
import org.junit.Test

class ChatSearchTest {
    private fun m(id:String,role:String,text:String)=Message(id,role,text,at=1L)
    private val cats=ArchivedConversation("a1",listOf(m("a1","user","Kenapa kucing tidur lama?"),m("a2","assistant","**Kucing** menjimatkan tenaga."),m("a3","user","Ok"),m("a4","assistant","Kucing memang begitu.")))
    private val rain=ArchivedConversation("b1",listOf(m("b1","user","Cuaca Kuantan esok"),m("b2","assistant","Hujan petang.")))
    private val all=listOf(rain,cats)
    private fun exact(query:String,speaker:ChatSpeaker=ChatSpeaker.ALL,marks:SessionMarks=SessionMarks())=ChatSearch.exact(all,marks,query,speaker)

    @Test fun oneRowPerConversationWithEveryMatchInReadingOrder() {
        val hit=exact("KUCING").single()
        assertEquals("a1",hit.session.startId)
        assertEquals(listOf("a1","a2","a4"),hit.messages.map{it.id})
        assertEquals("a4",hit.target?.id)
        assertEquals("Kucing",hit.excerpt.substring(hit.marked!!))
    }
    @Test fun speakerLimitsTheMessages() {
        assertEquals(listOf("a1"),exact("kucing",ChatSpeaker.ME).single().messages.map{it.id})
        assertEquals(listOf("a2","a4"),exact("kucing",ChatSpeaker.AKSARA).single().messages.map{it.id})
        assertTrue(exact("cuaca",ChatSpeaker.AKSARA).isEmpty())
    }
    @Test fun wordsMayStandApartButAllMustBeThere() {
        assertEquals("a1",exact("lama kucing").single().session.startId)
        assertTrue(exact("kucing kuantan").isEmpty())
        assertTrue(exact("   ").isEmpty())
    }
    @Test fun aGivenTitleIsFoundWithoutAMatchingMessage() {
        val hit=exact("payung",marks=SessionMarks(titles=mapOf("b1" to "Bawa payung"))).single()
        assertTrue(hit.messages.isEmpty())
        assertEquals("b1",hit.target?.id)
    }
    @Test fun aLongMessageIsCutAroundTheWords() {
        val long=m("c1","user","awal ".repeat(200)+"permata "+"akhir ".repeat(200))
        val hit=ChatSearch.exact(listOf(ArchivedConversation("c1",listOf(long))),SessionMarks(),"permata",ChatSpeaker.ALL).single()
        assertTrue(hit.excerpt.length<160)
        assertEquals("permata",hit.excerpt.substring(hit.marked!!))
        assertEquals(.45f,ChatSearch.depth(long,"permata"),.03f)
    }
    @Test fun similarFollowsTheIndexAndLeavesOutWhatIsAlreadyExact() {
        val sources=listOf("b1","a1").map(VectorMath::sourceHash)
        fun ids(speaker:ChatSpeaker,exclude:Set<String> = emptySet())=ChatSearch.similar(all,SessionMarks(),sources,speaker,exclude).map{it.messages.single().id}
        assertEquals(listOf("b1","a1"),ids(ChatSpeaker.ALL))
        assertEquals(listOf("b2","a2"),ids(ChatSpeaker.AKSARA))
        assertEquals(listOf("a1"),ids(ChatSpeaker.ALL,setOf("b1")))
    }
}
