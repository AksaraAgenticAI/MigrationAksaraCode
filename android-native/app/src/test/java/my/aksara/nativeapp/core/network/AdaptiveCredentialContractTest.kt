package my.aksara.nativeapp.core.network

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AdaptiveCredentialContractTest {
    @Test fun onlyKeyedAdaptiveProvidersAreEligibleAndCloudflareRequiresAccount(){
        assertEquals(setOf("gemini","groq","workers_ai","openrouter","sealion","crowllm","nararouter"),AdaptiveCredentialProviders.ids)
        assertEquals("the main provider has no key a device could hold",AdaptiveCredentialProviders.ids+"ilmu",AdaptiveCredentialProviders.chatIds)
        for(id in AdaptiveCredentialProviders.ids){
            assertTrue(AdaptiveCredentialProviders.valid(id,"synthetic-key",if(id=="workers_ai")"a".repeat(32) else ""))
            assertFalse(AdaptiveCredentialProviders.valid(id,"bad\nkey"))
        }
        assertFalse(AdaptiveCredentialProviders.valid("workers_ai","synthetic-key"))
        for(id in listOf("apisfreellm","chatgpt_plan","openai"))assertFalse(AdaptiveCredentialProviders.valid(id,"synthetic-key"))
    }
    @Test fun dispatchAddsCredentialsOnlyToConfiguredGatewayAndNeverMutatesCallerPayload()=runBlocking {
        val key="synthetic-personal-key"
        for(allowed in listOf(true,false)){
            var called=false
            val client=OkHttpClient.Builder().addInterceptor { chain ->
                called=true
                val buffer=okio.Buffer();chain.request().body!!.writeTo(buffer)
                val wire=JSONObject(buffer.readUtf8())
                assertEquals(allowed,wire.has("adaptiveCredentials"))
                if(allowed)assertEquals(key,wire.getJSONObject("adaptiveCredentials").getJSONObject("groq").getString("key"))
                assertFalse(wire.optString("question").contains(key))
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("""{"nativeProtocol":1,"adaptiveCredentialRevision":1,"providers":[]}""".toResponseBody()).build()
            }.build()
            val origin=if(allowed)BuildConfig.API_ORIGIN else "https://unrelated.invalid"
            val api=ChatApi(origin,client).withAdaptiveDraft("groq",key)
            val payload=JSONObject().put("providerStatus",true)
            api.post(BackendRoutes.CHAT,payload)
            assertTrue(called)
            assertFalse(payload.has("adaptiveCredentials"));assertFalse(payload.toString().contains(key))
        }
    }
    @Test fun gatewayMustAcknowledgePersonalCredentialProtocol()=runBlocking {
        val client=OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"nativeProtocol":1,"providers":[]}""".toResponseBody()).build()
        }.build()
        val api=ChatApi(BuildConfig.API_ORIGIN,client).withAdaptiveDraft("groq","synthetic-personal-key")
        try{api.post(BackendRoutes.CHAT,JSONObject().put("providerStatus",true));fail("Unacknowledged credential route must fail")}
        catch(e:java.io.IOException){assertEquals("Adaptive credential gateway unavailable",e.message)}
    }
}
