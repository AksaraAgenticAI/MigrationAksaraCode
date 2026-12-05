package my.aksara.nativeapp.core.embedding

import ai.djl.huggingface.tokenizers.jni.TokenizersLibrary
import java.io.Closeable
import java.io.File

/**
 * Local Hugging Face tokenizer.json adapter for XLM-R/E5.
 *
 * Uses the JSON constructor directly instead of DJL's Hub resolver. No model-ID lookup,
 * network request, auth token, or call-home path is used. The JNI tokenizer is lazy and
 * is created only on the first embedding request.
 */
internal class DjlJsonEmbeddingTokenizer(
    private val tokenizerFile: File
) : EmbeddingTokenizer {
    private val handleDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        require(tokenizerFile.isFile && tokenizerFile.length() in 1..MAX_TOKENIZER_BYTES) {
            "Embedding tokenizer is missing or outside the allowed size."
        }
        val json = tokenizerFile.readText(Charsets.UTF_8)
        val handle = TokenizersLibrary.LIB.createTokenizerFromString(json)
        try {
            TokenizersLibrary.LIB.setTruncation(
                handle,
                TokenizedInput.MAX_SEQUENCE_LENGTH,
                "LONGEST_FIRST",
                0
            )
            handle
        } catch (failure: Throwable) {
            TokenizersLibrary.LIB.deleteTokenizer(handle)
            throw failure
        }
    }
    private val handle by handleDelegate
    @Volatile private var closed = false

    @Synchronized
    override fun encode(text: String, maxTokens: Int): TokenizedInput {
        check(!closed) { "Embedding tokenizer is closed." }
        require(text.isNotBlank() && text.length <= MAX_INPUT_CHARS)
        require(maxTokens in 2..TokenizedInput.MAX_SEQUENCE_LENGTH)
        val tokenizer = handle
        val encoding = TokenizersLibrary.LIB.encode(tokenizer, text, true)
        try {
            val ids = TokenizersLibrary.LIB.getTokenIds(encoding)
            val mask = TokenizersLibrary.LIB.getAttentionMask(encoding)
            require(ids.isNotEmpty() && ids.size == mask.size && ids.size <= maxTokens) {
                "Tokenizer output exceeded its bounded sequence length."
            }
            return TokenizedInput(ids, mask)
        } finally {
            TokenizersLibrary.LIB.deleteEncoding(encoding)
        }
    }

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            if (handleDelegate.isInitialized()) {
                runCatching { TokenizersLibrary.LIB.deleteTokenizer(handle) }
            }
        }
    }

    companion object {
        private const val MAX_INPUT_CHARS = 4000
        private const val MAX_TOKENIZER_BYTES = 24L * 1024L * 1024L
    }
}
