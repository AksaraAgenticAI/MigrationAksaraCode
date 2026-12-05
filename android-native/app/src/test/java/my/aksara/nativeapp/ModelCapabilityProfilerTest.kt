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
