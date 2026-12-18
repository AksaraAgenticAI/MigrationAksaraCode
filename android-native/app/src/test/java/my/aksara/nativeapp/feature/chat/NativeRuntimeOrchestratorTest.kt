package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.network.ChatEvent
import org.junit.Assert.*
import org.junit.Test

class NativeRuntimeOrchestratorTest {
    @Test fun semanticMarketAndMultiTool(){
        assertEquals(NativeToolRouter.Tool.CRYPTO,NativeRuntimePlanner.plan("Macam mana keadaan market sekarang?")!!.requests.single().tool)
        val plan=NativeRuntimePlanner.plan("Telefon aku mampu tak nak compile program C++ yang besar?")!!
        assertTrue(plan.readiness)
        assertEquals(setOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX),plan.requests.map{it.tool}.toSet())
        assertEquals("gcc,python",NativeRuntimePlanner.plan("GCC dan Python dah dipasang ke?")!!.requests.single().argument)
    }
    @Test fun explicitMutationAndNoReplay(){
        assertNull(NativeRuntimePlanner.plan("padam fail aku"))
        assertNull(NativeRuntimePlanner.plan("uji binari rm"))
        val probe=NativeRuntimePlanner.plan("uji binari gcc")!!
        assertEquals(NativeToolRouter.Tool.LINUX_PROBE,probe.requests.single().tool)
        assertNull(NativeRuntimePlanner.plan("semakkan",listOf(Message("u","user","uji binari gcc"))))
        assertNull(NativeRuntimePlanner.plan("semakkan",listOf(Message("u","user","jana imej: bulan"))))
    }
    @Test fun explicitDenialCannotTriggerHeuristicOrCompoundExecution(){
        for(question in listOf("Jangan semak RAM aku sekarang","Tolong jangan semak harga bitcoin sekarang",
            "Semak status linux; jangan semak RAM aku sekarang","Jangan uji binari gcc",
            "Do not check RAM sekarang","Tanpa akses fail workspace")){
            assertNull(question,NativeRuntimePlanner.plan(question))
        }
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: jangan semak RAM aku sekarang"))
        assertNotNull(NativeRuntimePlanner.plan("Telefon aku mampu tak nak compile program C++ yang besar?"))
    }
    @Test fun agentLocalReadOnlyAllowlist(){
        val plan=NativeRuntimePlanner.agentPlan("/agent native: status peranti dan status linux")!!
        assertEquals(setOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX),plan.requests.map{it.tool}.toSet())
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: jana imej: bulan"))
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: uji binari gcc"))
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: senarai fail python"))
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: padam fail aku"))
    }
    @Test fun toolLearningRecordsOnlyMetadata(){
        val req=listOf(NativeToolRouter.Request(NativeToolRouter.Tool.EXPLORER,"private"))
        val result=ChatEvent.Done("private filename","aksara_local",emptyList(),researchStatus="native_observation")
        val off=SavedConversationContext(memoryEnabled=false)
        assertEquals(off,NativeRuntimePlanner.learn(off,req,result,20))
        val on=NativeRuntimePlanner.learn(SavedConversationContext(memoryEnabled=true),req,result,20)
        assertTrue(on.learning.events.last().contains("explorer.list"))
        assertFalse(on.learning.events.last().contains("private"))
    }
    @Test fun dynamicModuleIdsCannotGrowTelemetryWithoutBound(){
        NativeRuntimeBus.reset()
        try{
            repeat(400){NativeRuntimeBus.publish("autonomous.project.step."+it,"ok",10,true)}
            val s=NativeRuntimeBus.state.value
            assertEquals(256,s.latest.size)
            assertEquals(256,s.metrics.size)
            assertFalse(s.latest.containsKey("autonomous.project.step.0"))
            assertTrue(s.latest.containsKey("autonomous.project.step.399"))
        }finally{NativeRuntimeBus.reset()}
    }
    @Test fun busRecordsRealStatusAndBoundedHistory(){
        NativeRuntimeBus.reset()
        repeat(80){NativeRuntimeBus.publish("today.crypto",if(it%2==0)"ok" else "unavailable",10,true)}
        val s=NativeRuntimeBus.state.value
        assertEquals(64,s.recent.size)
        assertEquals(80,s.metrics.getValue("today.crypto").calls)
        assertEquals(40,s.metrics.getValue("today.crypto").success)
        NativeRuntimeBus.reset()
    }

    @Test fun runtimeSignalsPreserveActualStartAcrossActivePhasesAndClearOnTerminal(){
        NativeRuntimeBus.reset()
        try {
            NativeRuntimeBus.publish("cortex.agent.hermes", "starting")
            val started = NativeRuntimeBus.state.value.latest.getValue("cortex.agent.hermes").startedAtElapsedMs
            assertTrue(started > 0)
            NativeRuntimeBus.publish("cortex.agent.hermes", "running")
            assertEquals(started, NativeRuntimeBus.state.value.latest.getValue("cortex.agent.hermes").startedAtElapsedMs)
            NativeRuntimeBus.publish("cortex.agent.hermes", "ok")
            assertEquals(0L, NativeRuntimeBus.state.value.latest.getValue("cortex.agent.hermes").startedAtElapsedMs)
        } finally { NativeRuntimeBus.reset() }
    }
}
