package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import java.util.Locale

/**
 * Empirical, on-device provider/model observations derived only from completed chat records.
 * This reports observed behaviour, not hidden model abilities or guaranteed future performance.
 */
internal object ModelCapabilityProfiler {
    data class Profile(
        val provider: String,
        val model: String,
        val samples: Int,
        val medianDurationMs: Long,
        val p95DurationMs: Long,
        val medianFirstTokenMs: Long?,
        val fallbackRate: Double,
        val lastObservedAt: Long
    )

    fun profile(messages: List<Message>, minimumSamples: Int = 3): List<Profile> {
        val minimum = minimumSamples.coerceIn(1, 20)
        val samples = messages.asSequence()
            .filter { it.role == "assistant" && !it.incomplete && it.text.isNotBlank() }
            .filter { (it.durationMs ?: 0L) in 1L..600_000L }
            .mapNotNull { message ->
                val provider = message.provider?.trim()?.take(48)?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                val model = message.model?.trim()?.take(96)?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                Triple(provider, model, message)
            }
            .groupBy { (provider, model, _) ->
                provider.lowercase(Locale.ROOT) to model.lowercase(Locale.ROOT)
            }

        return samples.mapNotNull { (key, rows) ->
            if (rows.size < minimum) return@mapNotNull null
            val ordered = rows.mapNotNull { it.third.durationMs }.sorted()
            val firstTokens = rows.mapNotNull { it.third.firstTokenMs }
                .filter { it in 1L..600_000L }.sorted()
            val fallbacks = rows.count { it.third.fallbackUsed == true }
            Profile(
                provider = rows.first().first,
                model = rows.first().second,
                samples = rows.size,
                medianDurationMs = percentile(ordered, 0.50),
                p95DurationMs = percentile(ordered, 0.95),
                medianFirstTokenMs = firstTokens.takeIf { it.isNotEmpty() }?.let { percentile(it, 0.50) },
                fallbackRate = fallbacks.toDouble() / rows.size,
                lastObservedAt = rows.maxOf { it.third.at }
            )
        }.sortedWith(compareBy<Profile> { it.medianDurationMs }.thenByDescending { it.samples })
            .take(32)
    }

    private fun percentile(sorted: List<Long>, quantile: Double): Long {
        require(sorted.isNotEmpty() && sorted == sorted.sorted())
        val index = kotlin.math.ceil(quantile * sorted.size).toInt().coerceIn(1, sorted.size) - 1
        return sorted[index]
    }
}
