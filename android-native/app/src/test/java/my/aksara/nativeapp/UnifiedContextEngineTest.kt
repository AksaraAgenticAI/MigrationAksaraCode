package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.DreamingKnowledge
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.VectorIndex
import my.aksara.nativeapp.core.storage.VectorMatch
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.engine.knowledgegraph.InMemoryKnowledgeGraphStore
import my.aksara.nativeapp.feature.chat.UnifiedContextEngine
import my.aksara.nativeapp.feature.chat.NativeEpisodicMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.feature.chat.awaitOptionalLocalWork

/** Retrieved history without the always-present chronological anchors, which are asserted in their own test. */
private fun core(r:UnifiedContextEngine.RetrievedContext)=r.history.filterNot{it.text.startsWith("[Anchor kronologi")}.map{it.id}

class UnifiedContextEngineTest {
    @Test fun timedOutNativeWorkCannotKeepTheForegroundWaitingForANonCooperativeCall()=runBlocking{
        val owner=kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+kotlinx.coroutines.Dispatchers.IO)
        val entered=java.util.concurrent.CountDownLatch(1)
        val release=java.util.concurrent.CountDownLatch(1)
        val finished=java.util.concurrent.CountDownLatch(1)
        try{
            val deferred=async{
                awaitOptionalLocalWork(owner,1000L){
                    entered.countDown()
                    try{release.await(); "late"}finally{finished.countDown()}
                }
            }
            assertTrue(withContext(kotlinx.coroutines.Dispatchers.IO){entered.await(5,java.util.concurrent.TimeUnit.SECONDS)})
            val returned=withTimeout(5000L){deferred.await()}
            assertEquals(null,returned)
            assertEquals(1L,finished.count)
        }finally{release.countDown();owner.cancel()}
        assertTrue(withContext(kotlinx.coroutines.Dispatchers.IO){finished.await(5,java.util.concurrent.TimeUnit.SECONDS)})
    }
    @Test fun noEligibleMemoryNeverInvokesTheEmbeddingRuntime()=runBlocking{
        val embedding=FakeEmbedding()
        val index=FakeIndex()
        val engine=UnifiedContextEngine(index,embedding,"e5-test-v1")
        val unfinished=listOf(Message("u","user","new question",at=1),
            Message("a","assistant","",at=2,incomplete=true))
        val privateRows=listOf(Message("p","user","kata laluan aku ialah kucing",at=3),
            Message("r","assistant","private",at=4))
        for(corpus in listOf(emptyList(),unfinished,privateRows)){
            val result=engine.retrieve(emptyList(),"Explain light","",true,semanticMessages=corpus)
            assertFalse(result.rankingPerformed)
            assertTrue(result.semanticMatches.isEmpty())
            assertTrue(result.graphMatches.isEmpty())
        }
        assertEquals(0,embedding.calls)
        assertTrue(index.sourceHashes.isEmpty())
    }
    @Test fun e5IdleArchiveResumesAfterResourcePauseWithoutRebuildingCompletedRows()=runBlocking{
        val index=FakeIndex()
        val embedding=FakeEmbedding()
        val engine=UnifiedContextEngine(index,embedding,"e5-test-v1")
        val archive=listOf(
            Message("u1","user","alpha target",at=1),Message("a1","assistant","First answer",at=2),
            Message("u2","user","beta target",at=3),Message("a2","assistant","Second answer",at=4))
        val first=engine.prepareArchiveDreaming(archive,emptyList(),"same"){embedding.calls<1}
        assertEquals(1,first.indexed)
        assertEquals(1,first.remaining)
        val clears=index.clearCount
        val next=engine.prepareArchiveDreaming(archive,emptyList(),"same")
        assertEquals(1,next.indexed)
        assertEquals(0,next.remaining)
        assertEquals(clears,index.clearCount)
        assertEquals(2,embedding.calls)
        assertEquals(2,index.sourceHashes.size)
        engine.close()
    }

    @Test fun aRestartReusesTheStoredIndexAndEmbedsOnlyWhatChanged()=runBlocking{
        val index=FakeIndex();val graph=InMemoryKnowledgeGraphStore()
        val archive=(1..5).flatMap{listOf(Message("u$it","user","question number$it",at=it*2L),Message("a$it","assistant",listOf("kucing","gajah","harimau","rusa","ikan")[it-1],at=it*2L+1))}
        UnifiedContextEngine(index,FakeEmbedding(),"e5-test-v1",graph).prepareArchiveDreaming(archive,emptyList(),"before")
        // The app was closed: a new engine and nothing in memory but the same stored index.
        val same=FakeEmbedding()
        assertEquals(UnifiedContextEngine.DreamingProgress(0,0,checked=5),UnifiedContextEngine(index,same,"e5-test-v1",graph).prepareArchiveDreaming(archive,emptyList(),"before"))
        assertEquals(0,same.calls)
        // One turn was edited, one is gone and one is new.
        val changed=archive.filterNot{it.id=="u2"||it.id=="a2"}.map{if(it.id=="a4")it.copy(text="corrected") else it}+
            Message("u6","user","question number6",at=20)+Message("a6","assistant","burung",at=21)
        val embedding=FakeEmbedding()
        val progress=UnifiedContextEngine(index,embedding,"e5-test-v1",graph).prepareArchiveDreaming(changed,emptyList(),"after")
        assertEquals(2,progress.indexed);assertEquals(0,progress.remaining);assertEquals(2,embedding.calls)
        assertEquals(setOf("u1","u3","u4","u5","u6").map{hash(it)}.toSet(),index.sourceHashes)
        assertEquals("Only what an old answer said is forgotten with it",listOf(true,false,false,true,true),
            listOf("kucing","gajah","rusa","corrected","burung").map{graph.findNodeByNormalizedLabel("concept",hash(it))!=null})
    }

    @Test fun aStoredVectorThatCannotBeReadIsMadeAgain()=runBlocking{
        val index=FakeIndex()
        val notes="[Pengetahuan pengguna] project => alpha target"
        val archive=(1..5).flatMap{listOf(Message("u$it","user","question number$it",at=it*2L),Message("a$it","assistant","answer number$it",at=it*2L+1))}
        UnifiedContextEngine(index,FakeEmbedding(),"e5-test-v1").run{prepareArchiveDreaming(archive,emptyList(),"same");prepareSemanticDreaming(notes,true)}
        index.broken+=hash("u3");index.broken+=index.sourceHashes-(1..5).map{hash("u$it")}.toSet()
        val embedding=FakeEmbedding();val engine=UnifiedContextEngine(index,embedding,"e5-test-v1")
        val progress=engine.prepareArchiveDreaming(archive,emptyList(),"same")
        assertEquals("Only the unreadable turn",1,embedding.calls);assertEquals(1,progress.indexed);assertEquals(4,progress.checked)
        assertEquals("The note and its neighbourhood",2,engine.prepareSemanticDreaming(notes,true).indexed)
        assertTrue(index.broken.isEmpty())
        assertEquals("Read back once a process, not at every change",0,engine.prepareArchiveDreaming(archive.take(8),emptyList(),"next").checked)
    }

    @Test fun aChangedHistoryKeepsTheVectorsOfTheNotes()=runBlocking{
        val index=FakeIndex()
        val rows=(1..40).map{"[Pengetahuan pengguna] subject$it => detail$it"}
        val notes=rows.joinToString("\n")
        val archive=(1..3).flatMap{listOf(Message("u$it","user","question number$it",at=it*2L),Message("a$it","assistant","answer number$it",at=it*2L+1))}
        val first=UnifiedContextEngine(index,FakeEmbedding(),"e5-test-v1")
        first.prepareArchiveDreaming(archive,emptyList(),"before");first.prepareSemanticDreaming(notes,true)
        // The same process, after a private turn or an answer of another route changed the archive.
        val stored=index.sourceHashes
        first.prepareArchiveDreaming(archive.take(4),emptyList(),"after")
        assertEquals(stored-hash("u3"),index.sourceHashes)
        assertEquals(0,first.prepareSemanticDreaming(notes,true).indexed)
        // A new process, for which one note was forgotten while the app was closed.
        val embedding=FakeEmbedding();val second=UnifiedContextEngine(index,embedding,"e5-test-v1")
        second.prepareArchiveDreaming(archive.take(4),emptyList(),"after")
        second.prepareSemanticDreaming(rows.drop(1).joinToString("\n"),true)
        assertEquals("Neighbourhoods only, no note is embedded again",39,embedding.calls)
        assertEquals("A forgotten note leaves no vector",stored.size-2,index.sourceHashes.size)
        first.close();second.close()
    }

    @Test fun e5NeighborhoodsExtendRecallOnlyWithIndependentSubjectEvidence()=runBlocking{
        val index=FakeIndex()
        val embedding=object:TextEmbeddingRuntime{
            override fun embed(text:String,purpose:EmbeddingPurpose):FloatArray=when{
                text=="needle"->floatArrayOf(1f,0f)
                text.contains("project language")->if(purpose==EmbeddingPurpose.QUERY)
                    floatArrayOf(0.8f,0.6f) else floatArrayOf(1f,0f)
                text.contains("project runtime")||text.contains("separate entity")->if(purpose==EmbeddingPurpose.QUERY)
                    floatArrayOf(0.8f,0.6f) else floatArrayOf(0.58f,0.815f)
                else->floatArrayOf(0f,-1f)
            }
        }
        val engine=UnifiedContextEngine(index,embedding,"e5-test-v1")
        val notes=listOf("[Pengetahuan pengguna] project language => alpha target",
            "[Pengetahuan pengguna] project runtime => beta engine",
            "[Pengetahuan pengguna] separate entity => beta engine",
            "[Pengetahuan pengguna] project status => cooking").joinToString("\n")
        val before=engine.retrieve(emptyList(),"needle",notes,true)
        assertFalse(before.selectedMemory.contains("project runtime"))
        val first=engine.prepareSemanticDreaming(notes,true)
        assertEquals(0,first.remaining)
        val recall=engine.retrieve(emptyList(),"needle",notes,true)
        assertTrue(recall.selectedMemory.contains("project language"))
        assertTrue(recall.selectedMemory.contains("project runtime"))
        assertFalse(recall.selectedMemory.contains("separate entity"))
        assertFalse(recall.selectedMemory.contains("project status"))
        engine.close()
    }

    @Test fun livingMemoryRetainsAdjacentContextOnlyInsideOriginalSession()=runBlocking{
        val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1")
        val archive=listOf(
            Message("u1","user","Daniel bekerja sebagai arkitek",at=10),Message("a1","assistant","Baik",at=11),
            Message("u2","user","Dia dah pindah ke Pulau Pinang",at=12),Message("a2","assistant","Difahami",at=13),
            Message("u3","user","Topik yang berbeza",at=20),Message("a3","assistant","Baik",at=21))
        val result=engine.retrieve(emptyList(),"Daniel","",true,semanticMessages=archive,
            semanticSessionStarts=listOf("u1","u3"))
        assertEquals(listOf("u1","a1","u2","a2"),core(result))
        assertTrue(result.history.first{it.id=="u2"}.text.contains("Konteks bersebelahan"))
        val boundary=engine.retrieve(emptyList(),"Daniel","",true,semanticMessages=archive,
            semanticSessionStarts=listOf("u1","u2","u3"))
        assertEquals(listOf("u1","a1"),core(boundary))
        val unknown=engine.retrieve(emptyList(),"Daniel","",true,semanticMessages=archive)
        assertEquals(listOf("u1","a1"),core(unknown))
        engine.close()
    }

    @Test fun chronologicalAnchorsAreDataNotATriggerAndRespectDeletion()=runBlocking{
        val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1")
        val archive=listOf(
            Message("u1","user","Mesej paling awal",at=10),Message("a1","assistant","Jawapan awal",at=11),
            Message("u2","user","Topik tengah",at=20),Message("a2","assistant","Jawapan tengah",at=21),
            Message("u3","user","Mesej sesi terakhir",at=30),Message("a3","assistant","Jawapan terakhir",at=31))
        // Wording is irrelevant: no phrase is detected, the anchors are simply candidate data.
        val result=engine.retrieve(emptyList(),"cuaca esok bagaimana","",true,semanticMessages=archive)
        val texts=result.history.joinToString("\n"){it.text}
        assertTrue(texts.contains("Mesej paling awal"))
        assertTrue(texts.contains("Mesej sesi terakhir"))
        assertFalse("middle turn is not an anchor",texts.contains("Topik tengah"))
        // Deleting the earliest turn moves the anchor; a deleted turn can never be resurrected.
        val afterDelete=engine.retrieve(emptyList(),"cuaca esok bagaimana","",true,
            semanticMessages=archive.filterNot{it.id=="u1"||it.id=="a1"})
        val remaining=afterDelete.history.joinToString("\n"){it.text}
        assertFalse(remaining.contains("Mesej paling awal"))
        assertTrue(remaining.contains("Topik tengah"))
        // The active session is never duplicated as an anchor.
        val active=engine.retrieve(archive.takeLast(2),"cuaca esok bagaimana","",true,semanticMessages=archive)
        assertEquals(1,active.history.count{it.id=="u3"})
        engine.close()
    }

    @Test fun e5FirstDreamingWarmsExistingIndexWithoutGenerativeModelAndDoesNotRepeatWork()=runBlocking{
        val index=FakeIndex()
        val embedding=FakeEmbedding()
        val engine=UnifiedContextEngine(index,embedding,"e5-test-v1")
        val notes="[Pengetahuan pengguna] project => alpha target\n[Pengetahuan pengguna] interest => cooking"
        val paused=engine.prepareSemanticDreaming(notes,true){false}
        assertEquals(0,paused.indexed)
        assertEquals(2,paused.remaining)
        val first=engine.prepareSemanticDreaming(notes,true)
        assertEquals(4,first.indexed) // two vectors, two neighborhood preparations
        assertEquals(0,first.remaining)
        val warmed=embedding.calls
        assertEquals(0,engine.prepareSemanticDreaming(notes,true).indexed)
        assertEquals(warmed,embedding.calls)
        val recall=engine.retrieve(emptyList(),"needle",notes,true)
        assertTrue(recall.selectedMemory.contains("alpha target"))
        assertEquals(warmed+1,embedding.calls)
        index.clear()
        engine.invalidateCanonicalIndex()
        assertEquals(4,engine.prepareSemanticDreaming(notes,true).indexed)
        assertEquals(0,engine.prepareSemanticDreaming(notes,false).indexed)
        engine.close()
    }

    @Test fun e5DreamingAssociatesMatchingCanonicalNoteWithExactOwnerSource()=runBlocking{
        val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1")
        val notes="[Pengetahuan pengguna] project => alpha target"
        val archive=listOf(Message("u","user","Owner describes the design in detail",at=10),
            Message("a","assistant","Understood",at=11))
        engine.prepareSemanticDreaming(notes,true)
        val result=engine.retrieve(emptyList(),"needle",notes,true,semanticMessages=archive,
            factStamps=listOf(FactStamp("project",1,10,sourceMessageId="u")))
        assertEquals(listOf("u","a"),core(result))
        assertTrue(result.selectedMemory.contains("alpha target"))
        val forgotten=engine.retrieve(emptyList(),"needle","",true,semanticMessages=archive,
            factStamps=listOf(FactStamp("project",2,20,forgotten=true,sourceMessageId="u")))
        assertTrue(forgotten.history.map{it.id+":"+it.text.take(60)}.toString(),forgotten.history.isEmpty())
        engine.close()
    }

    @Test fun livingMemoryRecallsDirectOwnerEvidenceWithoutVectorOrGraphMatch()=runBlocking{
        val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1")
        val archive=listOf(
            Message("daniel","user","Kawan aku Daniel bekerja sebagai arkitek dan minat fotografi",at=10),
            Message("answer","assistant","Baik, aku faham",at=11),
            Message("other","user","Kawan aku Faris bekerja sebagai doktor",at=20),
            Message("other-answer","assistant","Faris ialah doktor",at=21)
        )
        // The source archive exists but no derived vector/graph has been built.
        val result=engine.retrieve(emptyList(),"Siapa yang minat fotografi?","",true,
            semanticMessages=archive,maxHistoryChars=1000,maxHistoryTurns=4)
        assertTrue(result.semanticMatches.isEmpty())
        assertTrue(result.graphMatches.isEmpty())
        assertEquals(listOf("daniel","answer"),core(result))
        assertTrue(result.history.first().text.contains("fotografi"))
        assertTrue(result.history.sumOf{it.text.length}<=1000)
        val forgotten=engine.retrieve(emptyList(),"Siapa yang minat fotografi?","",true,
            semanticMessages=archive,factStamps=listOf(FactStamp("Daniel",2,30,forgotten=true)))
        assertFalse(forgotten.history.any{it.id=="daniel"||it.id=="answer"})
        val disabled=engine.retrieve(emptyList(),"Siapa yang minat fotografi?","",false,semanticMessages=archive)
        assertTrue(disabled.history.isEmpty())
        engine.close()
    }

    @Test fun learnedSkillsUseLocalSemanticIndexWithoutCloudOrArchive(){
        runBlocking {
            val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1")
            val notes="[Kemahiran Aksara] project method => alpha target\n[Pengetahuan pengguna] unrelated => cooking"
            val context=engine.retrieve(emptyList(),"needle",notes,true)
            assertEquals(listOf("project method"),context.skillTopics)
            assertTrue(context.memoryTopics.isEmpty())
            assertTrue(context.selectedMemory.contains("alpha target"))
            val removed=engine.retrieve(emptyList(),"needle","[Pengetahuan pengguna] unrelated => cooking",true)
            assertTrue(removed.skillTopics.isEmpty())
            assertFalse(removed.selectedMemory.contains("alpha target"))
            assertTrue(engine.retrieve(emptyList(),"needle",notes,false).skillTopics.isEmpty())
            engine.close()
        }
    }

    /** Vectors as close together as those of E5: every note passes the level, only the order says what fits. */
    private class CloseEmbedding(private val fitting:Map<String,Float>):TextEmbeddingRuntime {
        override fun embed(text:String,purpose:EmbeddingPurpose):FloatArray =
            floatArrayOf(1f,if(purpose==EmbeddingPurpose.QUERY)0f else fitting.entries.firstOrNull{it.key in text}?.value?:.7f)
    }

    @Test fun addingOrRemovingANoteNeverMakesAnotherDisappear()=runBlocking{
        // Nothing here shares a word with the question; only the meaning ranks them.
        val fitting=mapOf("Tompok" to .1f,"doktor haiwan" to .2f)
        val pets=listOf("[Pengetahuan pengguna] Kucing => Tompok","[Pengetahuan pengguna] Klinik => doktor haiwan Bangi")
        for(size in listOf(2,7,8,9,30,8,7,2)){
            val notes=(pets+(1..size-2).map{"[Pengetahuan pengguna] perkara$it => butiran$it"}).shuffled(java.util.Random(size.toLong())).joinToString("\n")
            val found=UnifiedContextEngine(FakeIndex(),CloseEmbedding(fitting),"e5-test-v1").retrieve(emptyList(),"si oren tak lalu telan",notes,true)
            assertEquals("$size notes",size,found.selectedMemory.lines().size)
            assertEquals("$size notes, best first",listOf("Kucing","Klinik"),found.memoryTopics.take(2))
        }
    }

    @Test fun aQuestionInShortFormsIsAlsoAskedInFullAndLosesNothing()=runBlocking{
        val asked=mutableListOf<String>()
        val plain=CloseEmbedding(mapOf("Tompok" to .1f))
        val runtime=object:TextEmbeddingRuntime{override fun embed(text:String,purpose:EmbeddingPurpose):FloatArray{if(purpose==EmbeddingPurpose.QUERY)asked+=text;return plain.embed(text,purpose)}}
        val notes="[Pengetahuan pengguna] Kucing => Tompok\n[Pengetahuan pengguna] Klinik => Bangi"
        val engine=UnifiedContextEngine(FakeIndex(),runtime,"e5-test-v1")
        assertEquals(2,engine.retrieve(emptyList(),"keje aku ape",notes,true).memoryTopics.size)
        assertEquals(listOf("keje aku ape","kerja aku apa"),asked.distinct())
        asked.clear();engine.retrieve(emptyList(),"apa kerja saya",notes,true)
        assertEquals("No second call for a question in full words",listOf("apa kerja saya"),asked)
    }

    @Test fun whenMemoryIsLargerThanItsRoomTheBestMatchesStay()=runBlocking{
        val pets=listOf("[Pengetahuan pengguna] Kucing => Tompok","[Pengetahuan pengguna] Klinik => doktor haiwan Bangi")
        // First in the list: recency alone would drop them.
        val notes=(pets+(1..200).map{"[Pengetahuan pengguna] perkara$it => "+"butiran panjang ".repeat(5)+it}).joinToString("\n")
        val found=UnifiedContextEngine(FakeIndex(),CloseEmbedding(mapOf("Tompok" to .1f,"doktor haiwan" to .2f)),"e5-test-v1").retrieve(emptyList(),"si oren tak lalu telan",notes,true,maxHistoryChars=60_000)
        assertTrue(found.selectedMemory.length<=8000);assertTrue(found.selectedMemory.lines().size<200)
        assertEquals(pets,found.selectedMemory.lines().take(2))
    }

    @Test fun aSectionIsSelectedWhenItLeadsTheOthersNotForItsScoreAlone() {
        val greeting=(0 until 55).map{"s$it" to .84f-it*.0004f}
        assertTrue(UnifiedContextEngine.leadingSections(greeting).isEmpty())
        assertEquals(listOf("memory","control"),UnifiedContextEngine.leadingSections(listOf("memory" to .87f,"control" to .865f)+greeting))
        assertTrue(UnifiedContextEngine.leadingSections(emptyList()).isEmpty())
    }

    @Test fun canonicalNotesUseExistingIndexWithoutArchiveAndRemoveObsoleteVectors()=runBlocking{
        val index=FakeIndex()
        val engine=UnifiedContextEngine(index,FakeEmbedding(),"e5-test-v1")
        val notes="[Pengetahuan pengguna] special project => alpha target\n[Pengetahuan pengguna] unrelated => cooking"
        val first=engine.retrieve(emptyList(),"needle",notes,true)
        assertEquals(listOf("special project"),first.memoryTopics)
        assertTrue(first.selectedMemory.contains("alpha target"))
        assertFalse(first.selectedMemory.contains("cooking"))
        val removed=engine.retrieve(emptyList(),"needle","[Pengetahuan pengguna] unrelated => cooking",true)
        assertTrue(removed.memoryTopics.isEmpty())
        assertFalse(removed.selectedMemory.contains("alpha target"))
        assertEquals(1,index.sourceHashes.size)
        engine.close()
    }

    @Test fun explicitFactRevisionKeepsOlderTopicOutOfCurrentContext() = runBlocking {
        val index = FakeIndex()
        val engine = UnifiedContextEngine(index, FakeEmbedding(), "e5-test-v1")
        val old = listOf(
            Message("old-user", "user", "Aksara architecture uses the old design", at = 10),
            Message("old-answer", "assistant", "needle old design", at = 11)
        )
        val current = listOf(
            Message("new-user", "user", "Aksara architecture uses the new design", at = 30),
            Message("new-answer", "assistant", "needle new design", at = 31)
        )
        val stamps = listOf(FactStamp("Aksara architecture", 2, 20))
        engine.rebuildIndex(old + current, true, stamps)
        assertFalse(index.sourceHashes.contains(hash("old-user")))
        val result = engine.retrieve(old + current, "needle architecture", "", true,
            semanticMessages = old + current,
            factStamps = stamps)
        assertFalse(result.history.any { it.id == "old-user" || it.id == "old-answer" })
        assertFalse(result.semanticMatches.any { it.id == "old-user" })
        assertTrue(result.history.any { it.id == "new-user" })
        engine.close()
    }

    @Test fun shortFactTopicUsesWholeWordBoundary() {
        val rows = listOf(Message("one", "user", "AI design", at = 1),
            Message("two", "assistant", "old", at = 2),
            Message("three", "user", "AIRA design", at = 1),
            Message("four", "assistant", "unrelated", at = 2))
        val filtered = my.aksara.nativeapp.feature.chat.ContextPolicy.withoutSupersededPairs(
            rows, listOf(FactStamp("AI", 2, 10, forgotten = true)))
        assertEquals(listOf("three", "four"), filtered.map { it.id })
    }

    @Test fun archiveSearchReadsTheIndexWithoutChangingIt() = runBlocking {
        val index = FakeIndex()
        val engine = UnifiedContextEngine(index, FakeEmbedding(), "e5-test-v1")
        engine.rebuildIndex(eligibleAndExcludedRows(), true)
        val before = index.sourceHashes.toSet()
        val found = engine.searchArchive("needle", 4)
        assertTrue(found.isNotEmpty())
        assertTrue(found.all { it.sourceIdHash in before })
        assertEquals(before, index.sourceHashes)
        engine.close()
    }

    @Test fun semanticRecallCanUseAnOlderSessionWithoutMakingItChronologicalHistory() = runBlocking {
        val index = FakeIndex()
        val engine = UnifiedContextEngine(index, FakeEmbedding(), "e5-test-v1")
        val old = listOf(
            Message("old-user", "user", "Earlier planning", at = 1),
            Message("old-answer", "assistant", "needle answer", at = 2)
        )
        val current = listOf(
            Message("current-user", "user", "Current question", at = 3),
            Message("current-answer", "assistant", "Current answer", at = 4)
        )
        engine.rebuildIndex(old + current, true)
        val result = engine.retrieve(current, "needle query", "", true,
            maxHistoryChars = 4000, semanticMessages = old + current)
        assertTrue("semantic=${result.semanticMatches.map { it.id }} history=${result.history.map { it.id }}",
            result.semanticMatches.any { it.id == "old-user" })
        assertTrue(result.history.first { it.id == "old-user" }.text.startsWith("[Memori semantik setempat"))
        engine.close()
    }

    @Test fun archiveRebuildDoesNotDropAnEligibleTurnBeyondTheFormerWindow() = runBlocking {
        val index = FakeIndex()
        val engine = UnifiedContextEngine(index, FakeEmbedding(), "e5-test-v1")
        val archive = buildList {
            add(Message("old-user", "user", "Old planning"))
            add(Message("old-answer", "assistant", "needle answer"))
            repeat(130) { n ->
                add(Message("u$n", "user", "Ordinary topic $n"))
                add(Message("a$n", "assistant", "Ordinary answer $n"))
            }
        }
        assertEquals(131, engine.rebuildIndex(archive, true))
        assertTrue(index.sourceHashes.contains(hash("old-user")))
        engine.close()
    }

    @Test fun rebuildIndexesOnlyEligibleCompleteNonPrivatePairs() = runBlocking {
        val index = FakeIndex()
        val embedding = FakeEmbedding()
        val engine = UnifiedContextEngine(index, embedding, "e5-test-v1")
        val rows = eligibleAndExcludedRows()

        assertEquals(9, engine.rebuildIndex(rows, memoryEnabled = true))
        assertEquals(
            setOf("eligible-user", *(1..8).map { "recent-user-$it" }.toTypedArray()).map { hash(it) }.toSet(),
            index.sourceHashes
        )
        listOf("private-user", "card-user", "memory-user", "partial-user", "local-user")
            .forEach { assertFalse("$it must not enter the semantic index", hash(it) in index.sourceHashes) }
        assertEquals("e5-test-v1", index.modelVersion)
        engine.close()
    }

    @Test fun semanticRecallCarriesLocalArchiveProvenanceAndStaysWithinBudget() = runBlocking {
        val index = FakeIndex()
        val embedding = FakeEmbedding()
        val engine = UnifiedContextEngine(index, embedding, "e5-test-v1")
        val rows = eligibleAndExcludedRows()
        engine.rebuildIndex(rows, memoryEnabled = true)

        val result = engine.retrieve(rows, "needle query", "", memoryEnabled = true, maxHistoryChars = 5000)
        assertTrue(result.semanticMatches.any { it.id == "eligible-user" })
        // A canonical active-session anchor need not be relabelled as a semantic addition.
        assertTrue(result.history.any {
            it.id == "eligible-user" && (it.text=="alpha target: keputusan tentang reka bentuk" ||
                it.text.startsWith("[Memori semantik setempat"))
        })
        assertTrue(result.history.any { it.id == "eligible-answer" })
        assertTrue(result.history.sumOf { it.text.length } <= 5000)
        assertFalse(result.history.any { it.text.contains("kucing") })
        assertFalse(result.history.any { it.text.contains("4111 1111") })
        engine.close()
    }

    @Test fun knowledgeGraphRecallsRelatedTurnsAlongsideE5WithoutEmbeddingMatch() = runBlocking {
        val index = FakeIndex()
        val embedding = FakeEmbedding()
        val graph = InMemoryKnowledgeGraphStore()
        val engine = UnifiedContextEngine(index, embedding, "e5-test-v1", graph)
        val rows = eligibleAndExcludedRows()
        engine.rebuildIndex(rows, memoryEnabled = true)

        val result = engine.retrieve(rows, "bentuk", "", memoryEnabled = true, maxHistoryChars = 1000)
        assertTrue(result.graphMatches.any { it.id == "eligible-user" })
        // The target turn can already be selected by ContextPolicy; provenance is only
        // added when graph retrieval contributes a turn that is not already in history.
        assertTrue(result.history.any { it.id == "eligible-user" })
        assertTrue(result.history.sumOf { it.text.length } <= 1000)
        engine.close()
    }

    @Test fun localDocumentRecallPreservesPageSourcesAndRanksRelevantChunks() = runBlocking {
        val engine = UnifiedContextEngine(FakeIndex(), FakeEmbedding(), "e5-test-v1")
        val document = "Halaman 1:\nUnrelated material about cooking and travel.\n\n" +
            "Halaman 2:\nalpha target details about the requested design decision."
        val result = engine.retrieveDocument("needle query", document, "notes.pdf")
        assertEquals(2, result.totalChunks)
        assertEquals(1, result.selectedChunks)
        assertTrue(result.text.contains("notes.pdf · Page 2"))
        assertTrue(result.text.contains("alpha target"))
        assertFalse(result.text.contains("Unrelated material"))
        engine.close()
    }

    @Test fun longQueryTailStillRanksDocumentInsteadOfReturningFirstPage() = runBlocking {
        val engine = UnifiedContextEngine(FakeIndex(), FakeEmbedding(), "e5-test-v1")
        val document = "Halaman 1:\nUnrelated material about cooking and travel.\n\n"+
            "Halaman 2:\nalpha target details about the requested design decision."
        val question="background ".repeat(500)+"needle query"
        val windows=engine.semanticQueryWindows(question)
        assertTrue(windows.size>1)
        assertTrue(windows.last().contains("needle query"))
        val result=engine.retrieveDocument(question,document,"notes.pdf")
        assertTrue(result.text.contains("alpha target"))
        // The fake embedding also matches the unrelated page for the background windows.
        // The contract is that the tail target is no longer lost, not that all other pages disappear.
        engine.close()
    }
    @Test fun contextCandidateRankingDoesNotLoseTheMiddleOfLongSessions(){
        val rows=(1..200).flatMap{i->listOf(
            Message("user-$i","user",if(i==50)"unique heliotrope architecture" else "ordinary conversation $i"),
            Message("assistant-$i","assistant",if(i==50)"heliotrope design decision" else "ordinary response $i"))}
        val selected=my.aksara.nativeapp.feature.chat.ContextPolicy.selectHistory(rows,"heliotrope architecture",maxChars=12000,maxTurns=24)
        assertTrue(selected.any{it.id=="user-50"})
        assertTrue(selected.any{it.id=="assistant-50"})
        assertTrue(selected.size<=24)
    }
    @Test fun theEndOfALongDocumentIsFoundAndTheAnswerIsToldWhatIsMissing() = runBlocking {
        val document = (1..400).joinToString("\n") { "# Part $it\n" + (if (it == 399) "the zirconium clause " else "ordinary words ").repeat(30) }
        val engine = UnifiedContextEngine(FakeIndex(), FakeEmbedding(), "e5-test-v1")
        val chunker = my.aksara.nativeapp.feature.chat.DocumentTextChunker
        val all = chunker.chunk(document)
        assertEquals(400, all.size)
        val candidates = chunker.candidates("what does the zirconium clause say", all)
        assertTrue(candidates.size <= 80)
        assertTrue(candidates.any { it.location == "Part 399" })
        assertTrue(candidates.any { it.location == "Part 1" })
        for (recall in listOf(chunker.lexical("zirconium clause", document, "long.txt"), engine.retrieveDocument("needle query", document, "long.txt"))) {
            assertTrue(recall.text.length <= chunker.WHOLE_CHARS)
            assertTrue(recall.text.startsWith("[Excerpts: ${recall.selectedChunks} of 400 parts"))
        }
        assertTrue(chunker.lexical("zirconium clause", document, "long.txt").text.contains("zirconium"))
        engine.close()
    }
    @Test fun documentChunkerKeepsMarkdownSectionNamesAndBoundsChunkCount() {
        val source = "# First section\n" + "alpha ".repeat(900) + "\n## Second section\nbeta"
        val chunks = my.aksara.nativeapp.feature.chat.DocumentTextChunker.chunk(source)
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.size <= 80)
        assertTrue(chunks.any { it.location == "First section" })
        assertTrue(chunks.any { it.location == "Second section" })
    }

    @Test fun memoryOffAndPrivateQueriesNeverExposeSavedMemoryNotes() = runBlocking {
        val engine = UnifiedContextEngine(FakeIndex(), FakeEmbedding(), "e5-test-v1")
        val rows = listOf(
            Message("history-user", "user", "alpha target"),
            Message("history-answer", "assistant", "A bounded historical answer")
        )
        val notes = "[Pilihan pengguna] Prefer jawapan ringkas tentang alpha"
        val disabled = engine.retrieve(rows, "alpha", notes, memoryEnabled = false)
        assertEquals("", disabled.selectedMemory)
        assertTrue(disabled.semanticMatches.isEmpty())
        val privateQuery = engine.retrieve(rows, "kata laluan aku ialah kucing", notes, memoryEnabled = true)
        assertEquals("", privateQuery.selectedMemory)
        assertTrue(privateQuery.semanticMatches.isEmpty())
        engine.close()
    }

    @Test fun memoryOffClearsDerivedIndexAndPrivateQueryDoesNotEmbed() = runBlocking {
        val index = FakeIndex()
        val embedding = FakeEmbedding()
        val graph = InMemoryKnowledgeGraphStore()
        val engine = UnifiedContextEngine(index, embedding, "e5-test-v1", graph)
        val rows = eligibleAndExcludedRows()
        engine.rebuildIndex(rows, memoryEnabled = true)
        val before = embedding.calls
        assertTrue(graph.findNodeByNormalizedLabel("concept", hash("alpha")) != null)

        engine.retrieve(rows, "kata laluan aku ialah kucing", "", memoryEnabled = true)
        assertEquals(0, engine.rebuildIndex(rows, memoryEnabled = false))
        assertEquals(before, embedding.calls)
        assertTrue(index.sourceHashes.isEmpty())
        assertTrue(index.clearCount > 0)
        assertTrue(graph.findNodeByNormalizedLabel("concept", hash("alpha")) == null)
        engine.close()
    }

    @Test fun newLocalProviderModelCannotEnterCloudHistoryOrDerivedIndex() = runBlocking {
        val index = FakeIndex()
        val engine = UnifiedContextEngine(index, FakeEmbedding(), "e5-test-v1")
        val rows = listOf(
            Message("local-request","user","lihat fail projek"),
            Message("local-result","assistant","private workspace list",provider="aksara_local",model="future-autonomous-model"),
            Message("normal-request","user","alpha target"),
            Message("normal-result","assistant","normal response",provider="gemini"))
        val filtered = my.aksara.nativeapp.feature.chat.NativeEpisodicMemory.cloudHistory(rows)
        assertEquals(listOf("normal-request","normal-result"),filtered.map{it.id})
        assertEquals(1,engine.rebuildIndex(rows,true))
        assertFalse(hash("local-request") in index.sourceHashes)
        assertFalse(engine.indexCompletedTurn(rows[0],rows[1],true))
        engine.close()
    }

    @Test fun incompleteAssistantCannotPairWithLaterOrphanAnswer() = runBlocking {
        val index=FakeIndex()
        val engine=UnifiedContextEngine(index,FakeEmbedding(),"e5-test-v1")
        val rows=listOf(Message("u","user","alpha target"),
            Message("partial","assistant","incomplete",incomplete=true),
            Message("orphan","assistant","unrelated answer"))
        assertEquals(0,engine.rebuildIndex(rows,true))
        engine.close()
    }


    @Test fun staleVectorAndGraphCannotReattachAnOrphanAfterIncompleteAnswer() = runBlocking {
        val index=FakeIndex()
        val graph=InMemoryKnowledgeGraphStore()
        val engine=UnifiedContextEngine(index,FakeEmbedding(),"e5-test-v1",graph)
        val user=Message("old-user","user","alpha target")
        val valid=Message("old-answer","assistant","alpha result")
        engine.rebuildIndex(listOf(user,valid),true)
        val changed=listOf(user,valid.copy(incomplete=true),Message("orphan","assistant","unrelated answer"))
        val result=engine.retrieve(changed,"alpha needle", "",true)
        assertTrue(result.semanticMatches.isEmpty())
        assertTrue(result.graphMatches.isEmpty())
        engine.close()
    }

    @Test fun graphConceptsIgnoreCapitalizationAndRankMultipleMatchesFirst() = runBlocking {
        val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1",InMemoryKnowledgeGraphStore())
        val rows=listOf(
            Message("single","user","ARCHITECTURE notes",at=200),
            Message("single-answer","assistant","ordinary explanation"),
            Message("double","user","Architecture RETRIEVAL decision",at=100),
            Message("double-answer","assistant","specific design")
        )
        engine.rebuildIndex(rows,true)
        val result=engine.retrieve(rows,"ARCHITECTURE Retrieval","",true)
        assertEquals(listOf("double","double-answer","single","single-answer"),result.graphMatches.map{it.id})
        engine.close()
    }

    @Test fun semanticBudgetRemainsBoundedAndNeverDuplicatesRecallRows() = runBlocking {
        val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1",InMemoryKnowledgeGraphStore())
        val rows=eligibleAndExcludedRows()
        engine.rebuildIndex(rows,true)
        val result=engine.retrieve(rows,"alpha target","",true,maxHistoryChars=1000,maxHistoryTurns=8)
        assertTrue(result.history.size<=8)
        assertTrue(result.history.sumOf{it.text.length}<=1000)
        assertEquals(result.history.size,core(result).distinct().size)
        engine.close()
    }

    private fun eligibleAndExcludedRows(): List<Message> {
        val rows = mutableListOf(
            Message("eligible-user", "user", "alpha target: keputusan tentang reka bentuk"),
            Message("eligible-answer", "assistant", "alpha answer: keputusan disimpan dalam arkib")
        )
        rows += listOf(
            Message("private-user", "user", "kata laluan akaun aku ialah kucing"),
            Message("private-answer", "assistant", "token rahsia"),
            Message("card-user", "user", "kad kredit 4111 1111 1111 1111"),
            Message("card-answer", "assistant", "nombor kad diterima"),
            Message("memory-user", "user", "ingat sesi lama: alpha target"),
            Message("memory-answer", "assistant", "Petikan arkib lama"),
            Message("partial-user", "user", "perbualan tidak lengkap"),
            Message("partial-answer", "assistant", "jawapan separa", incomplete = true),
            Message("local-user", "user", "diagnostik tempatan"),
            Message("local-answer", "assistant", "log peranti", model = "native-episodic-v1")
        )
        for (number in 1..8) {
            rows += Message("recent-user-$number", "user", "topik biasa nombor $number")
            rows += Message("recent-answer-$number", "assistant", "jawapan biasa nombor $number")
        }
        return rows
    }

    private class FakeEmbedding : TextEmbeddingRuntime {
        var calls = 0
        override fun embed(text: String, purpose: EmbeddingPurpose): FloatArray {
            calls++
            return if ("needle" in text || "alpha target" in text) floatArrayOf(1f, 0f)
            else floatArrayOf(0f, 1f)
        }
    }

    private class FakeIndex : VectorIndex {
        private data class Row(val version: String, val vector: FloatArray, val content: String = "")
        private val rows = linkedMapOf<String, Row>()
        var modelVersion: String? = null
        var clearCount = 0
        val sourceHashes get() = rows.keys.toSet()

        override fun upsert(sourceId: String, modelVersion: String, vector: FloatArray) {
            this.modelVersion = modelVersion
            rows[hash(sourceId)] = Row(modelVersion, VectorMath.normalized(vector)); broken -= hash(sourceId)
        }

        override fun upsert(sourceId: String, modelVersion: String, vector: FloatArray, content: String) {
            upsert(sourceId, modelVersion, vector)
            rows[hash(sourceId)] = rows.getValue(hash(sourceId)).copy(content = content)
        }
        override fun contents(modelVersion: String) = rows.filterValues { it.version == modelVersion }.mapValues { it.value.content }
        /** Rows whose vector can no longer be decrypted; a search skips them, as the real index does. */
        val broken = mutableSetOf<String>()
        override fun damaged(sourceHash: String, modelVersion: String) = sourceHash in broken || rows[sourceHash]?.version != modelVersion
        override fun deleteHashes(sourceHashes: Collection<String>) = sourceHashes.count { rows.remove(it) != null }

        override fun search(query: FloatArray, modelVersion: String, limit: Int): List<VectorMatch> =
            rows.mapNotNull { (id, row) ->
                if (row.version != modelVersion || id in broken) null
                else VectorMatch(id, VectorMath.cosineNormalized(VectorMath.normalized(query), row.vector))
            }.sortedByDescending { it.similarity }.take(limit)

        override fun deleteSource(sourceId: String): Int = if (rows.remove(hash(sourceId)) != null) 1 else 0
        override fun retainModelVersions(modelVersions: Set<String>): Int {
            val before = rows.size
            rows.entries.removeAll { it.value.version !in modelVersions }
            return before - rows.size
        }
        override fun clear(): Int {
            val count = rows.size
            rows.clear()
            clearCount++
            return count
        }
    }

    companion object {
        private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    @Test fun fictionalRecallKeepsSourceAcrossSessionsAndDoesNotEnterOwnerNotes()=runBlocking{
        val engine=UnifiedContextEngine(FakeIndex(),FakeEmbedding(),"e5-test-v1")
        val archive=listOf(Message("u","user","alpha target",at=1),
            Message("a","assistant","Imaginary neuroscience claim.",at=2,provider="first"))
        val evidence=DreamingKnowledge.Entry(DreamingKnowledge.Kind.FICTION,archive[1].text,"a","first",2)
        val otherSession=listOf(Message("later","user","unrelated turn",at=3),
            Message("response","assistant","Another answer",at=4,provider="second"))
        engine.rebuildIndex(archive,true)
        val recalled=engine.retrieve(otherSession,"needle",evidence.row(),true,
            semanticMessages=archive+otherSession,semanticSessionStarts=listOf("u","later"))
        val source=recalled.history.single{it.id=="a"}
        assertEquals("first",source.provider)
        assertTrue(source.text.contains("Fiksyen"))
        assertFalse(recalled.selectedMemory.contains("Imaginary"))
        assertFalse(engine.retrieve(otherSession,"needle",evidence.row(),false).history.any{it.id=="a"})
        engine.close()
    }
}
