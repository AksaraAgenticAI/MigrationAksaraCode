package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import java.util.Locale

/**
 * Empirical, on-device provider/model observations derived from local chat metadata only.
 * Observed tool use is evidence of use, not proof of general capability; unknown stays unknown.
 */
internal object ModelCapabilityProfiler {
    enum class Confidence { LOW, MEDIUM, HIGH }

    data class Profile(
        val provider: String,
        val model: String,
        /** Successful completed responses; retained for compatibility with existing callers. */
        val samples: Int,
        val failureSamples: Int,
        val totalObservations: Int,
        val medianDurationMs: Long,
        val p95DurationMs: Long,
        val medianFirstTokenMs: Long?,
        val fallbackRate: Double,
        val successRate: Double,
        val observedTools: List<String>,
        val observedEvidenceLevels: List<String>,
        val confidence: Confidence,
        val lastObservedAt: Long
    )

    /** Safe, read-only subset that Adaptive Routing may consult. It never triggers a route change. */
    data class RoutingHint(
        val provider: String,
        val model: String,
        val confidence: Confidence,
        val successRate: Double,
        val medianDurationMs: Long,
        val p95DurationMs: Long,
        val observedTools: List<String>
    )

    fun profile(messages: List<Message>, minimumSamples: Int = 3): List<Profile> {
        val minimum = minimumSamples.coerceIn(1, 20)
        val grouped = messages.asSequence()
            .filter { it.role == "assistant" }
            .filter { (it.durationMs ?: 0L) in 1L..600_000L }
            .mapNotNull { message ->
                val provider = message.provider?.trim()?.take(48)?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                val model = message.model?.trim()?.take(96)?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                val failure = message.failureClass?.let { it in FAILURE_CLASSES } == true
                val success = message.failureClass == null && !message.incomplete && message.text.isNotBlank()
                if (!failure && !success) return@mapNotNull null
                Triple(provider, model, message)
            }
            .groupBy { (provider, model, _) ->
                provider.lowercase(Locale.ROOT) to model.lowercase(Locale.ROOT)
            }

        return grouped.mapNotNull { (_, rows) ->
            val successes = rows.filter { it.third.failureClass == null && !it.third.incomplete && it.third.text.isNotBlank() }
            val failures = rows.count { it.third.failureClass?.let { value -> value in FAILURE_CLASSES } == true }
            if (rows.size < minimum || successes.isEmpty()) return@mapNotNull null
            val durations = successes.mapNotNull { it.third.durationMs }.sorted()
            if (durations.isEmpty()) return@mapNotNull null
            val firstTokens = successes.mapNotNull { it.third.firstTokenMs }
                .filter { it in 1L..600_000L }.sorted()
            val fallbacks = successes.count { it.third.fallbackUsed == true }
            val successRate = successes.size.toDouble() / rows.size
            val confidence = when {
                rows.size >= 20 && successRate >= 0.80 -> Confidence.HIGH
                rows.size >= 8 -> Confidence.MEDIUM
                else -> Confidence.LOW
            }
            val tools = successes.flatMap { it.third.toolsUsed }
                .map { it.trim().take(96) }
                .filter { it.matches(Regex("[A-Za-z0-9_.:-]{1,96}")) }
                .distinct().take(64).sorted()
            val evidence = successes.mapNotNull { it.third.evidenceLevel?.trim()?.take(48) }
                .filter { it.matches(Regex("[A-Za-z0-9_.:-]{1,48}")) }
                .distinct().take(32).sorted()
            Profile(
                provider = rows.first().first,
                model = rows.first().second,
                samples = successes.size,
                failureSamples = failures,
                totalObservations = rows.size,
                medianDurationMs = percentile(durations, 0.50),
                p95DurationMs = percentile(durations, 0.95),
                medianFirstTokenMs = firstTokens.takeIf { it.isNotEmpty() }?.let { percentile(it, 0.50) },
                fallbackRate = fallbacks.toDouble() / successes.size,
                successRate = successRate,
                observedTools = tools,
                observedEvidenceLevels = evidence,
                confidence = confidence,
                lastObservedAt = rows.maxOf { it.third.at }
            )
        }.sortedWith(compareBy<Profile> { it.medianDurationMs }.thenByDescending { it.totalObservations })
            .take(32)
    }

    /** Low-confidence observations are deliberately withheld from routing hints. */
    fun routingHints(messages: List<Message>): List<RoutingHint> =
        profile(messages, minimumSamples = 20)
            .filter { it.confidence == Confidence.HIGH && it.successRate >= 0.80 }
            .map {
                RoutingHint(it.provider, it.model, it.confidence, it.successRate,
                    it.medianDurationMs, it.p95DurationMs, it.observedTools)
            }

    private fun percentile(sorted: List<Long>, quantile: Double): Long {
        require(sorted.isNotEmpty() && sorted == sorted.sorted())
        val index = kotlin.math.ceil(quantile * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[index]
    }

    private val FAILURE_CLASSES = setOf(
        "timeout", "cancelled", "backend", "transport", "provider_unavailable"
    )
}
