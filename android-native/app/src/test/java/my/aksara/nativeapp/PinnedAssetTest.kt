package my.aksara.nativeapp

import my.aksara.nativeapp.core.embedding.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PinnedAssetTest {
    @get:Rule val temp = TemporaryFolder()
    private val good = ByteArray(200_000) { it.toByte() }
    private val hash = java.security.MessageDigest.getInstance("SHA-256").digest(good).joinToString("") { "%02x".format(it) }
    private fun damaged(name: String) = File(temp.root, name).apply { writeBytes(good.copyOf().also { it[9]++ }) }

    @Test fun aDamagedCopyIsRefusedRemovedAndInstalledAgain() {
        // The tokenizer class itself needs its ARM64 library; this is the check it makes.
        val tokenizer = damaged("tokenizer.json")
        assertThrows(IllegalArgumentException::class.java) { PinnedAsset.require(tokenizer, hash, "") }
        assertFalse(tokenizer.exists())
        val model = damaged("model.onnx")
        val words = object : EmbeddingTokenizer {
            override fun encode(text: String, maxTokens: Int) = TokenizedInput(longArrayOf(1), longArrayOf(1), longArrayOf(0))
            override fun close() {}
        }
        assertThrows(IllegalArgumentException::class.java) { OnnxTextEmbeddingRuntime(model, words, "v1", hash).embed("a", EmbeddingPurpose.QUERY) }
        assertFalse(model.exists())
        PinnedAsset.install(good.inputStream(), model, hash, 300_000) {}
        assertTrue(PinnedAsset.matches(model, hash))
        PinnedAsset.require(model, hash, "")
        assertTrue(model.exists())
    }

    @Test fun aStoppedOrWrongCopyLeavesTheOldFileAndNoRemains() {
        val old = damaged("model.onnx"); val before = old.readBytes()
        var reads = 0
        val stop = { if (++reads == 2) throw java.util.concurrent.CancellationException() }
        assertThrows(java.util.concurrent.CancellationException::class.java) { PinnedAsset.install(good.inputStream(), old, hash, 300_000, stop) }
        assertThrows(IllegalArgumentException::class.java) { PinnedAsset.install(good.inputStream(), old, hash, 100_000) {} }
        assertThrows(IllegalArgumentException::class.java) { PinnedAsset.install(before.inputStream(), old, hash, 300_000) {} }
        assertArrayEquals(before, old.readBytes())
        assertEquals(listOf("model.onnx"), temp.root.list()!!.toList())
    }
}
