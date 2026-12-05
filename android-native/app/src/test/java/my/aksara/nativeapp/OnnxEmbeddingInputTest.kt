package my.aksara.nativeapp

import my.aksara.nativeapp.core.embedding.TokenizedInput
import my.aksara.nativeapp.core.embedding.E5InputFormatter
import my.aksara.nativeapp.core.embedding.EmbeddingPurpose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OnnxEmbeddingInputTest {
    @Test fun appliesE5QueryAndPassagePrefixes() {
        assertEquals("query: apa khabar", E5InputFormatter.format("  apa khabar  ", EmbeddingPurpose.QUERY))
        assertEquals("passage: konteks lama", E5InputFormatter.format(" konteks lama ", EmbeddingPurpose.PASSAGE))
    }

    @Test fun rejectsBlankE5Input() {
        assertThrows(IllegalArgumentException::class.java) {
            E5InputFormatter.format("  ", EmbeddingPurpose.QUERY)
        }
    }

    @Test fun acceptsAlignedBoundedTokenArrays() {
        val input = TokenizedInput(
            inputIds = longArrayOf(101, 2023, 102),
            attentionMask = longArrayOf(1, 1, 1),
            tokenTypeIds = longArrayOf(0, 0, 0)
        )
        assertEquals(3, input.inputIds.size)
    }

    @Test fun rejectsMismatchedMasksAndTokenTypes() {
        assertThrows(IllegalArgumentException::class.java) {
            TokenizedInput(longArrayOf(1, 2), longArrayOf(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TokenizedInput(longArrayOf(1, 2), longArrayOf(1, 1), longArrayOf(0))
        }
    }

    @Test fun rejectsEmptyAllMaskedAndOversizedSequences() {
        assertThrows(IllegalArgumentException::class.java) {
            TokenizedInput(longArrayOf(), longArrayOf())
        }
        assertThrows(IllegalArgumentException::class.java) {
            TokenizedInput(longArrayOf(1, 2), longArrayOf(0, 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            TokenizedInput(LongArray(257) { 1 }, LongArray(257) { 1 })
        }
    }

    @Test fun rejectsNonBinaryAttentionMask() {
        assertThrows(IllegalArgumentException::class.java) {
            TokenizedInput(longArrayOf(1, 2), longArrayOf(1, 2))
        }
    }
}
