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
    @Test fun rejectUnsupportedActionsAndNegations() {
        val image=NativeActionDirective("studio.generate","flower","gemini","model")
        for(q in listOf("jangan jana gambar","buat prompt gambar","cara generate image","ubah imej tadi","/agent native: jana image bunga","Aku nak kau jangan jana gambar","Terangkan cara generate image","Aku mahu contoh untuk jana gambar","Please don't generate an image"))assertNull(q,SemanticNativeActions.plan(image,q))
        assertNull(SemanticNativeActions.plan(image.copy(action="shell.exec"),"jalankan skrip"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt=""),"jana image"))
        assertNull(SemanticNativeActions.plan(image.copy(prompt="x".repeat(851)),"jana image"))
    }
    @Test fun researchPreservesOriginalTopicBeforePrivacyChecks() {
        val topic="GitHub API / Kotlin: CaseSensitivePath?"
        assertEquals(topic,NativeToolRouter.explicit("Deep Research tentang "+topic)?.argument)
        assertEquals(topic,NativeToolRouter.explicit("Buat kajian mendalam mengenai "+topic)?.argument)
    }
    @Test fun personalModelCannotExpandUserAuthorizedAction() {
        val monitor=NativeActionDirective("system.monitor","","byok_openrouter","model")
        val question="Boleh kau semak RAM yang masih tersedia"
        assertEquals("system.monitor",SemanticNativeActions.personalCandidate(question))
        assertEquals(NativeToolRouter.Tool.MONITOR,SemanticNativeActions.personalPlan(monitor,question)?.requests?.single()?.tool)
        assertNull(SemanticNativeActions.personalPlan(monitor.copy(action="explorer.list"),question))
        assertNull(SemanticNativeActions.personalCandidate("Jangan semak RAM"))
        assertNull(SemanticNativeActions.personalCandidate("Semak RAM dan status provider"))
        assertNull(SemanticNativeActions.personalCandidate("Terangkan cara semak RAM"))
        val research="Tunjukkan kajian mendalam tentang Kotlin"
        val plan=SemanticNativeActions.personalPlan(monitor.copy(action="deep_research",prompt="model supplied topic"),research)
        assertEquals(research,plan?.requests?.single()?.argument)
    }
    @Test fun explicitLongReadOnlyRequestRemainsEligible(){
        val question="Boleh kau semak RAM yang masih tersedia\n"+"Konteks projek Kotlin ".repeat(100)
        val monitor=NativeActionDirective("system.monitor","","byok_openrouter","model")
        assertEquals("system.monitor",SemanticNativeActions.personalCandidate(question))
        assertEquals(NativeToolRouter.Tool.MONITOR,SemanticNativeActions.personalPlan(monitor,question)?.requests?.single()?.tool)
        assertNull(SemanticNativeActions.personalPlan(monitor.copy(action="explorer.list"),question))
        assertNull(SemanticNativeActions.personalCandidate("Jangan "+question))
    }
    @Test fun gatewayHandoffCannotGrantUnrequestedAccess(){
        val monitor=NativeActionDirective("system.monitor","","gemini","model")
        assertNull(SemanticNativeActions.authorizedHandoff(monitor,"Tulis puisi tentang hujan"))
        assertNull(SemanticNativeActions.authorizedHandoff(monitor.copy(action="explorer.list"),"Boleh kau semak RAM yang tersedia"))
        assertEquals(NativeToolRouter.Tool.MONITOR,SemanticNativeActions.authorizedHandoff(monitor,"Boleh kau semak RAM yang tersedia")?.requests?.single()?.tool)
        val image=monitor.copy(action="studio.generate",prompt="taman")
        assertNull(SemanticNativeActions.authorizedHandoff(image,"Apakah sejarah taman itu"))
        assertNotNull(SemanticNativeActions.authorizedHandoff(image,"Aku nak kau gambarkan sebuah taman"))
        val research=monitor.copy(action="deep_research",prompt="Model-generated query")
        assertEquals("Kotlin API",SemanticNativeActions.authorizedHandoff(research,"Deep Research tentang Kotlin API")?.requests?.single()?.argument)
    }
    @Test fun typedReadOnlyAndResearchPlans() {
        for((action,tool) in mapOf("system.monitor" to NativeToolRouter.Tool.MONITOR,"linux.inventory" to NativeToolRouter.Tool.LINUX,"explorer.list" to NativeToolRouter.Tool.EXPLORER,"studio.history" to NativeToolRouter.Tool.STUDIO,"provider.health" to NativeToolRouter.Tool.PROVIDER_HEALTH)){
            val plan=SemanticNativeActions.plan(NativeActionDirective(action,"","groq","model"),"semak keadaan")
            assertEquals(tool,plan?.requests?.single()?.tool)
        }
        val research=SemanticNativeActions.plan(NativeActionDirective("deep_research","entropi","gemini","model"),"buat kajian tentang entropi")
        assertEquals("entropi",research?.requests?.single()?.argument)
    }
}
