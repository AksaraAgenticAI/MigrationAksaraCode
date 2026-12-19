package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.storage.LearningLedger
import my.aksara.nativeapp.core.storage.Message
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DreamingKnowledgeTest {
    private val fact="SQLite transactions group multiple writes into one atomic operation."
    private fun answer(text:String="Hello, I can help with that. "+fact,provider:String="groq",id:String="a1",at:Long=10)=
        Message(id,"assistant",text,at=at,provider=provider)
    private fun claim(text:String,provider:String="groq",at:Long=10,asOf:String="",
                      kind:DreamingKnowledge.Kind=DreamingKnowledge.Kind.KNOWLEDGE)=
        DreamingKnowledge.Entry(kind,text,"answer-$at",provider,at,slot="sqlite release size",asOf=asOf)
    private fun rows(notes:String)=notes.lineSequence().mapNotNull(DreamingKnowledge::decode).toList()

    @Test fun providerIdentityDoesNotGateCompletedAnswers() {
        listOf("groq","openrouter","gpt","gemini","new-provider","aksara_local").forEach { provider ->
            val row=answer(provider=provider)
            assertTrue(DreamingKnowledge.eligible(row))
            assertFalse(DreamingKnowledge.eligible(row.copy(incomplete=true)))
            assertFalse(DreamingKnowledge.eligible(row.copy(failureClass="partial")))
            assertFalse(DreamingKnowledge.eligible(row.copy(role="user")))
        }
    }

    @Test fun duplicateOldAndUntrustedConflictingClaimsAreNotLatestWins() {
        val first=claim("SQLite release size: 20 MB.")
        val other=claim("SQLite release size: 31 MB.","gpt",20)
        val notes=DreamingKnowledge.merge("[Pengetahuan pengguna] Lokasi => Selangor",listOf(first),emptySet())
        assertEquals(notes,DreamingKnowledge.merge(notes,listOf(first.copy(provider="new-provider",at=90)),emptySet()))
        val disputed=DreamingKnowledge.merge(notes,listOf(other),emptySet())
        assertEquals(listOf("groq","gpt"),rows(disputed).map{it.provider})
        assertTrue(rows(disputed).all{it.conflict})
        assertTrue(disputed.startsWith("[Pengetahuan pengguna] Lokasi => Selangor"))
    }

    @Test fun explicitDatedSlotReplacesOnlyStaleDatedObservations() {
        val first=claim("SQLite release size: 20 MB, as of 2025-06-30.",asOf="2025-06-30")
        val newer=claim("SQLite release size: 21 MB, as of 2025-07-31.",at=20,asOf="2025-07-31")
        val notes=DreamingKnowledge.merge("",listOf(first,newer),emptySet())
        assertEquals(listOf(newer),rows(notes))
        assertEquals(notes,DreamingKnowledge.merge(notes,listOf(first.copy(at=30)),emptySet()))
        val disputed=DreamingKnowledge.merge(notes,listOf(claim("SQLite release size: 25 MB.",at=40)),emptySet())
        assertTrue(rows(disputed).all{it.conflict})
    }

    @Test fun editorTombstoneBlocksReplayAcrossProvidersAndPersistsOnlyFingerprint() {
        val original=claim("SQLite release size: 20 MB.")
        val notes=DreamingKnowledge.merge("",listOf(original),emptySet())
        val erased=DreamingKnowledge.deletedKeys(notes,"")
        val encoded=LearningLedger(pendingDreamingAnswers=listOf("a1"),forgottenDreamingKnowledge=erased).encode()
        assertEquals(1,erased.size)
        assertFalse(encoded.toString().contains("SQLite"))
        val decoded=LearningLedger.decode(encoded)
        assertEquals(listOf("a1"),decoded.pendingDreamingAnswers)
        assertEquals(erased,decoded.forgottenDreamingKnowledge)
        assertEquals("",DreamingKnowledge.merge("",listOf(original.copy(provider="aksara_local")),erased.toSet()))
        assertEquals(emptyList<String>(),LearningLedger.decode(JSONObject()).pendingDreamingAnswers)
    }

    @Test fun localProposalNeedsExactSourceAndPreservesQualifiers() {
        val text="Testing is still ongoing. The SQLite option is not approved for deployment until Android QA finishes."
        val source=answer(text)
        fun proposed(detail:String)=JSONObject().put("entries",JSONArray().put(JSONObject()
            .put("kind","decision").put("subject","SQLite option").put("detail",detail)
            .put("evidence","The SQLite option is not approved for deployment until Android QA finishes."))).toString()
        val decision=DreamingKnowledge.parseProposal(source,proposed("approved for deployment"))!!.single()
        assertTrue(decision.text.contains("not approved"))
        assertTrue(decision.text.contains("until Android QA finishes"))
        assertNull(DreamingKnowledge.parseProposal(source,proposed("approved after device QA")))
        assertNull(DreamingKnowledge.parseProposal(source,proposed("approved for deployment").replace("decision","user_fact")))
    }

    @Test fun localSemanticExtractionKeepsOnlySpecificSpanNeverTheWholeReply()=runBlocking {
        val runtime=object:TextEmbeddingRuntime {
            override fun embed(text:String,purpose:EmbeddingPurpose):FloatArray =
                if(purpose==EmbeddingPurpose.PASSAGE){
                    if(text==fact)floatArrayOf(1f,0f,0f) else floatArrayOf(0f,1f,0f)
                }else{
                    when {
                        text in DreamingKnowledge.Kind.KNOWLEDGE.examples->floatArrayOf(1f,0f,0f)
                        text in DreamingKnowledge.Kind.DISCARD.examples->floatArrayOf(0f,1f,0f)
                        else->floatArrayOf(0f,0f,1f)
                    }
                }
            override fun close(){}
        }
        val extractor=DreamingKnowledge.Extractor(runtime)
        val source=answer()
        val record=extractor.extract(source).single()
        assertEquals(fact,record.text)
        assertEquals(source.id,record.source)
        assertFalse(record.row().contains(source.text))
        assertTrue(extractor.extract(answer(fact)).isEmpty())
        assertTrue(extractor.extract(source.copy(incomplete=true)).isEmpty())
    }
}
