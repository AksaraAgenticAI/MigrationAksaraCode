package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class LiveExecutionIntentTest {
    @Test fun narrowAgentAliases(){
        assertEquals("status peranti dan status linux",LiveExecutionIntent.agentObjective("Audit peranti aku dan Linux"))
        assertEquals("status peranti dan status linux",LiveExecutionIntent.agentObjective("Audit peranti aku dan Kali"))
        assertEquals("compiler linux",LiveExecutionIntent.nativeQuestion("semak semua compiler dalam Kali aku"))
        assertNull(LiveExecutionIntent.agentObjective("Audit peranti dan padam fail"))
        assertNull(LiveExecutionIntent.agentObjective("Tulis puisi tentang Linux"))
    }
    @Test fun multilineAndParaphrasedDiagnosticsRemainReadOnly(){
        val objective=LiveExecutionIntent.agentObjective("Boleh kau semak keadaan semasa telefon aku\nserta status Ubuntu?")
        assertEquals("status peranti dan status linux",objective)
        assertEquals(listOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX),
            NativeRuntimePlanner.agentPlan("/agent native: $objective")?.requests?.map{it.tool})
        assertEquals("status peranti dan status linux",LiveExecutionIntent.agentObjective("Please check my device\ninspect Ubuntu health"))
        assertEquals("status linux",LiveExecutionIntent.agentObjective("Cuba periksa secara mendalam\nstatus Cortex dan Kali"))
        assertNull(LiveExecutionIntent.agentObjective("Bagaimana cara semak status Linux?"))
        assertNull(LiveExecutionIntent.agentObjective("Jangan semak telefon aku"))
        assertNull(LiveExecutionIntent.agentObjective("Audit peranti\ndan pasang pakej Ubuntu"))
        assertNull(LiveExecutionIntent.agentObjective("Tolong semak telefon aku dan terangkan apa itu Linux"))
    }
    @Test fun explicitNaturalStudio(){
        assertEquals("jana imej: bulan emas",LiveExecutionIntent.nativeQuestion("hasilkan imej tentang bulan emas"))
        assertEquals("Bagaimana jana imej?",LiveExecutionIntent.nativeQuestion("Bagaimana jana imej?"))
    }
    @Test fun localRecallNeverEscalates(){
        assertEquals("ingat sesi lama: projek Linux",LiveExecutionIntent.memoryQuestion("ingat semula tentang projek Linux"))
        assertEquals("rujuk sesi lama: projek Linux",LiveExecutionIntent.memoryQuestion("rujuk sesi lama: projek Linux"))
    }
    @Test fun localRecallAliasesArePrivate(){
        assertEquals(false,NativeEpisodicMemory.request("ingat semula tentang projek Linux")?.cloud)
        assertEquals(true,NativeEpisodicMemory.request("rujuk sesi lama: projek Linux")?.cloud)
        val turns=listOf(my.aksara.nativeapp.core.storage.Message("1","user","ingat semula tentang projek Linux"),
            my.aksara.nativeapp.core.storage.Message("2","assistant","petikan peribadi",model="native-episodic-v1"))
        assertTrue(NativeEpisodicMemory.cloudHistory(turns).isEmpty())
    }
    @Test fun inventoryAndQuestionSafety(){
        assertEquals("compiler linux",LiveExecutionIntent.nativeQuestion("semak semua compiler dalam Linux aku"))
        assertEquals("hasilkan imej bulan?",LiveExecutionIntent.nativeQuestion("hasilkan imej bulan?"))
    }
    @Test fun prayerTypoStaysNative(){
        for(query in listOf("wakti solat seterusnya","waktu solat seterusnya")){
            val request=NativeRuntimePlanner.plan(LiveExecutionIntent.nativeQuestion(query))?.requests?.singleOrNull()
            assertEquals(NativeToolRouter.Tool.PRAYER,request?.tool)
            assertEquals("next",request?.argument)
        }
        assertNull(NativeToolRouter.explicit("tulis puisi tentang wakti solat"))
        assertEquals("subuh",NativeToolRouter.explicit("waktu solat subuh")?.argument)
    }
    @Test fun providerRefreshKeepsExplicitNativeIntent(){
        val request=NativeRuntimePlanner.plan("refresh provider")?.requests?.singleOrNull()
        assertEquals(NativeToolRouter.Tool.PROVIDER_HEALTH,request?.tool)
        assertEquals(true,request?.refresh)
        val prior=listOf(my.aksara.nativeapp.core.storage.Message("1","user","status multi ai"))
        assertEquals(true,NativeRuntimePlanner.plan("refresh",prior)?.requests?.singleOrNull()?.refresh)
        assertNull(NativeRuntimePlanner.plan("tulis puisi tentang provider"))
    }
    @Test fun privateLearningReportsDoNotEnterCloudHistory(){
        for(model in listOf("native-skill-transfer","native-experience-replay","adaptive-learning-v1","adaptive-reflection-v2","native-skill-registry-v9","native-identity-v2","project-registry-v8")){
            val rows=listOf(my.aksara.nativeapp.core.storage.Message("1","user","semak rekod setempat"),
                my.aksara.nativeapp.core.storage.Message("2","assistant","nota peribadi",model=model))
            assertTrue(NativeEpisodicMemory.cloudHistory(rows).isEmpty())
        }
    }
    @Test fun standalonePublicTurnNeverBecomesLaterCloudContext(){
        for(command in listOf("/umum fakta","/UMUM\tfakta")){
            val rows=listOf(my.aksara.nativeapp.core.storage.Message("1","user",command),
                my.aksara.nativeapp.core.storage.Message("2","assistant","jawapan umum",model="gemini"),
                my.aksara.nativeapp.core.storage.Message("3","user","chat biasa"),
                my.aksara.nativeapp.core.storage.Message("4","assistant","jawapan biasa"))
            assertEquals(listOf("3","4"),NativeEpisodicMemory.cloudHistory(rows).map{it.id})
        }
    }
    @Test fun lifecycleLabel(){
        assertEquals("Mencari ingatan sesi setempat",ChatResponseLifecycle.label("recall"))
        assertEquals("",ChatResponseLifecycle.label("unknown"))
    }
}
