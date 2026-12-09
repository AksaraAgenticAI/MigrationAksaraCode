package my.aksara.engine.localinference

/**
 * Contract for an explicitly selected, app-local generative inference runtime.
 *
 * Implementations must not download models, start background inference, or route
 * requests to remote providers. Those responsibilities belong to higher layers.
 */
interface LocalInferenceEngine {
    fun capabilities(): LocalInferenceCapabilities
    suspend fun loadModel(model: LocalModelDescriptor): LocalInferenceResult<Unit>
    suspend fun generate(request: LocalInferenceRequest): LocalInferenceResult<LocalInferenceOutput>
    /** Deltas run on the inference worker. Callers must marshal UI state safely. */
    suspend fun generateStreaming(request: LocalInferenceRequest, onDelta: (String) -> Unit): LocalInferenceResult<LocalInferenceOutput> {
        val result = generate(request)
        if (result is LocalInferenceResult.Success) onDelta(result.value.text)
        return result
    }
    suspend fun unloadModel(): LocalInferenceResult<Unit>
}

data class LocalInferenceCapabilities(
    val supportedAbis: Set<String>,
    val backendNames: Set<String>,
    val supportsCancellation: Boolean,
    val maximumRecommendedContextTokens: Int?
)

data class LocalModelDescriptor(
    /** Absolute path inside app-private storage. */
    val absolutePath: String,
    val expectedSha256: String,
    val contextTokens: Int
)

data class LocalInferenceRequest(
    val prompt: String,
    val maxOutputTokens: Int,
    val temperature: Float = 0.7f,
    val applyChatTemplate: Boolean = false
)

data class LocalInferenceOutput(
    val text: String,
    val promptTokens: Int?,
    val generatedTokens: Int?
)

sealed interface LocalInferenceResult<out T> {
    data class Success<T>(val value: T) : LocalInferenceResult<T>
    data class Failure(val code: LocalInferenceError, val message: String? = null) : LocalInferenceResult<Nothing>
}

enum class LocalInferenceError {
    INVALID_MODEL,
    MODEL_NOT_LOADED,
    UNSUPPORTED_ABI,
    INSUFFICIENT_MEMORY,
    INVALID_REQUEST,
    CANCELLED,
    RUNTIME_UNAVAILABLE,
    INTERNAL
}
