package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class ObservatoryPolicyTest {
    @Test fun missingEvidenceIsNotOnline(){
        assertEquals("Belum diperhatikan",ObservatoryPolicy.summary("research",emptyMap(),NativeRuntimeBus.Snapshot()))
    }
    @Test fun currentRequestWinsOverHistoricalResult(){
        val event=NativeRuntimeBus.Signal("deep_research","ok",10L)
        val snapshot=NativeRuntimeBus.Snapshot(recent=listOf(event))
        assertEquals("Sedang berjalan",ObservatoryPolicy.summary("research",mapOf("deep_research" to "running"),snapshot))
        assertEquals("Hasil diterima",ObservatoryPolicy.summary("research",emptyMap(),snapshot))
    }
    @Test fun moduleIsolation(){
        val event=NativeRuntimeBus.Signal("studio.generate","ok",10L)
        assertEquals("Belum diperhatikan",ObservatoryPolicy.summary("explorer",emptyMap(),NativeRuntimeBus.Snapshot(recent=listOf(event))))
        assertEquals("Hasil separa / lapuk",ObservatoryPolicy.label("partial"))
    }
}
