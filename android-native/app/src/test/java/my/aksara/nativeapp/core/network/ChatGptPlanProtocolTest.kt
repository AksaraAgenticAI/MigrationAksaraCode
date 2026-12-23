package my.aksara.nativeapp.core.network

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64

class ChatGptPlanProtocolTest {
    @Test fun pkceKnownVector(){
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",ChatGptPlanProtocol.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }
    @Test fun callbacksRequireStateAndIssuedClient(){
        val a=ChatGptPlanProtocol.attempt(1455)
        val valid="/auth/callback?state="+a.state+"&code=abc&client_id=oaiapp_test"
        assertEquals("oaiapp_test",ChatGptPlanProtocol.callback(valid,a)?.clientId)
        assertNull(ChatGptPlanProtocol.callback(valid.replace(a.state,"wrong"),a))
        assertNull(ChatGptPlanProtocol.callback(valid.replace("oaiapp_test","dynamic_agent_client"),a))
        assertNull(ChatGptPlanProtocol.callback(valid+"&state="+a.state,a))
        assertNull(ChatGptPlanProtocol.callback(valid.replace("/auth/callback","/other"),a))
    }
    @Test fun returningClientCannotBeReplaced(){
        val a=ChatGptPlanProtocol.attempt(1455,"oaiapp_old")
        assertNull(ChatGptPlanProtocol.callback("/auth/callback?state="+a.state+"&code=abc&client_id=oaiapp_other",a))
    }
    @Test fun identityScopeAloneIsNotPlanPermission(){
        assertFalse(ChatGptPlanProtocol.permission("openid profile email"))
        assertFalse(ChatGptPlanProtocol.permission("chatgpt.tokens.use.direct"))
        assertTrue(ChatGptPlanProtocol.permission(ChatGptPlanProtocol.SCOPES))
    }

    @Test fun signedIdentityBindsIssuerAudienceNonceExpiry(){
        val pair=KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}.generateKeyPair()
        val pub=pair.public as RSAPublicKey
        val b64=Base64.getUrlEncoder().withoutPadding()
        fun encode(bytes:ByteArray)=b64.encodeToString(bytes)
        val jwks=JSONObject().put("keys",JSONArray().put(JSONObject().put("kid","test").put("kty","RSA")
            .put("n",encode(pub.modulus.toByteArray())).put("e",encode(pub.publicExponent.toByteArray()))))
        val now=1700000000L
        val claims=JSONObject().put("iss",ChatGptPlanProtocol.ISSUER).put("sub","test-sub")
            .put("aud","oaiapp_test").put("nonce","nonce").put("iat",now).put("exp",now+60)
        fun signed(value:JSONObject):String {
            val header=encode("""{"alg":"RS256","kid":"test"}""".toByteArray())
            val body=encode(value.toString().toByteArray())
            val text="$header.$body"
            val sig=Signature.getInstance("SHA256withRSA").run{initSign(pair.private);update(text.toByteArray());sign()}
            return "$text."+encode(sig)
        }
        val valid=signed(claims)
        assertEquals("test-sub",ChatGptPlanProtocol.identity(valid,jwks,"oaiapp_test","nonce",now).getString("sub"))
        assertTrue(runCatching{ChatGptPlanProtocol.identity(valid,jwks,"oaiapp_other","nonce",now)}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.identity(valid,jwks,"oaiapp_test","wrong",now)}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.identity(valid,jwks,"oaiapp_test","nonce",now+61)}.isFailure)
        val tampered=valid.substringBefore('.')+"."+encode(JSONObject(claims.toString()).put("sub","wrong").toString().toByteArray())+"."+valid.substringAfterLast('.')
        assertTrue(runCatching{ChatGptPlanProtocol.identity(tampered,jwks,"oaiapp_test","nonce",now)}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.identity(signed(JSONObject(claims.toString()).put("iss","https://wrong.invalid")),jwks,"oaiapp_test","nonce",now)}.isFailure)
    }
    @Test fun onlyCompletedTextStreamVerifiesInference(){
        val delta="""data: {"type":"response.output_text.delta","delta":"hello"}"""
        val complete="""data: {"type":"response.completed"}"""
        assertEquals("hello",ChatGptPlanProtocol.completedTurn(sequenceOf(delta,complete)).text)
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(delta))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(delta,"data: [DONE]"))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(delta,"""data: {"type":"response.failed"}""",complete))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(complete))}.isFailure)
    }
    @Test fun responseRequestIsStatelessAndStreaming(){
        val payload=ChatGptPlanProtocol.request("test-model",JSONArray())
        assertFalse(payload.getBoolean("store"))
        assertTrue(payload.getBoolean("stream"))
        assertFalse(payload.has("previous_response_id"))
    }

    @Test fun streamedQuotaFailureIsNotACompletedResponse(){
        val delta="""data: {"type":"response.output_text.delta","delta":"partial"}"""
        val failure="""data: {"type":"response.failed","response":{"error":{"code":"subscription_sharing_usage_limit_exceeded","message":"private details"}}}"""
        val e=runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(delta,failure))}.exceptionOrNull()
        assertTrue(e is ChatGptPlanFailure)
        assertEquals("Usage limit reached",(e as ChatGptPlanFailure).pause)
        assertFalse(e.message.orEmpty().contains("private details"))
    }

    private fun complete(vararg items:JSONObject):String="data: "+JSONObject().put("type","response.completed")
        .put("response",JSONObject().put("status","completed").put("output",JSONArray().apply{items.forEach{put(it)}}))
    private fun function(id:String="call_1",namespace:String="aksara_native"):JSONObject=JSONObject()
        .put("type","function_call").put("call_id",id).put("namespace",namespace).put("name","observe")
        .put("status","completed").put("arguments","{}")
    @Test fun onlyCompletedNamespacedCallsAreAdmitted(){
        val item=function()
        val turn=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(item)))
        assertEquals("call_1",turn.calls.single().id)
        val result=turn.calls.single().result("real observation")
        assertEquals("function_call_output",result.getString("type"))
        assertEquals("call_1",result.getString("call_id"))
        assertEquals("aksara_native",result.getString("namespace"))
        assertEquals("real observation",result.getString("output"))
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf("data: "+JSONObject().put("type","response.output_item.done").put("item",item)))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(complete(item,item)))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function(namespace=""))))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function().put("status","in_progress"))))}.isFailure)
    }
    @Test fun customCallReturnsTypedResult(){
        val item=JSONObject().put("type","custom_tool_call").put("call_id","call_custom")
            .put("namespace","aksara_public").put("name","skill_reference").put("input","camera").put("status","completed")
        val call=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(item))).calls.single()
        assertEquals("camera",call.input)
        assertEquals("custom_tool_call_output",call.result("catalogue").getString("type"))
        assertEquals("call_custom",call.result("catalogue").getString("call_id"))
    }
    @Test fun webEvidenceComesFromCompletedItems(){
        val annotations=JSONArray().put(JSONObject().put("type","url_citation").put("url","https://example.org/article").put("title","Article"))
            .put(JSONObject().put("type","url_citation").put("url","http://example.org/unsafe"))
        val message=JSONObject().put("type","message").put("content",JSONArray().put(JSONObject()
            .put("type","output_text").put("text","Answer").put("annotations",annotations)))
        val turn=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(JSONObject().put("type","web_search_call").put("status","completed"),message)))
        assertTrue(turn.webCompleted)
        assertEquals(listOf("Article" to "https://example.org/article"),turn.sources)
        val unverified=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(message)))
        assertFalse(unverified.webCompleted)
    }
    @Test fun requestIncludesNamespaceAndReasoningWithoutStoredContext(){
        val tools=ChatGptPlanToolLoop.namespace("aksara_native","Public observation",JSONArray())
        val payload=ChatGptPlanProtocol.request("test-model",JSONArray(),tools,"high")
        assertFalse(payload.getBoolean("store"))
        assertTrue(payload.getBoolean("stream"))
        assertFalse(payload.getBoolean("parallel_tool_calls"))
        assertEquals("high",payload.getJSONObject("reasoning").getString("effort"))
        assertEquals("namespace",payload.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertFalse(payload.has("previous_response_id"))
    }
    @Test fun toolDialogueRejectsRepeatedOrUnapprovedCalls(){
        val turn=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function())))
        val dialogue=ChatGptPlanToolLoop.Dialogue(JSONArray())
        assertTrue(runCatching{dialogue.accept(turn){false}}.isFailure)
        assertEquals("call_1",dialogue.accept(turn){it.namespace=="aksara_native"}?.id)
        dialogue.resolve("actual result")
        val replay=dialogue.requestInput()
        assertEquals("function_call",replay.getJSONObject(0).getString("type"))
        assertEquals("actual result",replay.getJSONObject(1).getString("output"))
        assertTrue(runCatching{dialogue.accept(turn){true}}.isFailure)
    }
    @Test fun toolLoopRunsExecutorOnceAndAggregatesUsage()=kotlinx.coroutines.runBlocking{
        val first=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function()))).copy(usage=mapOf("total_tokens" to 10))
        val final=ChatGptPlanProtocol.Turn("finished",JSONArray(),emptyList(),emptyList(),false,mapOf("total_tokens" to 15))
        var exchanges=0
        var executions=0
        val result=ChatGptPlanToolLoop.run(JSONArray(),{it.namespace=="aksara_native"},
            {input,_->if(exchanges++==0)first else {assertEquals("observed",input.getJSONObject(1).getString("output"));final}},
            {executions++;"observed"})
        assertEquals(1,executions)
        assertEquals(2,exchanges)
        assertEquals("finished",result.text)
        assertEquals(25,result.usage["total_tokens"])
    }
    @Test fun toolLoopContinuesPastSixDistinctAuthorizedCalls()=kotlinx.coroutines.runBlocking{
        var exchanges=0
        var executions=0
        val final=ChatGptPlanProtocol.Turn("finished",JSONArray(),emptyList(),emptyList(),false)
        val result=ChatGptPlanToolLoop.run(JSONArray(),{true},{_,enabled->
            if(exchanges++<10){
                assertTrue(enabled)
                ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function("call_"+exchanges))))
            }else final
        },{executions++;"observed"})
        assertEquals(10,executions)
        assertEquals(11,exchanges)
        assertEquals("finished",result.text)
    }
    @Test fun replayBudgetStopsBeforeExecutingAnActionWithoutResultSpace(){
        val initial=JSONArray().put(JSONObject().put("role","user").put("content","x".repeat(200000)))
        val dialogue=ChatGptPlanToolLoop.Dialogue(initial)
        assertFalse(dialogue.canAcceptMore())
        val turn=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function())))
        assertTrue(runCatching{dialogue.accept(turn){true}}.isFailure)
        assertEquals(initial.toString(),dialogue.requestInput().toString())
    }
    @Test fun partialToolUsageNeverPretendsToBeFullRequestTotal()=kotlinx.coroutines.runBlocking{
        val first=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function()))).copy(usage=mapOf("total_tokens" to 10,"input_tokens" to 7))
        val final=ChatGptPlanProtocol.Turn("finished",JSONArray(),emptyList(),emptyList(),false,mapOf("input_tokens" to 9))
        var exchanges=0
        val result=ChatGptPlanToolLoop.run(JSONArray(),{true},{_,_->if(exchanges++==0)first else final},{"verified"})
        assertFalse(result.usage.containsKey("total_tokens"))
        assertEquals(16,result.usage["input_tokens"])
        assertEquals(2,result.providerUsage()?.calls)
        assertEquals(2,result.providerUsage()?.reportedCalls)
        assertNull(result.providerUsage()?.total)
    }
    @Test fun responseUsageIncludesOnlyActualNumericDetails(){
        val turn=ChatGptPlanProtocol.completedTurn(sequenceOf("""data: {"type":"response.completed","response":{"output":[{"type":"message","content":[{"type":"output_text","text":"OK"}]}],"usage":{"input_tokens":15,"output_tokens":8,"total_tokens":23,"input_tokens_details":{"cached_tokens":5},"output_tokens_details":{"reasoning_tokens":3}}}}"""))
        assertEquals(5L,turn.providerUsage()?.cachedInput)
        assertEquals(3L,turn.providerUsage()?.reasoning)
        assertEquals(23L,turn.providerUsage()?.total)
    }
    @Test fun toolCancellationDoesNotStartAnotherExchange()=kotlinx.coroutines.runBlocking{
        val first=ChatGptPlanProtocol.completedTurn(sequenceOf(complete(function())))
        var exchanges=0
        val error=runCatching{ChatGptPlanToolLoop.run(JSONArray(),{true},{_,_->exchanges++;first},
            {throw kotlinx.coroutines.CancellationException("cancelled")})}.exceptionOrNull()
        assertTrue(error is kotlinx.coroutines.CancellationException)
        assertEquals(1,exchanges)
    }

}
