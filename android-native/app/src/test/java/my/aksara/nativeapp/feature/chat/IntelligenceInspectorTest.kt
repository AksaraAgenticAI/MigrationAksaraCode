package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class IntelligenceInspectorTest {
    @Test fun sectionsAreInspectorThenEvaluationThenBenchmark() =
        assertEquals(listOf("Inspector","Evaluation","Benchmark"),InspectorSection.entries.map{it.label})

    @Test fun nothingMeasuredHasNoPercentile() {
        assertNull(latencyPercentile(emptyList(),.50))
        assertNull(latencyPercentile(emptyList(),.95))
    }

    @Test fun percentilesUseTheNearestLowerRankInAnyOrder() {
        val samples=listOf(400L,100L,300L,200L)
        assertEquals(200L,latencyPercentile(samples,.50))
        assertEquals(300L,latencyPercentile(samples,.95))
        assertEquals(7L,latencyPercentile(listOf(7L),.95))
    }
}
