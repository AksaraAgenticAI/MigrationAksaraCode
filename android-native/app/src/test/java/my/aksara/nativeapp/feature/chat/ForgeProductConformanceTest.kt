package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/** Forge host-only behavioral checks of actual production functions, no network or Android device. */
class ForgeProductConformanceTest {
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
