package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class LiveExecutionIntentTest {
    @Test fun naturalWordingNeverPlansANativeToolLocally(){
        // Malay, English, mixed, informal and typo'd requests all go to the selected model, which proposes a typed action.
        for(q in listOf("Audit peranti aku dan Linux","Please check my device","semak semua compiler dalam Ubuntu aku",
            "wakti solat seterusnya","cuaca esok kat KL?","harga btc skrg","refresh provider","status peranti","hasilkan imej bulan emas"))
            assertNull(q,NativeRuntimePlanner.plan(q))
    }
    @Test fun agentNativeObjectiveUsesTypedIdsAndStaysReadOnly(){
        assertEquals(listOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX),
            NativeRuntimePlanner.agentPlan("/agent native: system.monitor; linux.inventory gcc")?.requests?.map{it.tool})
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: studio.generate bulan"))
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: semak telefon aku"))
    }
    @Test fun localRecallCommandsStayPrivate(){
        assertEquals(false,NativeEpisodicMemory.request("ingat sesi lama: projek Linux")?.cloud)
        assertEquals(true,NativeEpisodicMemory.request("rujuk sesi lama: projek Linux")?.cloud)
        val turns=listOf(my.aksara.nativeapp.core.storage.Message("1","user","ingat sesi lama: projek Linux"),
            my.aksara.nativeapp.core.storage.Message("2","assistant","petikan peribadi",model="native-episodic-v1"))
        assertTrue(NativeEpisodicMemory.cloudHistory(turns).isEmpty())
    }
    @Test fun optionalNativeCommandGrammarIsLanguageNeutral(){
        val prayer=NativeRuntimePlanner.plan("/native live.prayer")?.requests?.singleOrNull()
        assertEquals(NativeToolRouter.Tool.PRAYER,prayer?.tool)
        assertEquals(true,prayer?.refresh)
        assertEquals(NativeToolRouter.Tool.PROVIDER_HEALTH,NativeRuntimePlanner.plan("/native provider.health full")?.requests?.singleOrNull()?.tool)
        assertNull(NativeRuntimePlanner.plan("/native provider.health ; rm -rf /"))
        assertNull(NativeToolRouter.explicit("/native terminal.run ls"))
        assertNull(NativeToolRouter.explicit("/native linux.probe bash"))
        assertEquals(3,NativeRuntimePlanner.plan("/native system.monitor; /native explorer.list; /native studio.history")?.requests?.size)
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
