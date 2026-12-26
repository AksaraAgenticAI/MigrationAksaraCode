package my.aksara.nativeapp

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import my.aksara.nativeapp.core.embedding.TextEmbeddingRuntime
import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.VectorIndex
import my.aksara.nativeapp.core.storage.VectorMatch
import my.aksara.nativeapp.core.storage.VectorMath
import my.aksara.nativeapp.feature.chat.NativeEpisodicMemory
import my.aksara.nativeapp.feature.chat.UnifiedContextEngine
import org.junit.Assert.*
import org.junit.Test

/**
 * E5-first episodic recall over the real engine, with a deterministic concept embedding standing
 * in for the model: words in the same concept group embed alike (a paraphrase test no lexical
 * matcher can pass). Model quality itself is a device/asset measurement, not asserted here.
 */
class EpisodicSemanticRecallTest {
    private val concepts = listOf(
        setOf("kereta", "motokar", "vehicle", "car", "proton"),
        setOf("makan", "sarapan", "breakfast", "nasi", "lemak"),
        setOf("kucing", "cat", "kitten", "bulu"),
        setOf("gaji", "salary", "pay", "income"),
        setOf("doktor", "clinic", "klinik", "ubat", "medicine"),
        setOf("pantai", "beach", "laut", "sea", "ombak"),
    )
    private class Embed(val concepts: List<Set<String>>) : TextEmbeddingRuntime {
        var calls = 0
        override fun embed(text: String, purpose: EmbeddingPurpose): FloatArray {
            calls++
            val words = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotBlank() }
            val v = FloatArray(concepts.size + 1) { i -> if (i < concepts.size) words.count { it in concepts[i] }.toFloat() else 0.05f }
            return v
        }
    }
    private class Mem : VectorIndex {
        val rows = linkedMapOf<String, FloatArray>()
        override fun upsert(sourceId: String, modelVersion: String, vector: FloatArray) { rows[VectorMath.sourceHash(sourceId)] = VectorMath.normalized(vector) }
        override fun search(query: FloatArray, modelVersion: String, limit: Int) =
            rows.map { (h, v) -> VectorMatch(h, VectorMath.cosineNormalized(VectorMath.normalized(query), v)) }.sortedByDescending { it.similarity }.take(limit)
        override fun deleteSource(sourceId: String) = if (rows.remove(VectorMath.sourceHash(sourceId)) != null) 1 else 0
        override fun retainModelVersions(modelVersions: Set<String>) = 0
        override fun clear(): Int { val n = rows.size; rows.clear(); return n }
    }
    private fun turn(i: Int, user: String, answer: String) =
        listOf(Message("u$i", "user", user, at = i * 10L), Message("a$i", "assistant", answer, at = i * 10L + 1))
    private val archive = turn(1, "Proton aku dah dua tahun", "Baik, aku catat.") + turn(2, "Pagi tadi nasi lemak sedap", "Sedap betul.") +
        turn(3, "Kucing aku bulu panjang", "Comel.") + turn(4, "Gaji naik bulan depan", "Tahniah.") + turn(5, "Ombak pantai tenang", "Bagus.")
    private val starts = archive.filter { it.role == "user" }.map { it.id }
    private fun engine(index: Mem = Mem()): Pair<UnifiedContextEngine, Mem> {
        val e = UnifiedContextEngine(index, Embed(concepts), "e5-test-v1")
        runBlocking { e.rebuildIndex(archive, true) }
        return e to index
    }
    private suspend fun recall(e: UnifiedContextEngine, topic: String, rows: List<Message> = archive, stamps: List<FactStamp> = emptyList(), cloud: Boolean = false) =
        NativeEpisodicMemory.ranked(rows, starts, emptySet(), NativeEpisodicMemory.Request(topic, cloud), {}, stamps) { t, n -> e.searchArchive(t, n) }

    @Test fun aParaphraseWithNoSharedWordIsFoundSemanticallyButNotLexically() = runBlocking {
        val (e, _) = engine()
        assertTrue("lexical alone finds nothing", NativeEpisodicMemory.retrieve(archive, starts, emptySet(), "motokar").isEmpty())
        val hits = recall(e, "motokar")
        assertEquals("Proton aku dah dua tahun", hits.first().user)
        assertEquals("Kucing aku bulu panjang", recall(e, "kitten").first().user)
    }

    @Test fun lexicalFallbackIsTheWholeAnswerWhenTheIndexIsColdOrFailing() = runBlocking {
        val lexical = NativeEpisodicMemory.retrieve(archive, starts, emptySet(), "gaji", limit = 3)
        for (provider in listOf<suspend (String, Int) -> List<NativeEpisodicMemory.SemanticMatch>?>({ _, _ -> null }, { _, _ -> emptyList() }, { _, _ -> throw UnsatisfiedLinkError() }, { _, _ -> error("boom") })) {
            val hits = NativeEpisodicMemory.ranked(archive, starts, emptySet(), NativeEpisodicMemory.Request("gaji", false), {}, emptyList(), provider)
            assertEquals(lexical, hits)
        }
    }

    @Test fun lexicalFillsWhatAPartialIndexMissed() = runBlocking {
        val (e, index) = engine()
        index.deleteSource("u4") // not indexed yet
        assertTrue(index.rows.size == 4)
        val hits = recall(e, "gaji")
        assertEquals("Gaji naik bulan depan", hits.first { it.user.startsWith("Gaji") }.user)
    }

    @Test fun deletedTurnsNeverResurfaceEvenIfTheDerivedIndexStillHoldsThem() = runBlocking {
        val (e, index) = engine()
        val remaining = archive.filter { it.id != "u1" && it.id != "a1" }
        assertTrue(VectorMath.sourceHash("u1") in index.rows) // stale vector, not yet cleared
        assertTrue(recall(e, "motokar", rows = remaining).none { it.user.contains("Proton") })
    }

    @Test fun supersededAndPrivateTurnsAreNotRecalled() = runBlocking {
        val (e, _) = engine()
        val stamps = listOf(FactStamp("Proton", 2, 100, forgotten = true))
        assertTrue(recall(e, "motokar", stamps = stamps).none { it.user.contains("Proton") })
        val secret = archive + turn(6, "kata laluan kereta aku ialah x", "ok")
        assertTrue(recall(e, "kereta", rows = secret, cloud = true).none { it.user.contains("laluan") })
        assertTrue(NativeEpisodicMemory.ranked(archive, starts, emptySet(), NativeEpisodicMemory.Request("password", true), {}, emptyList()) { _, _ -> error("sensitive cloud request") }.isEmpty())
    }

    @Test fun belowThresholdMatchesAreIgnored() = runBlocking {
        val hits = NativeEpisodicMemory.ranked(archive, starts, emptySet(), NativeEpisodicMemory.Request("xyz", false), {}, emptyList()) { _, _ ->
            listOf(NativeEpisodicMemory.SemanticMatch(VectorMath.sourceHash("u1"), 0.2f))
        }
        assertTrue(hits.isEmpty())
    }

    @Test fun benchmarkLargeArchiveRecallLatencyAndAccuracy() = runBlocking {
        val rows = ArrayList<Message>(); val ids = ArrayList<String>()
        val topics = concepts.map { it.first() }
        for (i in 1..3000) {
            val c = concepts[i % concepts.size]
            val filler = "cerita nombor $i"
            val user = if (i % 97 == 0) "${c.elementAt(1)} $filler" else filler
            rows += turn(i, user, "jawapan $i"); ids += "u$i"
        }
        val embed = Embed(concepts); val index = Mem()
        val engine = UnifiedContextEngine(index, embed, "e5-test-v1")
        engine.rebuildIndex(rows, true)
        var relevant = 0; var found = 0
        val t0 = System.nanoTime()
        for (c in concepts) {
            val expected = rows.filter { it.role == "user" && c.elementAt(1) in it.text.lowercase() }.map { it.text }.toSet()
            val hits = NativeEpisodicMemory.ranked(rows, ids, emptySet(), NativeEpisodicMemory.Request(c.first(), false), {}, emptyList()) { t, n -> engine.searchArchive(t, n) }
            relevant += minOf(3, expected.size); found += hits.count { it.user in expected }
        }
        val ms = (System.nanoTime() - t0) / 1_000_000.0 / concepts.size
        println("episodic recall over 6000 turns (stub embedding): %.1f ms/query, relevant@3 %d/%d".format(ms, found, relevant))
        assertEquals(relevant, found)
        assertTrue("recall must stay interactive: $ms ms", ms < 1500)
    }
}
