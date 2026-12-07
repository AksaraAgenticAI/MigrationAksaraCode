package my.aksara.nativeapp.core.network

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PersonalProviderContractTest {
    @Test fun fixedOriginAndProviderSpecificAuthentication(){
        val key="synthetic-test-key"
        for(provider in PersonalProviderCatalog.providers){
            val request=PersonalProviderDiscovery.request(provider.id,key)
            assertEquals("https",request.url.scheme)
            assertEquals(provider.modelsUrl,request.url.toString())
            assertNull(request.url.query)
            assertFalse(request.url.toString().contains(key))
            assertEquals("GET",request.method)
            val headers=listOf("Authorization","x-api-key","x-goog-api-key").mapNotNull{request.header(it)}
            assertEquals(1,headers.size)
            assertTrue(headers.single().endsWith(key))
        }
        assertThrows(IllegalStateException::class.java){PersonalProviderDiscovery.request("https://evil.invalid",key)}
        assertThrows(IllegalArgumentException::class.java){PersonalProviderDiscovery.request("openai","test-key\nInjected")}
    }
    @Test fun cataloguePreservesActualModelIdsAndDoesNotInventLimits(){
        val response=JSONObject("""{"models":[{"name":"models/model-a","inputTokenLimit":2000000,"outputTokenLimit":65536,"supportedGenerationMethods":["generateContent"]},{"name":"models/model-b"},{"name":"bad model"},{"name":"models/model-a"}]}""")
        val rows=PersonalProviderCatalog.parse("gemini",response)
        assertEquals(listOf("model-a","model-b"),rows.map{it.id})
        assertEquals(2000000,rows[0].contextTokens)
        assertEquals(65536,rows[0].outputTokens)
        assertTrue(rows[0].methods.contains("generateContent"))
        assertNull(rows[1].contextTokens)
        assertNull(rows[1].outputTokens)
        val premium=PersonalProviderCatalog.parse("openrouter",JSONObject("""{"data":[{"id":"vendor/premium","context_length":1000000}]}"""))
        assertEquals("vendor/premium",premium.single().id)
        assertEquals(1000000,premium.single().contextTokens)
        assertNull(premium.single().outputTokens)
    }
    @Test fun credentialDebugRepresentationIsRedacted(){
        val credential=PersonalProviderVault.Credential(PersonalProviderVault.Profile("openai","model-test"),"synthetic-test-key")
        assertFalse(credential.toString().contains("synthetic-test-key"))
        assertFalse(credential.profile.toString().contains("synthetic-test-key"))
    }
}
