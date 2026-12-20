package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.NativeActionDirective
import org.junit.Assert.*
import org.junit.Test

class SemanticNativeActionsTest {
    @Test fun modelCanRouteWithoutExactKeyword() {
        val decision=NativeActionDirective("studio.generate","A graceful woman wearing an elegant gown","groq","model")
        val plan=SemanticNativeActions.plan(decision,"Aku nak kau gambarkan seorang wanita bergaun ayu")
        assertEquals(NativeToolRouter.Tool.STUDIO_GENERATE,plan?.requests?.single()?.tool)
        assertEquals(decision.prompt,plan?.requests?.single()?.argument)
    }
    @Test fun proposalsAreValidatedStructurallyNotByWording() {
        val image=NativeActionDirective("studio.generate","flower","gemini","model")
        assertNull(SemanticNativeActions.plan(image.copy(action="shell.exec"),"jalankan skrip"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt=""),"jana image"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt="x".repeat(851)),"jana image"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt="a\u0007b"),"jana image"))
        assertNull(SemanticNativeActions.plan(image,"/agent native: jana image bunga"))
        assertNull(SemanticNativeActions.plan(image,""))
    }
    @Test fun researchPreservesOriginalTopicBeforePrivacyChecks() {
        val topic="GitHub API / Kotlin: CaseSensitivePath?"
        assertEquals(topic,NativeToolRouter.explicit("/native deep_research "+topic)?.argument)
        assertEquals(topic,SemanticNativeActions.plan(NativeActionDirective("deep_research",topic,"groq","m"),"kaji ini")?.requests?.single()?.argument)
        assertNull(NativeToolRouter.explicit("Deep Research tentang "+topic))
    }
    @Test fun noLanguageTriggerForImagesOnlyTheTypedShortcut() {
        assertEquals(NativeToolRouter.Tool.STUDIO_GENERATE,NativeToolRouter.explicit("/native studio.generate kucing di bulan")?.tool)
        assertEquals("kucing di bulan",NativeToolRouter.explicit("/native studio.generate kucing di bulan")?.argument)
        assertNull(NativeToolRouter.explicit("jana imej: kucing di bulan"))
        assertNull(NativeToolRouter.explicit("lukis kucing di bulan"))
        assertNull(NativeToolRouter.explicit("aku nak gambar kucing"))
    }
    @Test fun gatewayHandoffRunsOnlyTypedActions(){
        val monitor=NativeActionDirective("system.monitor","","gemini","model")
        assertEquals(NativeToolRouter.Tool.MONITOR,SemanticNativeActions.authorizedHandoff(monitor,"Boleh kau semak RAM yang tersedia")?.requests?.single()?.tool)
        assertNull(SemanticNativeActions.authorizedHandoff(monitor.copy(action="unknown.action"),"semak RAM"))
        val research=monitor.copy(action="deep_research",prompt="Model-generated query")
        // The validated proposal is the single source of truth; no local grammar overrides it.
        assertEquals("Model-generated query",SemanticNativeActions.authorizedHandoff(research,"Deep Research tentang Kotlin API")?.requests?.single()?.argument)
    }
    @Test fun typedReadOnlyAndResearchPlans() {
        for((action,tool) in mapOf("system.monitor" to NativeToolRouter.Tool.MONITOR,"linux.inventory" to NativeToolRouter.Tool.LINUX,"explorer.list" to NativeToolRouter.Tool.EXPLORER,"studio.history" to NativeToolRouter.Tool.STUDIO,"provider.health" to NativeToolRouter.Tool.PROVIDER_HEALTH)){
            val plan=SemanticNativeActions.plan(NativeActionDirective(action,"","groq","model"),"semak keadaan")
            assertEquals(tool,plan?.requests?.single()?.tool)
        }
        val research=SemanticNativeActions.plan(NativeActionDirective("deep_research","entropi","gemini","model"),"buat kajian tentang entropi")
        assertEquals("entropi",research?.requests?.single()?.argument)
    }
    @Test fun everyOrdinaryTurnOffersTheSameTypedSetAndSlashCommandsOfferNone() {
        val typed=setOf("studio.generate","studio.history","system.monitor","linux.inventory","explorer.list","provider.health","deep_research")
        for(question in listOf("Tulis esei tentang falsafah","semak status peranti","lukis kucing","Write a short fictional discussion about memory and Linux."))
            assertTrue(question,SemanticNativeActions.allowedHandoffActions(question).toSet().containsAll(typed))
        assertEquals(emptyList<String>(),SemanticNativeActions.allowedHandoffActions("/agent native: semak RAM"))
        assertEquals(emptyList<String>(),SemanticNativeActions.allowedHandoffActions(""))
    }
}
