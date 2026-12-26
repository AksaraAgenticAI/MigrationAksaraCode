package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class RuntimeAuditRegressionTest {
    @Test fun memoryOptOutClearsSkillMetricsWithoutErasingRuntimeHealth() {
        NativeRuntimeBus.reset()
        try {
            NativeRuntimeBus.publish("skill.v9.s001","selected",count=true,nowElapsed=5_000)
            NativeRuntimeBus.publish("provider.health","ok",count=true,nowElapsed=5_000)
            NativeRuntimeBus.clearSkillMetrics()
            val snapshot=NativeRuntimeBus.state.value
            assertFalse(snapshot.metrics.containsKey("skill.v9.s001"))
            assertFalse(snapshot.latest.containsKey("skill.v9.s001"))
            assertTrue(snapshot.recent.none{it.module.startsWith("skill.v9.")})
            assertEquals(1,snapshot.metrics["provider.health"]?.success)
        } finally { NativeRuntimeBus.reset() }
    }

    @Test fun streamFlushIsLosslessAndIdempotent() {
        val batches=mutableListOf<String>()
        val buffer=StreamDeltaBuffer{batches.add(it)}
        buffer.append("Aksara ")
        buffer.append("A.I.")
        buffer.flush()
        buffer.flush()
        buffer.append(" selesai")
        buffer.flush()
        assertEquals(listOf("Aksara A.I."," selesai"),batches)
    }

    @Test fun archiveMetadataNeverFlashesAcrossStreamingPrefixes() {
        val markers=listOf(
            "[Memori semantik setempat · arkib perbualan · bukan fakta runtime semasa]",
            "[Konteks graf pengetahuan setempat · konsep berkaitan · arkib perbualan]",
            "[Konteks sumber pengguna setempat · arkib perbualan · bukan fakta runtime semasa]",
            "[Konteks bersebelahan dalam sesi asal · bukan pengesahan fakta baharu]"
        )
        val raw=markers.joinToString("\r\n")+"\r\nJawapan biasa."
        for(i in 0..raw.length){
            val prefix=raw.take(i)
            val expected=if(i<=raw.length-"Jawapan biasa.".length)"" else "Jawapan biasa.".take(i-(raw.length-"Jawapan biasa.".length))
            assertEquals("prefix length $i",expected,UnifiedContextEngine.visibleAssistantText(prefix,streaming=true))
        }
        assertEquals("Jawapan biasa.",UnifiedContextEngine.visibleAssistantText(raw))
        assertEquals(markers,UnifiedContextEngine.echoedContextMarkers(raw))
        assertEquals("[Memori baru]",UnifiedContextEngine.visibleAssistantText("[Memori baru]",streaming=true))
        assertEquals("[Mem",UnifiedContextEngine.visibleAssistantText("[Mem",streaming=false))
        assertEquals("Jawapan [Memori",UnifiedContextEngine.visibleAssistantText("Jawapan [Memori",streaming=true))
    }

    @Test fun developmentQuestionsUseNativeCommitObservations() {
        val androidBranch=my.aksara.nativeapp.feature.today.TodayDevelopmentSource.ANDROID_BRANCH
        val gatewayPart=my.aksara.nativeapp.feature.today.TodayDevelopmentSource.GATEWAY
        for(question in listOf("commit terkini shaiful","commit github terkini","aktiviti pembangunan"))
            assertNull(question,NativeToolRouter.explicit(question))
        val android=NativeToolRouter.explicit("/native today.github")
        assertEquals(NativeToolRouter.Tool.COMMIT,android?.tool)
        assertEquals(androidBranch,android?.argument)
        val gateway=NativeToolRouter.explicit("/native today.github gateway")
        assertEquals(NativeToolRouter.Tool.COMMIT,gateway?.tool)
        assertEquals(gatewayPart,gateway?.argument)
        assertTrue(gateway?.refresh==true)
        assertNull(NativeToolRouter.explicit("tutorial commit github"))
        assertNull(NativeToolRouter.explicit("hello"))
    }
}
