package my.aksara.nativeapp

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.*
import org.junit.Assert.*
import org.junit.Test

class UnifiedMemoryDeliveryTest {
    @Test fun physicalBaselineNaturalCaptureAndCorrectionAcrossPayloads(){
        val notes=AksaraMemoryProfile.learn("","nama projek aku jennacyclone")
        val question="apa nama projek aku"
        val payload=WebBrainBridge.chatPayload(question,emptyList(),"adaptive","",true,notes,emptyList())
        val selected=payload.getString("memoryNotes")
        assertTrue(selected.contains("jennacyclone"))
        assertTrue(ChatGptPlanRouting.input(question,emptyList(),selected,true,"adaptive").toString().contains("jennacyclone"))
        assertTrue(LocalChatRoute.prompt(question,emptyList(),selected,true).contains("jennacyclone"))
        assertFalse(WebBrainBridge.chatPayload(question,emptyList(),"adaptive","",false,notes,emptyList()).toString().contains("jennacyclone"))
        val rows=listOf(Message("u","user","nama projek aku jennacyclone",at=10),Message("a","assistant","jennacyclone",at=11))
        val corrected=my.aksara.nativeapp.core.storage.FactStamp("Projek utama",2,20,true)
        assertTrue(ContextPolicy.withoutSupersededPairs(rows,listOf(corrected)).isEmpty())
        val multi=listOf(Message("m","user","Hai.\nNama projek aku jennacyclone. Apa khabar?",at=10),
            Message("n","assistant","Acknowledged",at=11))
        assertTrue(ContextPolicy.withoutSupersededPairs(multi,listOf(corrected)).isEmpty())
        val current=listOf(Message("c","user","Nama projek aku Orchid",at=20),Message("d","assistant","Orchid",at=21))
        assertEquals(current,ContextPolicy.withoutSupersededPairs(current,listOf(corrected.copy(forgotten=false))))
        assertNotNull(NativeEpisodicMemory.implicitRequest(question))
        assertNull(NativeEpisodicMemory.implicitRequest("apa itu relativiti"))
    }

    @Test fun semanticHintsSelectCanonicalFactsWithoutExposingArchivedReply(){
        val notes=AksaraMemoryProfile.learn("","nama projek aku Orchid")
        val rows=listOf(Message("u","user","nama projek aku Orchid"),Message("a","assistant","Invented other project"))
        val hints=ContextPolicy.semanticFactTopics(notes,rows)
        assertEquals(listOf("projek utama"),hints)
        val q="What am I developing?"
        val selected=ContextPolicy.selectMemory(notes,q,semanticFactTopics=hints)
        assertTrue(selected.contains("Orchid"))
        assertFalse(selected.contains("Invented"))
        assertTrue(ContextPolicy.selectMemory(notes,q,enabled=false,semanticFactTopics=hints).isEmpty())
        assertTrue(ContextPolicy.semanticFactTopics(notes,rows.filter{it.role=="assistant"}).isEmpty())
        val wire=WebBrainBridge.chatPayload(q,emptyList(),"adaptive","",true,notes,emptyList(),semanticFactTopics=hints)
        assertTrue(wire.getString("memoryNotes").contains("Orchid"))
        assertFalse(wire.toString().contains("Invented"))
    }

    @Test fun lateNotesSurviveSelectionAndCorrection() {
        val original = (1..250).joinToString("\n") { "An unrelated ordinary entry number $it" }
        assertTrue(original.length > 8000)
        val saved = AksaraMemoryProfile.learn(original, "Please remember: my project is Indigo")
        val corrected = AksaraMemoryProfile.learn(saved, "Remember that my project is Orchid")
        assertTrue(corrected.startsWith(original))
        assertFalse(corrected.contains("Indigo"))
        val selected = ContextPolicy.selectMemory(corrected, "Project?")
        assertEquals("", ContextPolicy.selectMemory(corrected, "Project?", enabled = false))
        assertTrue(selected.contains("Orchid"))
        assertTrue(selected.length <= 2800)
        assertTrue(LocalChatRoute.prompt("Project?", emptyList(), selected, true).contains("Orchid"))
        assertFalse(LocalChatRoute.prompt("Project?", emptyList(), selected, false).contains("Orchid"))
        assertEquals("", ContextPolicy.selectMemory(corrected, "Orchid password"))
        assertEquals(corrected, AksaraMemoryProfile.learn(corrected, "Please remember: my password is hidden"))
    }

    @Test fun freshSessionDeliversTheSameFactAsDataAcrossRoutes() {
        val notes = AksaraMemoryProfile.learn("", "Please remember: my project is Orchid")
        val question = "What is my project?"
        fun payload(enabled: Boolean) = WebBrainBridge.chatPayload(
            question, emptyList(), "adaptive", "", enabled, notes, emptyList()
        )
        val selected = payload(true).getString("memoryNotes")
        assertTrue(selected.contains("Orchid"))
        assertEquals("", payload(false).getString("memoryNotes"))
        val plan = ChatGptPlanRouting.input(question, emptyList(), selected, true, "adaptive")
        val developer = plan.getJSONObject(0).getString("content")
        assertTrue(developer.startsWith(NativeIdentity.planInstruction))
        assertFalse(developer.contains("Orchid"))
        assertTrue(plan.getJSONObject(1).getString("content").contains(selected))
        assertFalse(ChatGptPlanRouting.input(question, emptyList(), selected, false, "adaptive")
            .toString().contains("Orchid"))
    }

    @Test fun answerOnlyEvidenceStaysLocal() {
        val rows = listOf(Message("u", "user", "Which tree?"), Message("a", "assistant", "Cedar"))
        assertEquals("Cedar", NativeEpisodicMemory.retrieve(rows, listOf("u"), emptySet(), "Cedar").single().answer)
        assertTrue(NativeEpisodicMemory.retrieve(rows, listOf("u"), emptySet(), "Cedar", cloud = true).isEmpty())
    }

    @Test fun archiveRankingIsBoundedAndFailurePreservesLocalResults() = runBlocking {
        val rows = (1..14).flatMap {
            listOf(Message("u$it", "user", "Elm $it", at = it.toLong()),
                Message("a$it", "assistant", if (it == 13) "password" else "answer $it"))
        }
        val starts = rows.filter { it.role == "user" }.map { it.id }
        val request = NativeEpisodicMemory.Request("Elm", true)
        suspend fun ranked(rank: suspend (String, List<NativeEpisodicMemory.Hit>) -> List<NativeEpisodicMemory.Hit>?) =
            NativeEpisodicMemory.ranked(rows, starts, setOf("u14"), request, {}, rank)
        val result = ranked { _, hits ->
            assertEquals(8, hits.size)
            assertFalse(hits.any { it.answer == "password" || it.user == "Elm 14" })
            hits.reversed()
        }
        assertEquals(3, result.size)
        assertEquals("Elm 5", result.first().user)
        val fallback = ranked { _, _ -> throw UnsatisfiedLinkError() }
        assertEquals("Elm 12", fallback.first().user)
        assertEquals(fallback, ranked { _, _ -> null })
        assertTrue(NativeEpisodicMemory.ranked(rows, starts, emptySet(), request.copy(topic = "password"), {}) {
            _, _ -> error("sensitive cloud request")
        }.isEmpty())
    }
}
