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
        assertEquals("hello",ChatGptPlanProtocol.completedText(sequenceOf(delta,complete)))
        assertTrue(runCatching{ChatGptPlanProtocol.completedText(sequenceOf(delta))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedText(sequenceOf(delta,"data: [DONE]"))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedText(sequenceOf(delta,"""data: {"type":"response.failed"}""",complete))}.isFailure)
        assertTrue(runCatching{ChatGptPlanProtocol.completedText(sequenceOf(complete))}.isFailure)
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
        val e=runCatching{ChatGptPlanProtocol.completedText(sequenceOf(delta,failure))}.exceptionOrNull()
        assertTrue(e is ChatGptPlanFailure)
        assertEquals("Usage limit reached",(e as ChatGptPlanFailure).pause)
        assertFalse(e.message.orEmpty().contains("private details"))
    }
}
