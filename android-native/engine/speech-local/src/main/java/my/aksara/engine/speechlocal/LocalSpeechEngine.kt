package my.aksara.engine.speechlocal

/**
 * Contract for optional offline speech capabilities.
 *
 * This is deliberately separate from engine:voice. No existing voice/provider
 * implementation is replaced or intercepted by this interface.
 */
interface LocalSpeechEngine {
    fun capabilities(): LocalSpeechCapabilities
    suspend fun transcribe(request: LocalAsrRequest): LocalSpeechResult<LocalTranscript>
    suspend fun synthesize(request: LocalTtsRequest): LocalSpeechResult<LocalAudio>
    suspend fun close()
}

data class LocalSpeechCapabilities(
    val supportsAsr: Boolean,
    val supportsTts: Boolean,
    val supportsVad: Boolean,
    val supportedLocales: Set<String>,
    val isOffline: Boolean
)

data class LocalAsrRequest(
    val audio: ByteArray,
    val sampleRateHz: Int,
    val localeTag: String
)

data class LocalTranscript(
    val text: String,
    val languageTag: String?,
    val isFinal: Boolean
)

data class LocalTtsRequest(
    val text: String,
    val localeTag: String,
    val sampleRateHz: Int = 24000
)

data class LocalAudio(
    val pcm16: ByteArray,
    val sampleRateHz: Int,
    val channels: Int = 1
)

sealed interface LocalSpeechResult<out T> {
    data class Success<T>(val value: T) : LocalSpeechResult<T>
    data class Failure(val code: LocalSpeechError, val message: String? = null) : LocalSpeechResult<Nothing>
}

enum class LocalSpeechError {
    INVALID_AUDIO,
    INVALID_REQUEST,
    MODEL_NOT_AVAILABLE,
    UNSUPPORTED_LOCALE,
    RUNTIME_UNAVAILABLE,
    CANCELLED,
    INTERNAL
}
