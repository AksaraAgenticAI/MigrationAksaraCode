package my.aksara.nativeapp

import java.io.File
import my.aksara.nativeapp.core.embedding.HfJsonEmbeddingTokenizer
import my.aksara.nativeapp.core.embedding.TokenizedInput
import org.junit.Assert.assertThrows
import org.junit.Test

/** Desktop JVM deliberately lacks the Android tokenizer JNI library. Metadata
 * creation/disposal and invalid-file admission must not attempt to load it. */
class HfJsonEmbeddingTokenizerLifecycleTest {
    private val missing=File("nonexistent-e5-tokenizer-for-lifecycle-test.json")
    private val hash="0".repeat(64)

    @Test fun constructingAndClosingUnusedTokenizerDoesNotLoadNativeLibrary() {
        val tokenizer=HfJsonEmbeddingTokenizer(missing,hash)
        tokenizer.close()
        tokenizer.close()
        assertThrows(IllegalStateException::class.java) {
            tokenizer.encode("query: test",TokenizedInput.MAX_SEQUENCE_LENGTH)
        }
    }

    @Test fun invalidFileIsRejectedBeforeNativeLibraryLoad() {
        HfJsonEmbeddingTokenizer(missing,hash).use { tokenizer ->
            assertThrows(IllegalArgumentException::class.java) {
                tokenizer.encode("query: test",TokenizedInput.MAX_SEQUENCE_LENGTH)
            }
        }
    }
}
