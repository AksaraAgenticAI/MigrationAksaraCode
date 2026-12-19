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

    /** Controlled vectors isolate coverage, scope and storage from model quality. */
    private class FixtureRuntime:TextEmbeddingRuntime {
        var calls=0
        override fun embed(text:String,purpose:EmbeddingPurpose):FloatArray{
            calls++
            val kind=DreamingKnowledge.Kind.entries.indexOfFirst{text in it.examples}
            val intent=DreamingKnowledge.Intent.entries.indexOfFirst{text in it.examples}
            val dimension=when{
                kind>=0->kind
                intent>=0->10+intent
                text==DreamingFixtures.create->10+DreamingKnowledge.Intent.CREATE.ordinal
                text==DreamingFixtures.recall->10+DreamingKnowledge.Intent.RECALL.ordinal
                text==DreamingFixtures.compare->10+DreamingKnowledge.Intent.EXPLAIN.ordinal
                else->DreamingKnowledge.Kind.KNOWLEDGE.ordinal
            }
            return FloatArray(16){if(it==dimension)1f else 0f}
        }
    }

    @Test fun threeNamedDefinitionsSurviveWithoutPreambleOrStandaloneTitles()=runBlocking{
        val engine=DreamingKnowledge.Extractor(FixtureRuntime())
        val source=answer(DreamingFixtures.psychology,"apisfreellm")
        val facts=engine.extract(DreamingKnowledge.Turn(source,DreamingFixtures.compare,""))
        assertEquals(listOf("kesan zeigarnik","kesan von restorff","kesan dunning-kruger"),facts.map{it.slot})
        assertTrue("belum selesai" in facts[0].text)
        assertTrue("Isolation Effect" in facts[1].text)
        assertTrue("mungkin" in facts[2].text)
        assertTrue(facts.all{it.kind==DreamingKnowledge.Kind.KNOWLEDGE&&it.provider=="apisfreellm"})
    }

    @Test fun fictionalScopeSurvivesRoundTripAndRecallCannotConfirmIt()=runBlocking{
        val runtime=FixtureRuntime()
        val engine=DreamingKnowledge.Extractor(runtime)
        val creation=answer(DreamingFixtures.fiction,"apisfreellm")
        val entries=engine.extract(DreamingKnowledge.Turn(creation,DreamingFixtures.create,""))
        val notes=DreamingKnowledge.merge("",entries,emptySet())
        val stored=rows(notes)
        assertTrue(stored.any{"amigdala" in it.text&&"Resonansi Memori" in it.text})
        assertTrue(stored.any{"mawar" in it.text&&"granit" in it.text})
        assertTrue(stored.all{it.kind==DreamingKnowledge.Kind.FICTION&&"Aksara-729" in it.text&&!it.conflict})
        val before=runtime.calls
        repeat(5){
            val replay=answer(DreamingFixtures.replay,"other","r$it")
            val learned=engine.extract(DreamingKnowledge.Turn(replay,DreamingFixtures.recall,notes))
            assertEquals(notes,DreamingKnowledge.merge(notes,learned,emptySet()))
        }
        assertEquals(5,runtime.calls-before)
        val extension=answer("## Pemerhatian tambahan\nUjian kedua melibatkan sekumpulan peserta di tempat lain.","other","a2")
        val extra=engine.extract(DreamingKnowledge.Turn(extension,"Lanjutkan Kesan Aksara-729",notes))
        assertEquals(DreamingKnowledge.Kind.FICTION,extra.single().kind)
    }

    @Test fun longMultilingualSectionsRetainInternalConditionsAndLateDefinitions()=runBlocking{
        val input=(1..16).joinToString("\n"){i->
            "## System $i\n"+if(i%2==0)"Records remain local; only signed requests may export them."
            else "Rekod disimpan secara setempat; hanya permintaan sah dibenarkan."
        }
        val entries=DreamingKnowledge.Extractor(FixtureRuntime()).extract(answer(input))
        assertEquals(16,entries.size)
        assertTrue(entries.all{';' in it.text})
        assertTrue(entries.last().text.startsWith("System 16:"))
    }

    @Test fun provenanceAndUnchangedFieldsSurvivePartialRevision(){
        val old=claim("Storage size: 32 MB on 2025-01-01.",asOf="2025-01-01")
        val other=claim("Storage region: West.",at=11).copy(slot="storage region")
        val notes=DreamingKnowledge.merge("Manual note",listOf(old,other),emptySet())
        val revised=claim("Storage size: 64 MB on 2025-05-01.",at=12,asOf="2025-05-01")
        val next=DreamingKnowledge.merge(notes,listOf(revised,other.copy(at=20,provider="other",evidence="page_text")),emptySet())
        assertEquals(listOf(other,revised),rows(next))
        assertTrue(next.startsWith("Manual note"))
        assertEquals(next,DreamingKnowledge.merge(next,listOf(old),emptySet()))
    }

    @Test fun semanticRestatementRequiresStableValuesAndPreservesNewConditions(){
        val original=claim("The archive retains encrypted records for 30 days.")
        val restated=claim("The archive keeps encrypted records for 30 days.","other")
        assertTrue(DreamingKnowledge.equivalent(original,restated){0.999f})
        assertFalse(DreamingKnowledge.equivalent(original,restated){0.75f})
        for(text in listOf("The archive retains encrypted records for 50 days.",
            "The archive does not retain encrypted records for 30 days.",
            "The archive retains encrypted records for 30 days unless cancelled.")){
            assertFalse(DreamingKnowledge.equivalent(original,claim(text)){1f})
        }
    }

    @Test fun interruptedExtractionYieldsWithoutPublishingPartialResults()=runBlocking{
        val runtime=FixtureRuntime()
        val engine=DreamingKnowledge.Extractor(runtime)
        val turn=DreamingKnowledge.Turn(answer(DreamingFixtures.psychology),DreamingFixtures.compare,"")
        val lease=my.aksara.nativeapp.feature.voice.VoiceCaptureLease()
        val mic=Any()
        var slices=0
        val result=runCatching{engine.extract(turn){
            if(++slices==2)lease.acquire(mic)
            !lease.active
        }}
        assertTrue(result.exceptionOrNull() is InterruptedException)
        lease.release(mic)
        assertEquals(3,engine.extract(turn).size)
    }

    @Test fun editingOneOfTwoReportsWithSameSubjectPreventsItsReplay(){
        val first=claim("Storage: encrypted by the operating system.")
        val other=claim("Storage: bounded by the available space.")
        val original=DreamingKnowledge.merge("",listOf(first,other),emptySet())
        val edited=other.row()
        val keys=DreamingKnowledge.deletedKeys(original,edited)
        assertEquals(1,keys.size)
        assertEquals(edited,DreamingKnowledge.merge(edited,listOf(first.copy(provider="other")),keys.toSet()))
        assertEquals(other,rows(edited).single())
    }

    @Test fun groundedRelationKeepsIndependentFieldsAndPartialLabelsDoNotEraseCoverage(){
        val evidence="The building capacity is limited to thirty visitors during renovation."
        val source=answer("The permit is temporary. $evidence")
        val label=JSONObject().put("kind","knowledge").put("subject","building")
            .put("relation","capacity").put("detail","limited to thirty visitors").put("evidence",evidence)
        val proposal=JSONObject().put("entries",JSONArray().put(label))
        val parsed=DreamingKnowledge.parseProposal(source,proposal.toString())!!
        assertEquals("building / capacity",parsed.single().slot)
        val separate=claim("The permit is temporary.")
        val entries=listOf(parsed.single().copy(slot=""),separate)
        assertEquals(parsed+separate,DreamingKnowledge.refine(entries,parsed))
        label.put("relation","floor area")
        assertNull(DreamingKnowledge.parseProposal(source,proposal.toString()))
    }
}
