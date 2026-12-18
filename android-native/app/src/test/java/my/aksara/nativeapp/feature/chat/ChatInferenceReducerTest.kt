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

    @Test fun actualChatEvidenceIsModelSpecificAndDoesNotProveOtherCapabilities(){
        val chat=ProviderCapabilityDetail("chat",true,true,"native",false)
        val tools=ProviderCapabilityDetail("functionCalling",true,true,"native",false)
        val snapshot=ProviderHealthSnapshot(100L,listOf(ProviderHealthDetail("gemini","Gemini","ready","fixture",null,null,"metadata",emptyList())),emptyList(),0,"ready",potential=listOf(ProviderCapabilityGroup("gemini",listOf(chat,tools))))
        val event=ChatEvent.Done("answer","gemini",emptyList(),model="fixture")
        val result=ChatInferenceReducer.apply(initial.copy(providerHealth=snapshot),"a",event,true,{42L},{200L})
        val actual=result.providerHealth!!
        assertTrue(actual.potential.single().features.first().verified)
        assertFalse(actual.potential.single().features.last().verified)
        assertEquals("fixture",actual.providers.single().lastInference!!.model)
        assertTrue(snapshot.withRetainedChatEvidence(actual,300L).potential.single().features.first().verified)
        assertFalse(snapshot.withRetainedChatEvidence(actual,900_201L).potential.single().features.first().verified)
        assertFalse(snapshot.withObservedChat("gemini","another",200L,300L).potential.single().features.first().verified)
        val failure=ChatInferenceReducer.apply(initial.copy(providerHealth=snapshot),"a",event.copy(researchStatus="native_unavailable"),true,{42L},{200L})
        assertFalse(failure.providerHealth!!.potential.single().features.first().verified)
        assertEquals("ready",failure.providers.first().second)
    }

    @Test fun concurrentRefreshNeverPromotesAnotherModelOrOutage() {
        val evidence=ProviderCheckEvidence(200,42L,200L,"session_inference",model="fixture")
        val row=ProviderHealthDetail("gemini","Gemini","ready","fixture",null,null,"metadata",emptyList())
        val fresh=ProviderHealthSnapshot(300L,listOf(row),emptyList(),0,"ready")
        val prior=fresh.copy(providers=listOf(row.copy(status="online",lastInference=evidence)))
        assertEquals("online",fresh.withConcurrentChatEvidence(prior,"gemini",300L).providers.single().status)
        val changed=fresh.copy(providers=listOf(row.copy(model="another")))
        assertEquals(changed,changed.withConcurrentChatEvidence(prior,"gemini",300L))
        val outage=fresh.copy(providers=listOf(row.copy(status="offline")))
        assertEquals(outage,outage.withConcurrentChatEvidence(prior,"gemini",300L))
        assertEquals(fresh,fresh.withConcurrentChatEvidence(prior,"gemini",900_201L))
        assertEquals(fresh,fresh.withConcurrentChatEvidence(prior,"gemini",199L))
        val newer=fresh.copy(providers=listOf(row.copy(lastInference=evidence.copy(checkedAt=250L,http=503))))
        assertEquals(newer,newer.withConcurrentChatEvidence(prior,"gemini",300L))
    }

    @Test fun inspectorUsesRequestUsageAndNeverCarriesPreviousUsageForward() {
        val trace=NativeRequestTrace("technical","high","coding","default","analysis",0,0,false,false,1)
        val usage=my.aksara.nativeapp.core.network.ProviderUsage(12,4,19,reasoning=3)
        val event=ChatEvent.Done("answer","gemini",emptyList(),model="fixture",usage=usage)
        val first=ChatInferenceReducer.apply(initial.copy(nativeTrace=trace),"a",event,true,{42L},{100L})
        val rows=first.nativeTrace!!.rows().toMap()
        assertEquals("12",rows["Input tokens"])
        assertEquals("3",rows["Reasoning tokens"])
        assertEquals("19",rows["Total tokens"])
        assertEquals("Not reported",rows["Reported cost (USD)"])
        assertEquals("12",first.nativeTrace!!.rows(false).toMap()["Token input"])
        val second=ChatInferenceReducer.apply(first,"a",event.copy(usage=null),true,{42L},{100L})
        assertEquals("Not reported",second.nativeTrace!!.rows().toMap()["Input tokens"])
    }

    @Test fun emptyAndUnmatchedDeltasPreserveStateIdentity() {
        assertSame(initial, ChatInferenceReducer.apply(initial,"a",ChatEvent.Delta(""),true,{error("unused")},{error("unused")}))
        assertSame(initial, ChatInferenceReducer.apply(initial,"missing",ChatEvent.Delta("token"),true,{error("unused")},{error("unused")}))
    }

    @Test fun deltaPreservesUntouchedMessagesAndHandlesEveryMatchingId() {
        val duplicate = initial.messages.last().copy(text="other")
        val input = initial.copy(messages=initial.messages+duplicate)
        val result = ChatInferenceReducer.apply(input,"a",ChatEvent.Delta("!"),true,{error("unused")},{error("unused")})
        assertSame(input.messages.first(),result.messages.first())
        assertEquals(listOf("question","partial!","other!"),result.messages.map { it.text })
        assertEquals(input.copy(messages=result.messages),result)
    }

    @Test fun deltaDoesNotChangeProviderEvidenceOrCompletionCount() {
        val result=ChatInferenceReducer.apply(initial,"a",ChatEvent.Delta(" token"),true,{42L},{100L})
        assertEquals("partial token",result.messages.last().text)
        assertEquals(initial.completedRequests,result.completedRequests)
        assertEquals(initial.providers,result.providers)
        assertTrue(result.messages.last().incomplete)
    }
    @Test fun perMessageUsageAndRoutingEvidenceAreNotInherited(){
        val usage=my.aksara.nativeapp.core.network.ProviderUsage(12,4,19,reasoning=3)
        val done=ChatEvent.Done("answer","gemini",emptyList(),model="fixture",usage=usage,
            nativeAudit=mapOf("Routing admission" to "protected_context","Intent preflight ms" to "80","Gateway routing ms" to "1200","Fallback used" to "false"))
        val first=ChatInferenceReducer.apply(initial,"a",done,true,{42L},{100L})
        val answer=first.messages.last()
        assertEquals(usage,answer.providerUsage)
        assertEquals("protected_context",answer.routingAdmission)
        assertEquals(80L,answer.intentPreflightMs)
        assertEquals(1200L,answer.gatewayRoutingMs)
        val next=ChatInferenceReducer.apply(first,"a",ChatEvent.Done("another","groq",emptyList(),model="fixture"),true,{42L},{100L}).messages.last()
        assertNull(next.providerUsage)
        assertNull(next.routingAdmission)
        assertNull(next.intentPreflightMs)
        assertNull(next.gatewayRoutingMs)
    }
    @Test fun partialDonePreservesTextAndCannotBecomeACompletedTurn(){
        val event=ChatEvent.Done("partial answer","gemini",emptyList(),model="fixture",partial=true)
        val result=ChatInferenceReducer.apply(initial,"a",event,true,{42L},{100L})
        assertEquals("partial answer",result.messages.last().text)
        assertTrue(result.messages.last().incomplete)
        assertEquals("partial",result.messages.last().failureClass)
        assertEquals(initial.completedRequests,result.completedRequests)
        assertEquals(initial.failedRequests+1,result.failedRequests)
        assertEquals(initial.providers,result.providers)
    }
}
