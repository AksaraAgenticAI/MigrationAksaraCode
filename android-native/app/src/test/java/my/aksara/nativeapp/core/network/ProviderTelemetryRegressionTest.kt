package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProviderTelemetryRegressionTest{
    @Test fun reportedUsageIsNotInvented(){
        assertNull(ProviderUsage.parse(JSONObject().put("input",-1).put("output","42")))
        val u=ProviderUsage.fromProvider("gemini",JSONObject("""{"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":20,"totalTokenCount":45}}"""))!!
        assertEquals(45L,u.total)
        assertNull(u.costUsd)
    }
    @Test fun missingTotalIsNotEstimatedFromInputAndOutput(){
        val usage=ProviderUsage(10,4,null,reasoning=3)
        assertEquals(usage,ProviderUsage.parse(usage.toJson()))
        val gemini=ProviderUsage.fromProvider("gemini",JSONObject("""{"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":4,"thoughtsTokenCount":3}}"""))!!
        assertNull(gemini.total)
        assertEquals(3L,gemini.reasoning)
    }
    @Test fun reportedUsageRoundTripsWithoutInventingOtherFields(){
        val usage=ProviderUsage(5983,42,6384)
        assertEquals(usage,ProviderUsage.parse(usage.toJson()))
        assertEquals(ProviderUsage(null,0,0),ProviderUsage.parse(ProviderUsage(null,0,0).toJson()))
        assertNull(ProviderUsage.parse(ProviderUsage(null,null,null).toJson()))
    }
    @Test fun explicitReasoningAndCacheDoNotChangeReportedTotal(){
        val u=ProviderUsage.fromProvider("gemini",JSONObject("""{"usageMetadata":{"promptTokenCount":5983,"candidatesTokenCount":42,"totalTokenCount":6384,"thoughtsTokenCount":359,"cachedContentTokenCount":100}}"""))!!
        assertEquals(6384L,u.total)
        assertEquals(359L,u.reasoning)
        assertEquals(100L,u.cachedInput)
        assertEquals(u,ProviderUsage.parse(u.toJson()))
        assertNull(ProviderUsage.parse(JSONObject().put("reasoning","359")))
    }
    @Test fun billingFallbackDropsProtectedContextAndNeverReplaysMedia(){
        val input=JSONObject().put("question","Terangkan Kotlin").put("memoryNotes","secret note")
            .put("history",JSONArray().put(JSONObject().put("role","user").put("content","Hello")).put(JSONObject().put("role","assistant").put("content","Hi")))
        val out=BillingFallbackPolicy.payload(input)!!
        assertFalse(out.has("memoryNotes"))
        assertEquals(2,out.getJSONArray("history").length())
        assertNull(BillingFallbackPolicy.payload(input.put("media",JSONArray().put(JSONObject()))))
        assertFalse(PersonalProviderVault.Access("BYOK","deepseek").billingFallback)
    }
    @Test fun fallbackCannotReplayToolRequestsOrIncompleteHistory(){
        val input=JSONObject().put("question","Explain Kotlin")
        assertNotNull(BillingFallbackPolicy.payload(input))
        assertNull(BillingFallbackPolicy.payload(JSONObject(input.toString()).put("nativeMcpProtocol",2)))
        assertNull(BillingFallbackPolicy.payload(JSONObject(input.toString()).put("calculatorOnly",true)))
        assertNull(BillingFallbackPolicy.payload(JSONObject().put("question","Sara: /agent run task")))
        assertNull(BillingFallbackPolicy.payload(JSONObject(input.toString()).put("history","malformed")))
        val tooLarge=JSONArray().put(JSONObject().put("role","user").put("content","x".repeat(30001))).put(JSONObject().put("role","assistant").put("content","Earlier"))
        assertNull(BillingFallbackPolicy.payload(JSONObject(input.toString()).put("history",tooLarge)))
        assertNotNull(BillingFallbackPolicy.payload(JSONObject().put("question","Sara: Hello")))
        val one=JSONArray().put(JSONObject().put("role","user").put("content","Earlier"))
        assertNull(BillingFallbackPolicy.payload(JSONObject(input.toString()).put("history",one)))
        val reversed=JSONArray().put(JSONObject().put("role","assistant").put("content","Earlier")).put(JSONObject().put("role","user").put("content","Later"))
        assertNull(BillingFallbackPolicy.payload(JSONObject(input.toString()).put("history",reversed)))
    }
    @Test fun streamedUsageCanArriveInSeparateFrame(){
        val d=PersonalSseDecoder("openai")
        d.accept("""{"choices":[{"index":0,"delta":{"content":"Hello"},"finish_reason":"stop"}]}""")
        d.accept("""{"choices":[],"usage":{"prompt_tokens":5,"completion_tokens":1,"total_tokens":6}}""")
        d.accept("[DONE]")
        assertEquals(6L,d.usage?.total)
        assertTrue(d.terminal)
    }
}
