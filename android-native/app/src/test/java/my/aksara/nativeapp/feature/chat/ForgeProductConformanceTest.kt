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
}
