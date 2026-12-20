package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ProviderHostedSearchTest {
    @Test fun hostedSearchUsesEachProvidersDocumentedWireShape() {
        val claude=JSONObject().put("tools",JSONArray().put(JSONObject().put("name","aksara_today_crypto")))
        ProviderHostedSearch.apply(claude,"anthropic","claude-x")
        val tool=claude.getJSONArray("tools").getJSONObject(1)
        assertEquals(ProviderHostedSearch.ANTHROPIC_TOOL,tool.getString("type"))
        assertEquals(ProviderHostedSearch.ANTHROPIC_MAX_USES,tool.getInt("max_uses"))
        assertEquals("aksara_today_crypto",claude.getJSONArray("tools").getJSONObject(0).getString("name"))
        val gemini=JSONObject();ProviderHostedSearch.apply(gemini,"gemini","gemini-x")
        assertTrue(gemini.getJSONArray("tools").getJSONObject(0).has("google_search"))
        val openai=JSONObject().put("tools",JSONArray()).put("parallel_tool_calls",true)
        ProviderHostedSearch.apply(openai,"openai","gpt-search-preview")
        assertTrue(openai.has("web_search_options"));assertFalse(openai.has("tools")||openai.has("parallel_tool_calls"))
        assertFalse(ProviderHostedSearch.wireSupported("openai","gpt-x"))
        assertFalse(ProviderHostedSearch.wireSupported("groq","llama"))
    }

    @Test fun incompatibilityIsCachedPerModelAndExpires() {
        ProviderCompatibility.resetForTest()
        assertTrue(ProviderHostedSearch.available("gemini","gemini-a",now=0))
        ProviderCompatibility.markUnsupported(ProviderHostedSearch.FEATURE,"gemini","gemini-a",now=0)
        assertFalse(ProviderHostedSearch.available("gemini","gemini-a",now=1000))
        assertTrue(ProviderHostedSearch.available("gemini","gemini-b",now=1000))
        assertTrue(ProviderCompatibility.available("functions","gemini","gemini-a",now=1000))
        assertTrue(ProviderHostedSearch.available("gemini","gemini-a",now=8L*24*60*60*1000))
        ProviderCompatibility.resetForTest()
    }

    @Test fun citationsAreParsedFromEveryProviderAndOnlyHttpsIsKept() {
        val a=ProviderHostedSearch.Citations()
        a.response("anthropic",JSONObject().put("content",JSONArray()
            .put(JSONObject().put("type","server_tool_use").put("input",JSONObject().put("query","harga emas")))
            .put(JSONObject().put("type","web_search_tool_result").put("content",JSONArray()
                .put(JSONObject().put("url","https://a.example/1").put("title","A"))
                .put(JSONObject().put("url","http://insecure.example").put("title","X"))))
            .put(JSONObject().put("type","text").put("text","t").put("citations",JSONArray().put(JSONObject().put("url","https://a.example/1"))))))
        assertEquals(listOf("A" to "https://a.example/1"),a.sources)
        assertTrue(a.searched)
        val g=ProviderHostedSearch.Citations()
        val meta=JSONObject()
            .put("groundingChunks",JSONArray().put(JSONObject().put("web",JSONObject().put("uri","https://g.example").put("title","G"))))
            .put("webSearchQueries",JSONArray().put("cuaca kl"))
        g.response("gemini",JSONObject().put("candidates",JSONArray().put(JSONObject().put("groundingMetadata",meta))))
        val shown=g.withQueries("gemini")
        assertEquals("G" to "https://g.example",shown[0])
        assertTrue(shown[1].first.contains("cuaca kl")&&shown[1].second.startsWith("https://www.google.com/search?q="))
        val o=ProviderHostedSearch.Citations()
        o.openAi(JSONArray().put(JSONObject().put("type","url_citation").put("url_citation",JSONObject().put("url","https://o.example").put("title","O"))))
        assertEquals(listOf("O" to "https://o.example"),o.withQueries("openai"))
    }

    @Test fun streamedSearchTurnsCollectCitationsAndAcceptPauseTurn() {
        val d=PersonalSseDecoder("anthropic")
        d.accept("""{"type":"message_start","message":{"model":"claude-test"}}""")
        d.accept("""{"type":"content_block_start","index":0,"content_block":{"type":"web_search_tool_result","content":[{"url":"https://s.example","title":"S"}]}}""")
        d.accept("""{"type":"content_block_delta","index":1,"delta":{"type":"citations_delta","citation":{"url":"https://c.example","title":"C"}}}""")
        assertEquals("ok",d.accept("""{"type":"content_block_delta","index":1,"delta":{"type":"text_delta","text":"ok"}}"""))
        d.accept("""{"type":"message_delta","delta":{"stop_reason":"pause_turn"}}""")
        d.accept("""{"type":"message_stop"}""")
        assertTrue(d.terminal)
        assertEquals(listOf("S" to "https://s.example","C" to "https://c.example"),d.citations.sources)
    }

    @Test fun functionCallingFollowsModelFamilyNotAnAllowlist() {
        assertTrue(PersonalToolSelection.chatFamilyTakesTools("anthropic","claude-new-9"))
        assertTrue(PersonalToolSelection.chatFamilyTakesTools("gemini","gemini-9-pro"))
        assertTrue(PersonalToolSelection.chatFamilyTakesTools("openai","gpt-9"))
        assertTrue(PersonalToolSelection.chatFamilyTakesTools("openai","o7-mini"))
        assertFalse(PersonalToolSelection.chatFamilyTakesTools("openai","text-embedding-3"))
        assertFalse(PersonalToolSelection.chatFamilyTakesTools("openai","gpt-4o-search-preview"))
        assertFalse(PersonalToolSelection.chatFamilyTakesTools("gemini","gemini-embedding-001"))
        assertFalse(PersonalToolSelection.chatFamilyTakesTools("groq","llama-3"))
    }

    @Test fun compatibilityFrameContinuationCanProposeAgainWithAFreshNonce() {
        val frame=NativeActionFrame(listOf("today.crypto","system.monitor"))
        val next=frame.next()
        assertNotEquals(frame.token,next.token)
        val reply="Saya semak ETH juga. "+next.token+"""{"action":"today.crypto","prompt":"ETH"}"""
        assertTrue(next.finish(reply,"groq","m") is NativeActionFrame.Result.Action)
        // A stale token from the previous round never executes.
        assertTrue(next.finish("x "+frame.token+"""{"action":"today.crypto","prompt":"ETH"}""","groq","m") is NativeActionFrame.Result.Invalid)
    }
}
