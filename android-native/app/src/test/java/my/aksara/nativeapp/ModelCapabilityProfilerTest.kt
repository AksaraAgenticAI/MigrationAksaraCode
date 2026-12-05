package my.aksara.nativeapp

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.ModelCapabilityProfiler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCapabilityProfilerTest {
    @Test fun reportsOnlyModelsWithEnoughCompletedObservations() {
        val rows = listOf(
            Message("1", "assistant", "one", provider = "groq", model = "model-a", durationMs = 100, firstTokenMs = 20),
            Message("2", "assistant", "two", provider = "groq", model = "model-a", durationMs = 300, firstTokenMs = 40, fallbackUsed = true),
            Message("3", "assistant", "three", provider = "groq", model = "model-a", durationMs = 200, firstTokenMs = 30),
            Message("4", "assistant", "partial", provider = "groq", model = "model-a", durationMs = 10, incomplete = true),
            Message("5", "assistant", "single", provider = "gemini", model = "model-b", durationMs = 50)
        )
        val profiles = ModelCapabilityProfiler.profile(rows)
        assertEquals(1, profiles.size)
        assertEquals("groq", profiles.single().provider)
        assertEquals(200L, profiles.single().medianDurationMs)
        assertEquals(300L, profiles.single().p95DurationMs)
        assertEquals(1.0 / 3.0, profiles.single().fallbackRate, 0.0001)
        assertEquals(3, profiles.single().samples)
        assertEquals(3, profiles.single().totalObservations)
        assertEquals(ModelCapabilityProfiler.Confidence.LOW, profiles.single().confidence)
    }

    @Test fun failureObservationsAffectSuccessRateButNotLatencyPercentiles() {
        val successes = (1..16).map { index ->
            Message("s$index", "assistant", "done", provider = "groq", model = "model-a",
                durationMs = 100L + index, toolsUsed = if (index == 1) listOf("web.search") else emptyList(),
                evidenceLevel = if (index == 1) "grounded_search" else null)
        }
        val failures = (1..4).map { index ->
            Message("f$index", "assistant", "failed", provider = "groq", model = "model-a",
                durationMs = 500L, incomplete = true, failureClass = "backend")
        }
        val profile = ModelCapabilityProfiler.profile(successes + failures).single()
        assertEquals(16, profile.samples)
        assertEquals(4, profile.failureSamples)
        assertEquals(20, profile.totalObservations)
        assertEquals(0.8, profile.successRate, 0.0001)
        assertEquals(116L, profile.p95DurationMs)
        assertEquals(listOf("web.search"), profile.observedTools)
        assertEquals(listOf("grounded_search"), profile.observedEvidenceLevels)
        assertEquals(ModelCapabilityProfiler.Confidence.HIGH, profile.confidence)
        assertEquals(1, ModelCapabilityProfiler.routingHints(successes + failures).size)
    }

    @Test fun lowSampleAndLowSuccessProfilesNeverBecomeRoutingHints() {
        val small = (1..8).map { index ->
            Message("m$index", "assistant", "done", provider = "p", model = "m", durationMs = 100)
        }
        assertEquals(ModelCapabilityProfiler.Confidence.MEDIUM,
            ModelCapabilityProfiler.profile(small).single().confidence)
        assertTrue(ModelCapabilityProfiler.routingHints(small).isEmpty())

        val failures = (1..20).map { index ->
            Message("f$index", "assistant", "failed", provider = "p", model = "m",
                durationMs = 100, incomplete = true, failureClass = "timeout")
        }
        assertTrue(ModelCapabilityProfiler.profile(failures).isEmpty())
        assertTrue(ModelCapabilityProfiler.routingHints(failures).isEmpty())
    }

    @Test fun rejectsInvalidDurationsAndHonoursMinimumSampleBound() {
        val rows = listOf(
            Message("1", "assistant", "a", provider = "p", model = "m", durationMs = -1),
            Message("2", "assistant", "b", provider = "p", model = "m", durationMs = 0),
            Message("3", "assistant", "c", provider = "p", model = "m", durationMs = 10)
        )
        assertTrue(ModelCapabilityProfiler.profile(rows).isEmpty())
        assertEquals(1, ModelCapabilityProfiler.profile(rows, 1).size)
    }
}
