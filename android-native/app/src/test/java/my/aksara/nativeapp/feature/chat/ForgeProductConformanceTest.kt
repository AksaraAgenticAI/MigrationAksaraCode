package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Forge host-only behavioral checks of actual production functions, no network or Android device. */
class ForgeProductConformanceTest {
    @Test fun livingMemoryE5AndOwnerControlFixtures(){
        val engine=my.aksara.nativeapp.UnifiedContextEngineTest()
        engine.e5FirstDreamingWarmsExistingIndexWithoutGenerativeModelAndDoesNotRepeatWork()
        engine.e5IdleArchiveResumesAfterResourcePauseWithoutRebuildingCompletedRows()
        engine.e5NeighborhoodsExtendRecallOnlyWithIndependentSubjectEvidence()
        engine.e5DreamingAssociatesMatchingCanonicalNoteWithExactOwnerSource()
        engine.livingMemoryRetainsAdjacentContextOnlyInsideOriginalSession()
        engine.livingMemoryRecallsDirectOwnerEvidenceWithoutVectorOrGraphMatch()
        val profile=AksaraMemoryProfileTest()
        profile.livingMemoryEnrichmentQueueIsIdempotentAndLeavesExplicitManagementAlone()
        profile.livingMemoryEnrichmentAddsGroundedAttributesWithoutRewritingExistingNotes()
        AksaraLearningRetrievalTest().livingMemoryDeliveryDeduplicatesEquivalentFormattingButRetainsDistinctClaims()
    }

    @Test fun canonicalMemoryCapacityRetrievalAndDeletionFixtures(){
        var notes=(1..500).joinToString("\n"){n->"[Pengetahuan pengguna] record$n => item$n"}
        notes=AksaraMemoryProfile.learn(notes,"nama projek aku Orchid")
        assertTrue(notes.lines().size>500)
        val probes=listOf("apa nama projek aku","What is my project name?","projek utama")
        val timings=mutableListOf<Long>()
        var relevant=0
        for(q in probes){
            val start=System.nanoTime()
            val selected=ContextPolicy.selectMemory(notes,q)
            timings.add(System.nanoTime()-start)
            if(selected.contains("Orchid"))relevant++
            assertFalse(selected.contains("record499"))
        }
        assertEquals(probes.size,relevant)
        assertTrue(timings.all{it>=0})
        val before=my.aksara.nativeapp.core.storage.SavedConversationContext(memoryNotes=notes)
        val deleted=AksaraContinuousLearning.stampFactChanges(before,
            notes.lines().filterNot{it.contains("Projek utama => Orchid")}.joinToString("\n"),100)
        assertFalse(ContextPolicy.selectMemory(deleted.memoryNotes,"nama projek aku").contains("Orchid"))
        assertTrue(deleted.learning.factStamps.any{it.forgotten})
    }

    @Test fun providerHardEvidenceOverridesStaleOnlineLabel() {
        val statuses = listOf("online", " ONLINE ", "ready", "offline", "error", "")
        val cases = mapOf(400 to "misconfigured", 401 to "auth error", 402 to "rate limited",
            403 to "auth error", 404 to "misconfigured", 429 to "rate limited")
        for (status in statuses) for ((http, expected) in cases) {
            assertEquals("status=$status http=$http", expected, ProviderConnectionStatus.state(status, http))
        }
        for (http in 200..299) assertEquals("online", ProviderConnectionStatus.state(" ONLINE ", http))
        for (http in 500..599) assertEquals("degraded", ProviderConnectionStatus.state("online", http))
        for (reason in listOf("probe_not_attempted", "probe_inconclusive", "metadata_inconclusive"))
            assertEquals("unverified", ProviderConnectionStatus.state("online", reason = reason))
        assertEquals("cooldown", ProviderConnectionStatus.state("online", reason = "cooldown"))
        assertEquals("timeout", ProviderConnectionStatus.state("online", reason = "probe_timeout"))
    }

    @Test fun latestRefreshGateMatchesSequentialOwnershipModel() {
        val gate = LatestRefreshGate()
        val issued = mutableListOf<Long>()
        val random = Random(135)
        repeat(1000) {
            if (issued.isEmpty() || random.nextBoolean()) {
                val id = gate.begin()
                if (issued.isNotEmpty()) assertTrue(id > issued.last())
                issued.add(id)
            }
            val candidate = issued[random.nextInt(issued.size)]
            assertEquals(candidate == issued.last(), gate.isCurrent(candidate))
            assertTrue(gate.isCurrent(issued.last()))
        }
        for (id in issued.dropLast(1)) assertFalse(gate.isCurrent(id))
    }

    @Test fun archiveMergeRetainsStableIdsOrderAndLatestVersions() {
        val random = Random(136)
        repeat(256) { trial ->
            fun rows(label: String) = List(random.nextInt(0, 36)) { index ->
                Message("id-${random.nextInt(0, 24)}", "user", "$label-$trial-$index", index.toLong())
            }
            val archive = rows("archive")
            val current = rows("current")
            val combined = archive + current
            val actual = mergeSessionArchive(archive, current)
            val order = combined.map { it.id }.distinct()
            assertEquals(order, actual.map { it.id })
            assertEquals(order.map { id -> combined.last { it.id == id } }, actual)
            assertEquals(actual, mergeSessionArchive(actual, current))
            assertEquals(actual, mergeSessionArchive(actual, emptyList()))
        }
    }

    @Test fun resumedArchiveInsertsNewTurnsBeforeNextSession() {
        fun message(id: String, text: String = id) = Message(id, "user", text, 1L)
        val archive = listOf(message("a"), message("b"), message("c"), message("d"))
        val current = listOf(message("a", "updated"), message("b"), message("e"))
        val actual = mergeActiveSessionArchive(archive, current, listOf("a", "c"))
        assertEquals(listOf("a", "b", "e", "c", "d"), actual.map { it.id })
        assertEquals("updated", actual.first().text)
        assertEquals(actual, mergeActiveSessionArchive(actual, current, listOf("a", "c")))
    }

    @Test fun resumedArchiveAtEndRetainsUpdatesAndFirstNewVersion() {
        fun message(id: String, text: String = id) = Message(id, "user", text, 1L)
        val archive = listOf(message("a"), message("b"), message("c"))
        val current = listOf(message("c","updated"),message("d","first"),message("d","later"))
        val actual = mergeActiveSessionArchive(archive,current,listOf("a","c"))
        assertEquals(listOf(message("a"),message("b"),message("c","updated"),message("d","first")),actual)
        assertEquals(archive,mergeActiveSessionArchive(archive,listOf(message("c")),listOf("a","c")))
    }

    @Test(timeout = 20000) fun concurrentRefreshOwnershipRejectsAllStaleIds() {
        val workers = 8
        val perWorker = 128
        val pool = java.util.concurrent.Executors.newFixedThreadPool(workers)
        try {
            repeat(4) {
                val gate = LatestRefreshGate()
                val start = java.util.concurrent.CyclicBarrier(workers)
                val futures = (0 until workers).map {
                    pool.submit<List<Long>> {
                        start.await(5, java.util.concurrent.TimeUnit.SECONDS)
                        val ids = java.util.ArrayList<Long>()
                        repeat(perWorker) { ids.add(gate.begin()) }
                        ids
                    }
                }
                val ids = futures.flatMap { it.get(5, java.util.concurrent.TimeUnit.SECONDS) }
                assertEquals((1L..(workers * perWorker).toLong()).toList(), ids.sorted())
                val latest = ids.maxOrNull()!!
                assertEquals(listOf(latest), ids.filter(gate::isCurrent))
                val successor = gate.begin()
                assertFalse(gate.isCurrent(latest))
                assertTrue(gate.isCurrent(successor))
            }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test fun intelligenceRoutingAndRecallOfflineCases() {
        val enabled = setOf("public-context7", "public-deepwiki", "public-exa")
        val routing = listOf(
            Triple("Guna Context7 untuk Kotlin Compose", enabled, listOf("public-context7")),
            Triple("Guna DeepWiki untuk Kotlin", enabled, listOf("public-deepwiki")),
            Triple("Guna Context7 tetapi jangan cari", enabled, emptyList<String>()),
            Triple("Guna Context7 untuk token rahsia", enabled, emptyList<String>()),
            Triple("Terangkan fungsi MCP", enabled, emptyList<String>()),
            Triple("Guna Context7 untuk Compose", emptySet<String>(), emptyList<String>())
        )
        routing.forEachIndexed { index, (question, ids, expected) ->
            assertEquals("routing case $index", expected, McpChatTools.targets(question, ids))
        }
        val turns = listOf(
            Message("u1", "user", "Topik pertama", 1L),
            Message("a1", "assistant", "Jawapan", 2L),
            Message("u2", "user", "Topik kedua", 3L)
        )
        val first = ContextPolicy.sessionRecall(turns, "Apa mesej pertama aku?")
        val last = ContextPolicy.sessionRecall(turns, "Apa mesej terakhir aku?")
        assertTrue(first.orEmpty().endsWith("Topik pertama"))
        assertTrue(last.orEmpty().endsWith("Topik kedua"))
        assertNull(ContextPolicy.sessionRecall(turns, "Terangkan Kotlin"))
        assertNull(McpChatTools.parse("""{"index":0,"arguments":{},"approved":true}"""))
        assertNull(McpChatTools.parse("""{"index":0,"arguments":{},"endpoint":"https://other.test"}"""))

    }

    @Test fun retainedHistoryRetrievalAndPrivacyCases() {
        // Labeled local retrieval fixtures; older than both previous scan cutoffs.
        val ancient=listOf(
            Message("old","user","Kotlin coroutine cancellation contract",10L),
            Message("old-answer","assistant","Structured cancellation test",11L)
        )+(1..60).flatMap{n->listOf(
            Message("older-u$n","user","Gardening flowers",20L+n*2),
            Message("older-a$n","assistant","Plant care",21L+n*2)
        )}
        val newer=(1..45).flatMap{n->listOf(
            Message("new-u$n","user","Travel destination",1000L+n*2),
            Message("new-a$n","assistant","Train schedule",1001L+n*2)
        )}
        val archive=ancient+newer
        val starts=listOf("old")+(1..45).map{"new-u$it"}
        val hits=NativeEpisodicMemory.retrieve(archive,starts,emptySet(),"Kotlin coroutine")
        assertEquals("Expected one relevant retained historical exchange",1,hits.size)
        assertEquals("Kotlin coroutine cancellation contract",hits.single().user)
        assertTrue(NativeEpisodicMemory.retrieve(archive,starts,setOf("old"),"Kotlin coroutine").isEmpty())
        assertTrue(NativeEpisodicMemory.retrieve(archive,starts,emptySet(),"astronomy telescope").isEmpty())
        val exact=NativeEpisodicMemory.archiveBoundary("apa mesej pertama aku dalam semua sesi")!!
        assertTrue(NativeEpisodicMemory.recallArchiveBoundary(archive,emptyList(),emptySet(),exact)
            .endsWith("Kotlin coroutine cancellation contract"))
        var checks=0
        assertThrows(kotlinx.coroutines.CancellationException::class.java){
            NativeEpisodicMemory.retrieve(archive,starts,emptySet(),"Kotlin",checkCancelled={
                if(++checks==4)throw kotlinx.coroutines.CancellationException("fixture")
            })
        }
        val privateRows=listOf(
            Message("private-u","user","Kotlin token rahsia",100L),
            Message("private-a","assistant","private reply",101L)
        )
        assertEquals(1,NativeEpisodicMemory.retrieve(privateRows,listOf("private-u"),emptySet(),"Kotlin").size)
        assertTrue(NativeEpisodicMemory.retrieve(privateRows,listOf("private-u"),emptySet(),"Kotlin",cloud=true).isEmpty())

    }

    @Test fun relevantContextSurvivesVerboseRecentExchange() {
        val rows=listOf(Message("opening","user","Opening"),Message("opening-a","assistant","Introduction"),
            Message("decision","user","Kotlin correction: kekalkan coroutine scope asal"),
            Message("decision-a","assistant","Scope asal dikekalkan"))+
            (1..6).flatMap{n->listOf(Message("u$n","user","Unrelated topic $n"),Message("a$n","assistant","Unrelated reply $n"))}+
            listOf(Message("long-u","user","x".repeat(30000)),Message("long-a","assistant","y".repeat(30000)))
        for(budget in listOf(4000,6000,12000)){
            val selected=ContextPolicy.selectHistory(rows,"Kotlin coroutine",budget,24)
            assertTrue("Older relevant decision at budget $budget",selected.any{it.id=="decision"})
            assertTrue(selected.any{it.id=="decision-a"})
            assertTrue(selected.any{it.id=="long-u"})
            assertTrue(selected.any{it.id=="long-a"})
            assertTrue(selected.sumOf{it.text.length}<=budget)
            assertTrue(selected.size<=24)
        }
    }

    @Test fun sensitiveInputNeverWidensPublicRoutingOrReflection() {
        for(question in listOf("cari sumber kad kredit","semak iban","cari di web 4111 1111 1111 1111","cari sumber tarikh lahir")){
            val payload=org.json.JSONObject().put("question",question).put("contextFallback",true)
            val plan=my.aksara.nativeapp.core.network.NativeRequestPolicy.prepare(payload).getJSONObject("nativePlan")
            assertTrue(question,plan.getBoolean("private"))
            assertFalse(question,plan.getBoolean("search"))
            assertFalse(question,plan.getBoolean("contextFallback"))
            assertTrue(question,plan.isNull("publicQuery"))
            assertEquals(question,1,plan.getJSONArray("providers").length())
        }
        val answer=my.aksara.nativeapp.core.network.ChatEvent.Done("Prosedur ujian ".repeat(12),"gemini",emptyList())
        assertTrue(AksaraReflection.eligible("Cara menguji Kotlin secara terasing",answer))
        assertTrue(AksaraReflection.eligible("Cara mengira token LLM untuk projek peribadi",answer))
        assertTrue(AksaraReflection.eligible("Cara menguji GitHub issue 123456",answer))
        assertFalse(AksaraReflection.eligible("Cara menguji API authorization: abcdef",answer))
        assertFalse(AksaraReflection.eligible("Cara menguji 4111 1111 1111 1111",answer))
        assertFalse(NativeLearningQuality.safeLesson("contoh","simpan 4111 1111 1111 1111"))
        assertTrue(NativeLearningQuality.safeLesson("Kotlin","uji coroutine secara terasing"))
    }

    @Test fun evidenceGraphRejectsUnreportedSourceAndEmptyOverlap() {
        val payload=org.json.JSONObject("""{"evidenceGraph":{"sources":[{"id":"s1","url":"https://example.org/reported"},{"id":"s2","url":"https://example.org/unreported"}],"claims":[{"id":"c1","text":"fixture","edges":[{"source":"s1","relation":"lexical_overlap"},{"source":"s2","relation":"cited"}]}]}}""")
        val links=my.aksara.nativeapp.core.network.NativeEvidenceLinks.parse(payload,setOf("https://example.org/reported"))
        assertEquals(1,links.size)
        assertEquals("https://example.org/reported",links.single().sourceUrl)
        assertEquals("cited",links.single().relation)
        assertTrue(links.single().matchedTerms.isEmpty())
        assertEquals("",links.single().evidenceExcerpt)
    }

    @Test fun localGenerativeHistoryRemainsPrivate() {
        val fixture=LocalChatRouteTest()
        fixture.explicitLocalPrefixFailsClosedAcrossHistoryEvenWithoutAnswer()
        fixture.legacyAndSerializationExcludeLocalTurnsButKeepOrdinaryHistory()
        fixture.localContextReusesCompletedConversationAndExcludesDiagnostics()
        fixture.persistedPlainLocalPromptRemainsPrivateWithoutAssistant()
        fixture.privateReplaySurvivesProviderChangeAndEditedPrefix()
        fixture.adaptiveMenuRoutesKeepProviderDetailBackStack()
    }

    @Test fun durableRecoveryNeverRequeuesStartedWorkOrTrustsMissingArtifacts() {
        val states = listOf("queued","running","recoverable","interrupted","complete","partial","failed")
        for (state in states) for (artifact in listOf(false,true)) for (checkpoint in listOf(false,true)) {
            val entry = AutonomousTaskQueue.Entry("fixture", "/agent local: fixture", 1, state)
            val actual = AutonomousTaskQueue.recoveryState(entry, artifact, checkpoint)
            if (state != "queued") assertNotEquals("queued", actual)
            if (!artifact && state in listOf("complete","partial")) assertEquals("interrupted", actual)
            if (!artifact && state in listOf("running","interrupted","recoverable"))
                assertEquals(if (checkpoint) "recoverable" else "interrupted", actual)
            if (state in listOf("queued","failed")) assertEquals(state, actual)
            if (artifact && state in listOf("running","interrupted","recoverable")) assertEquals("complete", actual)
        }
        val entries = listOf(
            AutonomousTaskQueue.Entry("a","/agent local: a",0),
            AutonomousTaskQueue.Entry("b","/agent local: b",2,"running"),
            AutonomousTaskQueue.Entry("c","/agent local: c",2),
            AutonomousTaskQueue.Entry("d","/agent local: d",2),
            AutonomousTaskQueue.Entry("e","/agent local: e",1,"complete")
        )
        assertEquals(listOf("c","d","a"), AutonomousTaskQueue.ordered(entries).map { it.id })
    }
}
