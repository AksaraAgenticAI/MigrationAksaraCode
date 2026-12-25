package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.network.ChatEvent
import org.junit.Assert.*
import org.junit.Test

class NativeRuntimeOrchestratorTest {
    @Test fun naturalAndNegatedRequestsNeverPlanLocally(){
        // Understanding (including negation such as "jangan semak RAM") belongs to the selected model.
        for(question in listOf("Macam mana keadaan market sekarang?","Telefon aku mampu tak nak compile program C++ yang besar?",
            "GCC dan Python dah dipasang ke?","Jangan semak RAM aku sekarang","Do not check RAM sekarang","padam fail aku","uji binari gcc"))
            assertNull(question,NativeRuntimePlanner.plan(question))
    }
    @Test fun typedProbeAllowsOnlyKnownBinariesAndNoReplay(){
        assertEquals(NativeToolRouter.Tool.LINUX_PROBE,NativeRuntimePlanner.plan("/native linux.probe gcc")!!.requests.single().tool)
        assertNull(NativeRuntimePlanner.plan("/native linux.probe rm"))
        assertNull(NativeRuntimePlanner.plan("semakkan",listOf(Message("u","user","/native linux.probe gcc"))))
        // A compound may only combine local read-only observations.
        assertNull(NativeRuntimePlanner.plan("/native system.monitor; /native studio.generate bulan"))
    }
    @Test fun agentLocalReadOnlyAllowlist(){
        val plan=NativeRuntimePlanner.agentPlan("/agent native: system.monitor; linux.inventory")!!
        assertEquals(setOf(NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX),plan.requests.map{it.tool}.toSet())
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: studio.generate bulan"))
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: linux.probe gcc"))
        assertNull(NativeRuntimePlanner.agentPlan("/agent native: explorer.list"))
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
            NativeRuntimeBus.publish("cortex.agent.opencode", "starting")
            val started = NativeRuntimeBus.state.value.latest.getValue("cortex.agent.opencode").startedAtElapsedMs
            assertTrue(started > 0)
            NativeRuntimeBus.publish("cortex.agent.opencode", "running")
            assertEquals(started, NativeRuntimeBus.state.value.latest.getValue("cortex.agent.opencode").startedAtElapsedMs)
            NativeRuntimeBus.publish("cortex.agent.opencode", "ok")
            assertEquals(0L, NativeRuntimeBus.state.value.latest.getValue("cortex.agent.opencode").startedAtElapsedMs)
        } finally { NativeRuntimeBus.reset() }
    }
}
