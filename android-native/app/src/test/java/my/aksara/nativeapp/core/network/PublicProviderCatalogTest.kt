package my.aksara.nativeapp.core.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PublicProviderCatalogTest {
    private fun ids(provider:String,rows:String)=PublicProviderCatalog.parse(PublicProviderCatalog.provider(provider),JSONObject().put("data",JSONArray(rows))).map{it.id}

    @Test fun sixProvidersUseTheirPublishedAddressesAndCarryNoPrivateCredential(){
        assertEquals(mapOf(
            "apisfreellm" to "https://api.apisfreellm.com/v1","llmfaucet" to "https://api.llmfaucet.dev/v1",
            "kilo" to "https://ai-gateway.kilo.ai/api/v1","ai_horde" to "https://oai.aihorde.net/v1",
            "ovhcloud" to "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1","blockrun" to "https://blockrun.ai/api/v1"
        ),PublicProviderCatalog.providers.associate{it.id to it.base})
        // Documented placeholders that are the same for every caller in the world.
        assertEquals(mapOf("llmfaucet" to "free","ai_horde" to "0000000000"),
            PublicProviderCatalog.providers.filter{it.publicBearer!=null}.associate{it.id to it.publicBearer})
        assertEquals("https://api.freeapillm.com/v1",PublicProviderCatalog.provider("apisfreellm").alternateBase)
        // One logical provider: the alternate address is not a second entry with a second allowance.
        assertEquals(6,PublicProviderCatalog.ids.size)
        assertEquals(setOf("llmfaucet","ai_horde"),PublicProviderCatalog.providers.filter{!it.conversationContext}.map{it.id}.toSet())
        assertTrue(PublicProviderCatalog.ids.none{it in AdaptiveCredentialProviders.chatIds})
    }
    @Test fun onlyFreeModelsAreEligible(){
        assertEquals(listOf("kilo-auto/free","vendor/open:free"),ids("kilo",
            """[{"id":"kilo-auto/free"},{"id":"vendor/open:free","pricing":{"prompt":"0","completion":"0"}},
                {"id":"vendor/trick:free","pricing":{"prompt":"0.0001","completion":"0"}},{"id":"kilo-auto/frontier"},{"id":"vendor/paid"}]"""))
        assertEquals(listOf("nvidia/open"),ids("blockrun",
            """[{"id":"nvidia/open","billing_mode":"free"},{"id":"openai/paid","billing_mode":"paid"},{"id":"no/mode"},
                {"id":"flat/one","billing_mode":"flat"},{"id":"contradiction","billing_mode":"free","pricing":{"input":0.2}}]"""))
        assertEquals(listOf("served"),ids("ai_horde","""[{"id":"served","x_horde":{"workers":2,"queued":3}},{"id":"idle","x_horde":{"workers":0}},{"id":"unknown"}]"""))
        // OVHcloud lists the price of its keyed service. The anonymous endpoint has no account to bill.
        assertEquals(listOf("gpt-oss-20b"),ids("ovhcloud","""[{"id":"gpt-oss-20b","pricing":{"prompt":"0.04"}}]"""))
    }
    @Test fun modelsThatCannotConverseAreExcluded(){
        assertEquals(listOf("Qwen3-Coder-30B","Mistral-Small-3.2"),ids("ovhcloud",
            """[{"id":"Qwen3-Coder-30B"},{"id":"bge-m3"},{"id":"Qwen3-Embedding-8B"},{"id":"whisper-large-v3-turbo"},{"id":"Qwen3Guard-Gen-8B"},
                {"id":"stable-diffusion-xl-base-v10"},{"id":"Mistral-Small-3.2"},{"id":"nvr-tts-en-us"},{"id":"voice","output_modalities":["audio"]}]"""))
    }
    @Test fun metadataIsReportedNeverGuessed(){
        val rows=PublicProviderCatalog.parse(PublicProviderCatalog.provider("kilo"),JSONObject("""{"data":[
            {"id":"a:free","context_length":131072,"top_provider":{"max_completion_tokens":8192},"supported_parameters":["tools","reasoning"],"architecture":{"input_modalities":["text","image"],"output_modalities":["text"]}},
            {"id":"b:free","supported_parameters":["temperature"]},{"id":"c:free"}]}"""))
        assertEquals(PublicProviderCatalog.Model("a:free",131072,8192,true,true,true),rows[0])
        assertEquals(false,rows[1].tools)
        assertNull("Unreported is unknown, not unsupported",rows[2].tools)
        assertNull(rows[2].contextTokens)
        rows.forEach{assertEquals(it,PublicProviderCatalog.Model.fromJson(it.toJson()))}
    }
    @Test fun malformedCataloguesNeverThrow(){
        val provider=PublicProviderCatalog.provider("kilo")
        for(value in listOf<Any?>(null,"text",JSONObject(),JSONObject("""{"data":"x"}"""),JSONArray("""[1,null,{},{"id":"bad id\n:free"}]""")))
            assertTrue(PublicProviderCatalog.parse(provider,value).isEmpty())
    }

    @Test fun directoryIsStaleTolerantAndNeverReadsTwiceAtOnce()=runBlocking{
        var clock=1_000_000_000L
        var reads=0
        var gate=CompletableDeferred<List<PublicProviderCatalog.Model>>()
        val saved=HashMap<String,String>()
        val scope=CoroutineScope(Dispatchers.Unconfined)
        fun directory()=PublicModelDirectory({reads++;gate.await()},scope,{clock},{id,row->saved[id]=row},{saved[it]})
        val provider=PublicProviderCatalog.provider("ovhcloud")
        val directory=directory()
        assertEquals("Usable before the first read",provider.seeds,directory.models(provider))
        val first=directory.refresh(provider)
        assertSame(first,directory.refresh(provider,force=true))
        assertEquals(1,reads)
        gate.complete(listOf(PublicProviderCatalog.Model("gpt-oss-20b"),PublicProviderCatalog.Model("other")))
        first!!.join()
        assertEquals(listOf("gpt-oss-20b","other"),directory.models(provider).map{it.id})
        assertEquals("Documented facts fill unreported ones",true,directory.models(provider).first().tools)
        assertNull("Fresh",directory.refresh(provider))
        assertEquals("Survives a restart",2,directory().count("ovhcloud"))
        clock+=provider.catalogTtlMs
        gate=CompletableDeferred<List<PublicProviderCatalog.Model>>().also{it.completeExceptionally(java.io.IOException("down"))}
        directory.refresh(provider)?.join()
        assertEquals("A failed read keeps the last list",2,directory.count("ovhcloud"))
        assertNull("and is not repeated immediately",directory.refresh(provider))
        assertEquals(2,reads)
    }
}
