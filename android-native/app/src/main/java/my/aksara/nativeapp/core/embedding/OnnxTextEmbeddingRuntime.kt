package my.aksara.nativeapp.core.embedding

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import my.aksara.nativeapp.core.storage.VectorMath
import java.io.Closeable
import java.io.File
import java.nio.LongBuffer
import java.nio.FloatBuffer
import java.security.MessageDigest

/** Tokenizer adapter contract. Tokenizer/model revisions must be pinned as one artifact set. */
internal interface EmbeddingTokenizer : Closeable {
    fun encode(text: String, maxTokens: Int): TokenizedInput
    override fun close() = Unit
}

internal enum class EmbeddingPurpose(val prefix: String) {
    QUERY("query: "),
    PASSAGE("passage: ")
}

internal object E5InputFormatter {
    fun format(text: String, purpose: EmbeddingPurpose): String {
        require(text.isNotBlank())
        return purpose.prefix + text.trim()
    }
}

internal data class TokenizedInput(
    val inputIds: LongArray,
    val attentionMask: LongArray,
    val tokenTypeIds: LongArray? = null
) {
    init {
        require(inputIds.isNotEmpty() && inputIds.size <= MAX_SEQUENCE_LENGTH)
        require(attentionMask.size == inputIds.size)
        require(tokenTypeIds == null || tokenTypeIds.size == inputIds.size)
        require(attentionMask.all { it == 0L || it == 1L })
        require(attentionMask.any { it == 1L })
    }

    companion object { const val MAX_SEQUENCE_LENGTH = 256 }
}

/**
 * Lazy CPU-first ONNX text encoder.
 *
 * Construction does not load native libraries or model files. The ONNX session is created on
 * first embed() call, which must be dispatched from a worker/IO dispatcher. This class accepts
 * only a verified local model file; it does not download models or guess tokenizer behavior.
 *
 * Supported output layouts:
 * - token embeddings [1, sequence, dimension], mean pooled using attention_mask;
 * - already pooled embeddings [1, dimension].
 */
internal class OnnxTextEmbeddingRuntime(
    private val modelFile: File,
    private val tokenizer: EmbeddingTokenizer,
    private val modelRevision: String,
    private val expectedModelSha256: String,
    private val expectedDimensions: Int = 384,
    private val outputName: String = "last_hidden_state",
    private val intraOpThreads: Int = 2
) : TextEmbeddingRuntime {
    private val environment by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        OrtEnvironment.getEnvironment()
    }
    private data class LoadedSession(val options: OrtSession.SessionOptions, val session: OrtSession)
    private val loadedDelegate = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        require(modelFile.isFile && modelFile.length() in 1..MAX_MODEL_BYTES) {
            "ONNX embedding model is missing or outside the allowed size."
        }
        require(modelRevision.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
        require(expectedModelSha256.matches(Regex("[a-fA-F0-9]{64}")))
        require(sha256(modelFile).equals(expectedModelSha256, ignoreCase = true)) {
            "ONNX model checksum does not match its pinned manifest."
        }
        require(expectedDimensions in 1..4096)
        require(intraOpThreads in 1..4)
        val options = OrtSession.SessionOptions()
        try {
            options.setIntraOpNumThreads(intraOpThreads)
            options.setInterOpNumThreads(1)
            LoadedSession(options, environment.createSession(modelFile.absolutePath, options))
        } catch (failure: Throwable) {
            options.close()
            throw failure
        }
    }
    private val loaded by loadedDelegate
    private var closed = false

    @Synchronized
    override fun embed(text: String, purpose: EmbeddingPurpose): FloatArray {
        require(text.isNotBlank() && text.length <= MAX_INPUT_CHARS)
        check(!closed) { "Embedding runtime is closed." }
        val encoded = tokenizer.encode(E5InputFormatter.format(text, purpose), TokenizedInput.MAX_SEQUENCE_LENGTH)
        val activeTokens = encoded.attentionMask.count { it == 1L }
        require(activeTokens in 1..TokenizedInput.MAX_SEQUENCE_LENGTH)

        val current = loaded.session
        val inputNames = current.inputNames
        require("input_ids" in inputNames && "attention_mask" in inputNames) {
            "Embedding model input signature is unsupported."
        }
        require(inputNames.all { it in setOf("input_ids", "attention_mask", "token_type_ids") }) {
            "Embedding model declares unsupported inputs."
        }
        require("token_type_ids" !in inputNames || encoded.tokenTypeIds != null) {
            "Tokenizer did not provide token_type_ids required by the ONNX model."
        }

        val tensors = LinkedHashMap<String, OnnxTensor>()
        try {
            tensors["input_ids"] = tensor(encoded.inputIds)
            tensors["attention_mask"] = tensor(encoded.attentionMask)
            if ("token_type_ids" in inputNames) {
                encoded.tokenTypeIds?.let { tensors["token_type_ids"] = tensor(it) }
            }
            require(outputName in current.outputNames) { "Embedding model output is missing." }

            return current.run(tensors, setOf(outputName)).use { result ->
                val output = result.get(outputName).orElseThrow() as? OnnxTensor
                    ?: error("Embedding model output is not a tensor.")
                val layout = OnnxOutputShapePolicy.layout(output.info.shape, encoded.inputIds.size, expectedDimensions)
                val values = output.floatBuffer
                val pooled = when (layout) {
                    OnnxOutputShapePolicy.Layout.POOLED -> {
                        require(values.remaining() == expectedDimensions)
                        FloatArray(expectedDimensions).also { values.get(it) }
                    }
                    OnnxOutputShapePolicy.Layout.TOKEN_EMBEDDINGS ->
                        OnnxMeanPooling.pool(values, encoded.attentionMask, expectedDimensions)
                }
                VectorMath.normalized(pooled)
            }
        } finally {
            tensors.values.forEach { runCatching { it.close() } }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun tensor(values: LongArray): OnnxTensor =
        OnnxTensor.createTensor(environment, LongBuffer.wrap(values), longArrayOf(1, values.size.toLong()))

    override fun close() {
        synchronized(this) {
            if (closed) return
            closed = true
            if (loadedDelegate.isInitialized()) {
                runCatching { loaded.session.close() }
                runCatching { loaded.options.close() }
            }
            runCatching { tokenizer.close() }
        }
    }

    companion object {
        private const val MAX_INPUT_CHARS = 4000
        private const val MAX_MODEL_BYTES = 256L * 1024L * 1024L
    }
}


/** Validate actual runtime tensor rank, batch, sequence and feature dimensions before pooling. */
internal object OnnxOutputShapePolicy {
    enum class Layout { POOLED, TOKEN_EMBEDDINGS }

    fun layout(shape: LongArray, sequenceLength: Int, dimensions: Int): Layout {
        require(sequenceLength in 1..TokenizedInput.MAX_SEQUENCE_LENGTH && dimensions in 1..4096)
        if (shape.contentEquals(longArrayOf(1L, dimensions.toLong()))) return Layout.POOLED
        if (shape.size == 3 && shape[0] == 1L &&
            shape[1] == sequenceLength.toLong() && shape[2] == dimensions.toLong()) {
            return Layout.TOKEN_EMBEDDINGS
        }
        throw IllegalArgumentException("Embedding model output tensor shape does not match its manifest.")
    }
}

/** Pool directly from the output buffer; preserve arithmetic order and masking. */
internal object OnnxMeanPooling {
    fun pool(hidden: FloatBuffer, mask: LongArray, dimensions: Int): FloatArray {
        require(hidden.remaining() == mask.size * dimensions)
        val base = hidden.position()
        val output = DoubleArray(dimensions)
        var count = 0
        for (token in mask.indices) {
            if (mask[token] != 1L) continue
            count++
            val offset = token * dimensions
            for (dimension in 0 until dimensions) {
                val value = hidden.get(base + offset + dimension)
                require(value.isFinite())
                output[dimension] += value.toDouble()
            }
        }
        require(count > 0)
        return FloatArray(dimensions) { (output[it] / count).toFloat() }
    }
}
