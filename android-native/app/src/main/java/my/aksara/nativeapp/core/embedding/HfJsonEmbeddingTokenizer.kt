package my.aksara.nativeapp.core.embedding

import java.io.Closeable
import java.io.File

/**
 * Local Hugging Face tokenizer.json adapter backed by a project-built Android ARM64 JNI library.
 * The native library is linked for 16 KB Android pages and has no Hub/network/model-ID resolver.
 */
internal class HfJsonEmbeddingTokenizer(
    private val tokenizerFile: File,
    private val expectedSha256: String
) : EmbeddingTokenizer, Closeable {
    private val handleDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        require(tokenizerFile.isFile && tokenizerFile.length() in 1..MAX_TOKENIZER_BYTES) {
            "Embedding tokenizer is missing or outside the allowed size."
        }
        require(expectedSha256.matches(Regex("[a-fA-F0-9]{64}")))
        PinnedAsset.require(tokenizerFile, expectedSha256, "Tokenizer checksum does not match its pinned manifest.")
        // Construction is metadata-only. The native library is loaded on
        // the first real encode, already on the shared embedding worker.
        nativeLibrary
        nativeCreateFromFile(tokenizerFile.absolutePath, expectedSha256).also {
            check(it != 0L) { "Hugging Face tokenizer could not be initialized." }
        }
    }
    private val handle by handleDelegate
    @Volatile private var closed = false

    private external fun nativeCreateFromFile(tokenizerPath: String, expectedSha256: String): Long
    private external fun nativeEncode(tokenizer: Long, text: String): IntArray?
    private external fun nativeDestroy(tokenizer: Long)

    @Synchronized
    override fun encode(text: String, maxTokens: Int): TokenizedInput {
        check(!closed) { "Embedding tokenizer is closed." }
        require(text.isNotBlank() && text.length <= MAX_INPUT_CHARS)
        require(maxTokens == TokenizedInput.MAX_SEQUENCE_LENGTH)
        val packed = nativeEncode(handle, text)
            ?: error("Hugging Face tokenizer could not encode the input.")
        require(packed.isNotEmpty() && packed.size % 3 == 0)
        val tokenCount = packed.size / 3
        require(tokenCount in 1..maxTokens) {
            "Tokenizer output exceeded its bounded sequence length."
        }
        return TokenizedInput(
            inputIds = LongArray(tokenCount) { packed[it].toLong() },
            tokenTypeIds = LongArray(tokenCount) { packed[tokenCount + it].toLong() },
            attentionMask = LongArray(tokenCount) { packed[tokenCount * 2 + it].toLong() }
        )
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            if (handleDelegate.isInitialized()) {
                runCatching { nativeDestroy(handle) }
            }
        }
    }

    companion object {
        private const val MAX_INPUT_CHARS = 4_000
        private const val MAX_TOKENIZER_BYTES = 24L * 1024L * 1024L
        private val nativeLibrary by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            System.loadLibrary("aksara_hf_tokenizer")
        }
    }
}
