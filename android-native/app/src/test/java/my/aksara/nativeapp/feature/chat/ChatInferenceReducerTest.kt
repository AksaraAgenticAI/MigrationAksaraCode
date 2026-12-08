package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class ChatInferenceReducerTest {
    private val initial = ChatState(
        messages = listOf(Message("u","user","question"),Message("a","assistant","partial",incomplete=true)),
        providers = listOf("gemini" to "ready", "groq" to "ready"),
        completedRequests = 2, failedRequests = 1, lastFirstTokenMs = 17L
    )

    @Test fun completedResponseUpdatesOnlyTargetAndPreservesAttribution() {
        val event = ChatEvent.Done("answer","gemini",emptyList(),model="fixture",researchStatus="native_observation",
            toolsUsed=listOf("test.tool"),nativeAudit=mapOf("Access mode" to "BYOK","Fallback used" to "false"))
        val result = ChatInferenceReducer.apply(initial,"a",event,true,{42L},{100L})
        assertEquals(initial.messages.first(),result.messages.first())
        val answer=result.messages.last()
        assertEquals("answer",answer.text)
        assertFalse(answer.incomplete)
        assertEquals("gemini",answer.provider)
        assertEquals("fixture",answer.model)
        assertEquals(42L,answer.durationMs)
        assertEquals("BYOK",answer.routingMode)
        assertEquals(false,answer.fallbackUsed)
        assertEquals(3,result.completedRequests)
        assertEquals(1,result.failedRequests)
        assertEquals(listOf("gemini" to "online","groq" to "ready"),result.providers)
        assertEquals("finalizing",result.responsePhase)
    }

    @Test fun unavailableResponseCountsAsFailureNotSuccess() {
        val event=ChatEvent.Done("unavailable","aksara_local",emptyList(),researchStatus="native_unavailable")
        val result=ChatInferenceReducer.apply(initial,"a",event,true,{42L},{100L})
        assertEquals(2,result.completedRequests)
        assertEquals(2,result.failedRequests)
        assertEquals(initial.providers,result.providers)
        assertFalse(result.messages.last().incomplete)
    }

    @Test fun deltaDoesNotChangeProviderEvidenceOrCompletionCount() {
        val result=ChatInferenceReducer.apply(initial,"a",ChatEvent.Delta(" token"),true,{42L},{100L})
        assertEquals("partial token",result.messages.last().text)
        assertEquals(initial.completedRequests,result.completedRequests)
        assertEquals(initial.providers,result.providers)
        assertTrue(result.messages.last().incomplete)
    }
}
