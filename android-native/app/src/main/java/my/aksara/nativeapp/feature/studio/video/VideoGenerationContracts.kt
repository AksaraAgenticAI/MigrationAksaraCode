package my.aksara.nativeapp.feature.studio.video

import java.security.MessageDigest
import java.util.Locale

/**
 * Provider-independent Generate Video contracts (Soul preparation).
 *
 * Output is owner-locked: portrait 9:16 only, never larger than 720 × 1280. There is no aspect-ratio or
 * resolution selector; providers that cannot produce this output are not compatible. Duration is whatever the
 * active provider declares. No provider is bundled or hardcoded: [VideoProviderRegistry] stays empty until a
 * real provider is registered, and the workspace then shows a minimal unavailable state.
 */
internal object VideoOutputPolicy {
    const val MAX_WIDTH = 720
    const val MAX_HEIGHT = 1280
    const val ASPECT_LABEL = "9:16"
    /** Encoders round to even/16-pixel blocks; accept small rounding but never landscape or square output. */
    private const val ASPECT_TOLERANCE = 0.02

    fun isPortraitNineSixteen(width: Int, height: Int): Boolean {
        if (width <= 0 || height <= 0 || width >= height) return false
        val ratio = width.toDouble() / height.toDouble()
        return kotlin.math.abs(ratio - 9.0 / 16.0) <= ASPECT_TOLERANCE
    }

    fun withinLimit(width: Int, height: Int): Boolean = width in 1..MAX_WIDTH && height in 1..MAX_HEIGHT

    fun validate(width: Int, height: Int): String? = when {
        width <= 0 || height <= 0 -> "Video dimensions unavailable"
        !isPortraitNineSixteen(width, height) -> "Output is not portrait 9:16 (${width}×${height})"
        !withinLimit(width, height) -> "Output exceeds 720×1280 (${width}×${height})"
        else -> null
    }

    /** What a compatible provider is asked for: the locked maximum. */
    val requested = Pair(MAX_WIDTH, MAX_HEIGHT)
}

internal enum class VideoMode { TEXT_TO_VIDEO, IMAGE_TO_VIDEO }

/** What a provider actually declares. Unknown capabilities stay absent rather than assumed. */
internal data class VideoProviderCapabilities(
    val providerId: String,
    val displayName: String,
    val modes: Set<VideoMode>,
    /** Durations the provider accepts, in seconds. The workspace offers exactly these. */
    val durationsSeconds: List<Int>,
    val maxPromptChars: Int,
    val maxReferenceBytes: Long,
    val supportsCancellation: Boolean,
    /** Maximum portrait output the provider can render; must not exceed the locked policy. */
    val maxWidth: Int,
    val maxHeight: Int,
    val supportsPortraitNineSixteen: Boolean,
) {
    /** A provider is compatible only if it can deliver locked portrait output and at least one mode/duration. */
    val compatible: Boolean get() = supportsPortraitNineSixteen && modes.isNotEmpty() && durationsSeconds.any { it > 0 } &&
        maxPromptChars > 0 && maxWidth > 0 && maxHeight > 0
    /** Output actually requested from this provider: never larger than the policy or the provider limit. */
    val outputWidth: Int get() = minOf(maxWidth, VideoOutputPolicy.MAX_WIDTH)
    val outputHeight: Int get() = minOf(maxHeight, VideoOutputPolicy.MAX_HEIGHT)
}

internal data class VideoGenerationRequest(
    val prompt: String,
    val mode: VideoMode,
    /** App-private copy of the selected reference image, required for image-to-video. */
    val referencePath: String?,
    val referenceBytes: Long,
    val durationSeconds: Int,
    val providerId: String,
) {
    /**
     * Stable fingerprint of the user's intent. The same request cannot be submitted twice while an equivalent job
     * is in flight (double tap, recomposition, process recreation replay).
     */
    val idempotencyKey: String get() {
        val digest = MessageDigest.getInstance("SHA-256")
        listOf(providerId, mode.name, prompt.trim(), referencePath.orEmpty(), referenceBytes.toString(), durationSeconds.toString(),
            VideoOutputPolicy.MAX_WIDTH.toString(), VideoOutputPolicy.MAX_HEIGHT.toString()).forEach {
            digest.update(it.toByteArray(Charsets.UTF_8)); digest.update(0)
        }
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    }
}

internal object VideoRequestValidator {
    const val MIN_PROMPT = 4

    fun validate(request: VideoGenerationRequest, caps: VideoProviderCapabilities?): List<String> = buildList {
        if (caps == null || !caps.compatible) { add("No compatible video provider is configured"); return@buildList }
        if (request.providerId != caps.providerId) add("Request targets a different provider")
        val prompt = request.prompt.trim()
        if (prompt.length < MIN_PROMPT) add("Prompt is too short")
        if (prompt.length > caps.maxPromptChars) add("Prompt exceeds ${caps.maxPromptChars} characters")
        if (request.mode !in caps.modes) add(if (request.mode == VideoMode.IMAGE_TO_VIDEO) "Provider does not support image-to-video" else "Provider does not support text-to-video")
        if (request.durationSeconds !in caps.durationsSeconds) add("Duration is not offered by the provider")
        when (request.mode) {
            VideoMode.IMAGE_TO_VIDEO -> {
                if (request.referencePath.isNullOrBlank()) add("Select a reference image")
                else if (request.referenceBytes <= 0 || request.referenceBytes > caps.maxReferenceBytes) add("Reference image size is not accepted")
            }
            VideoMode.TEXT_TO_VIDEO -> if (!request.referencePath.isNullOrBlank()) add("Text-to-video does not use a reference image")
        }
    }
}

/** Durable job lifecycle. Progress is only ever the provider's or the downloader's real value. */
internal enum class VideoJobState {
    QUEUED, SUBMITTING, RUNNING, DOWNLOADING, VALIDATING, SUCCEEDED, FAILED, CANCELLED;
    val terminal: Boolean get() = this == SUCCEEDED || this == FAILED || this == CANCELLED
    val active: Boolean get() = !terminal

    companion object {
        private val allowed: Map<VideoJobState, Set<VideoJobState>> = mapOf(
            QUEUED to setOf(SUBMITTING, CANCELLED, FAILED),
            SUBMITTING to setOf(RUNNING, DOWNLOADING, FAILED, CANCELLED),
            RUNNING to setOf(RUNNING, DOWNLOADING, FAILED, CANCELLED),
            DOWNLOADING to setOf(DOWNLOADING, VALIDATING, FAILED, CANCELLED),
            VALIDATING to setOf(SUCCEEDED, FAILED),
            SUCCEEDED to emptySet(),
            FAILED to setOf(QUEUED),
            CANCELLED to setOf(QUEUED),
        )
        fun canTransition(from: VideoJobState, to: VideoJobState): Boolean = to in allowed.getValue(from)
    }
}

internal data class VideoJob(
    val id: String,
    val idempotencyKey: String,
    val providerId: String,
    val mode: VideoMode,
    val prompt: String,
    val referencePath: String?,
    val referenceBytes: Long,
    val durationSeconds: Int,
    val state: VideoJobState,
    val createdAt: Long,
    val updatedAt: Long,
    /** Provider job handle; present once submission is acknowledged. Survives process recreation. */
    val remoteId: String? = null,
    /** 0..100 only when a provider or download reported a real value; null means indeterminate. */
    val progressPercent: Int? = null,
    val error: String? = null,
    val retryable: Boolean = false,
    val outputPath: String? = null,
    val thumbnailPath: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0,
    val bytes: Long = 0,
) {
    fun transition(to: VideoJobState, now: Long, update: VideoJob.() -> VideoJob = { this }): VideoJob {
        check(VideoJobState.canTransition(state, to)) { "Invalid video job transition $state -> $to" }
        return update(this).copy(state = to, updatedAt = now)
    }

    fun toRequest(): VideoGenerationRequest = VideoGenerationRequest(prompt, mode, referencePath, referenceBytes, durationSeconds, providerId)
}

/** Status a provider reports for a remote job. */
internal sealed interface VideoProviderStatus {
    data class Pending(val progressPercent: Int?) : VideoProviderStatus
    data class Ready(val downloadUrl: String, val expectedBytes: Long?) : VideoProviderStatus
    data class Failed(val message: String, val retryable: Boolean) : VideoProviderStatus
    data object Cancelled : VideoProviderStatus
}

/**
 * Future paid Soul providers implement this. Implementations own network transport and authorization; the engine
 * owns lifecycle, duplicate prevention, persistence, download validation and presentation.
 */
internal interface VideoGenerationProvider {
    val id: String
    suspend fun capabilities(): VideoProviderCapabilities
    /** Returns the provider's job handle. Must be idempotent for the same [idempotencyKey]. */
    suspend fun submit(request: VideoGenerationRequest, idempotencyKey: String): String
    suspend fun status(remoteId: String): VideoProviderStatus
    suspend fun cancel(remoteId: String)
}

/** Runtime registration only: nothing is registered by default and no provider is hardcoded. */
internal object VideoProviderRegistry {
    private val providers = java.util.concurrent.ConcurrentHashMap<String, VideoGenerationProvider>()
    fun register(provider: VideoGenerationProvider) { providers[provider.id] = provider }
    fun unregister(id: String) { providers.remove(id) }
    fun get(id: String): VideoGenerationProvider? = providers[id]
    fun all(): List<VideoGenerationProvider> = providers.values.sortedBy { it.id }
}

/** Polling cadence for remote jobs: bounded exponential backoff, never a tight loop. */
internal object VideoPollingPolicy {
    const val INITIAL_MS = 3_000L
    const val MAX_MS = 30_000L
    /** Hard ceiling so an abandoned remote job cannot poll forever. */
    const val MAX_TOTAL_MS = 45L * 60_000L
    fun delayFor(attempt: Int): Long = (INITIAL_MS shl attempt.coerceIn(0, 4)).coerceAtMost(MAX_MS)
}

/** Download guard: bounded size and a real MP4/WebM container signature before metadata validation. */
internal object VideoDownloadPolicy {
    const val MAX_BYTES = 256L * 1024 * 1024

    fun looksLikeVideo(head: ByteArray): Boolean {
        if (head.size >= 12 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp") return true // ISO BMFF (MP4/MOV)
        return head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte() // EBML (WebM)
    }

    fun progressPercent(received: Long, expected: Long?): Int? =
        if (expected == null || expected <= 0) null else ((received * 100) / expected).toInt().coerceIn(0, 100)
}
