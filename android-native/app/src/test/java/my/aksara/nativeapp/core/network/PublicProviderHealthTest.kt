package my.aksara.nativeapp.core.network

import org.junit.Assert.*
import org.junit.Test

class PublicProviderHealthTest {
    private var clock=86_400_000L*20_000
    private var saved=""
    private fun health(restored:String?=null)=PublicProviderHealth({clock},{saved=it},restored)
    private fun p(id:String)=PublicProviderCatalog.provider(id)
    private fun PublicProviderHealth.use(id:String,model:String="m"):Boolean=acquire(p(id),model).also{if(it)release(id)}

    @Test fun publishedAllowancesAreRespectedPerProviderAndPerModel(){
        val h=health()
        repeat(2){assertTrue(h.use("ovhcloud","a"))}
        assertFalse(h.use("ovhcloud","a"))
        assertTrue("The published limit is per model",h.use("ovhcloud","b"))
        clock+=60_000
        assertTrue(h.use("ovhcloud","a"))
        repeat(10){assertTrue(h.use("blockrun","m$it"))}
        assertFalse("Shared by every model",h.use("blockrun","another"))
        assertEquals("rate limited",h.view("blockrun").status)
        repeat(20){assertTrue(h.use("llmfaucet"))}
        assertFalse(h.use("llmfaucet"))
        clock+=86_400_000
        assertTrue("Resets at midnight UTC",h.use("llmfaucet"))
    }
    @Test fun oneSecondPacingIsNotShownAsALimitedProvider(){
        val h=health();h.success("apisfreellm","free-ai",400)
        assertTrue(h.use("apisfreellm"));assertFalse(h.use("apisfreellm"))
        assertEquals("online",h.view("apisfreellm").status)
    }
    @Test fun concurrencyIsBoundedAndReleased(){
        val h=health()
        assertTrue(h.acquire(p("llmfaucet"),"auto"))
        assertFalse(h.acquire(p("llmfaucet"),"auto"))
        h.release("llmfaucet")
        assertTrue(h.acquire(p("llmfaucet"),"auto"))
    }
    @Test fun refusalScopeFollowsWhatTheEndpointSaid(){
        val h=health()
        h.failure("kilo","gone:free",404,"http_404")
        assertNull(h.available(p("kilo"),"gone:free"))
        assertNotNull(h.available(p("kilo"),"kilo-auto/free"))
        h.failure("blockrun","asks-payment",402,"http_402")
        clock+=23*3_600_000L
        assertNull("A model that asked for payment is not asked again that day",h.available(p("blockrun"),"asks-payment"))
        assertNotNull(h.available(p("blockrun"),"other"))
        h.failure("kilo","kilo-auto/free",429,"rate_limit",120)
        assertNull("Kilo limits the address, not the model",h.available(p("kilo"),"other:free"))
        assertEquals(120L,h.view("kilo").retryAfterSeconds)
        clock+=121_000
        assertNotNull(h.available(p("kilo"),"other:free"))
        h.failure("ovhcloud","a",429,"rate_limit")
        assertNull(h.available(p("ovhcloud"),"a"))
        assertNotNull(h.available(p("ovhcloud"),"b"))
    }
    @Test fun statusRequiresARealAnswer(){
        val h=health()
        assertEquals("unverified",h.view("kilo").status);assertFalse(h.verified("kilo"))
        h.success("kilo","kilo-auto/free",800)
        assertEquals("online",h.view("kilo").status);assertEquals(800L,h.view("kilo").firstTokenMs);assertTrue(h.verified("kilo"))
        clock+=16*60_000
        assertEquals("ready",h.view("kilo").status)
        h.failure("kilo","kilo-auto/free",null,"timeout")
        assertEquals("timeout",h.view("kilo").status)
        clock+=30_000
        assertEquals("degraded",h.view("kilo").status)
        h.failure("kilo","vendor/account-only",403,"http_403")
        assertEquals("A working keyless provider: only that model is closed","degraded",h.view("kilo").status)
        assertNull(h.available(p("kilo"),"vendor/account-only"));assertNotNull(h.available(p("kilo"),"kilo-auto/free"))
        h.failure("blockrun","x",403,"http_403")
        assertEquals("auth error",h.view("blockrun").status)
        assertTrue(h.reliability("kilo")<h.reliability("ovhcloud"))
    }
    @Test fun lastRequestOfAnAllowanceIsRememberedFromTheAnswerItself(){
        val h=health()
        h.success("ovhcloud","a",900);h.spent("ovhcloud","a",842_391)
        assertNull(h.available(p("ovhcloud"),"a"));assertNotNull(h.available(p("ovhcloud"),"b"))
        assertEquals("online",h.view("ovhcloud").status)
        val next=health(saved)
        assertNull(next.available(p("ovhcloud"),"a"));assertEquals(900.0,next.firstTokenMs("ovhcloud","a")!!,0.1)
        h.success("kilo","a",900);h.spent("kilo","a",60)
        assertEquals("rate limited",h.view("kilo").status)
    }
    @Test fun oneUpstreamOutageDoesNotCloseAnEndpointThatJustAnswered(){
        val h=health()
        h.success("kilo","a",500);h.failure("kilo","b",503,"http_503")
        assertNull(h.available(p("kilo"),"b"));assertNotNull(h.available(p("kilo"),"a"))
        h.failure("kilo","b",503,"http_503");assertNotNull(h.available(p("kilo"),"a"))
        h.failure("kilo","c",502,"http_502");assertNull(h.available(p("kilo"),"a"))
        h.failure("blockrun","x",503,"http_503");assertNull("Never answered: assume the endpoint itself",h.available(p("blockrun"),"y"))
    }
    @Test fun allowancesAndCooldownsSurviveRestartWithoutContent(){
        val h=health()
        repeat(2){h.use("ovhcloud","a")}
        h.failure("kilo","kilo-auto/free",429,"rate_limit",600)
        h.success("blockrun","x",500)
        val next=health(saved)
        assertNull(next.available(p("kilo"),"kilo-auto/free"))
        assertTrue(next.verified("blockrun"))
        assertFalse(saved.contains("http://")||saved.contains("https://"))
        clock-=40L*86_400_000
        val moved=health(saved)
        clock+=86_400_000
        assertNotNull("A clock moved backwards cannot block a provider for longer than a day",moved.available(p("kilo"),"kilo-auto/free"))
        health("not json")
    }
}
