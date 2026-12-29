package my.aksara.nativeapp.core.network

import org.junit.Assert.*
import org.junit.Test

class PublicProviderHealthTest {
    private var clock=86_400_000L*20_000
    private var saved=""
    private fun health(restored:String?=null)=PublicProviderHealth({clock},{saved=it},restored)
    private fun p(id:String)=PublicProviderCatalog.provider(id)
    private fun PublicProviderHealth.use(id:String,model:String="m"):Boolean=acquire(p(id),model).also{if(it)release(id)}

    @Test fun verifiedPreviewAdmissionClearsOnlyTheGateway403PauseWithoutInventingInference(){
        val h=health();val gateway=PublicProviderHealth.GATEWAY
        h.failure(gateway,"",403,"http_403")
        h.failure("blockrun","x",403,"http_403")
        assertEquals(3600L,h.view(gateway).retryAfterSeconds)
        h.previewAdmissionVerified()
        assertNull(h.view(gateway).retryAfterSeconds)
        assertFalse(h.verified(gateway))
        assertEquals(3600L,h.view("blockrun").retryAfterSeconds)
        h.failure(gateway,"",429,"rate_limit",120,true)
        h.previewAdmissionVerified()
        assertEquals(120L,h.view(gateway).retryAfterSeconds)
    }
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
        assertEquals("One silent model is not the endpoint","degraded",h.view("kilo").status)
        assertNull(h.available(p("kilo"),"kilo-auto/free"));assertNotNull(h.available(p("kilo"),"other:free"))
        h.failure("kilo","other:free",null,"timeout")
        assertEquals("timeout",h.view("kilo").status)
        clock+=130_000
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
    @Test fun aConfirmedLongWaitIsKeptAndAnUnconfirmedOneIsCheckedAgainNextDay(){
        val h=health()
        h.failure("ovhcloud","year",429,"rate_limit",842_391,confirmed=true)
        h.failure("ovhcloud","odd",429,"rate_limit",842_391)
        clock+=2*86_400_000L
        for(x in listOf(h,health(saved))){assertNull(x.available(p("ovhcloud"),"year"));assertNotNull(x.available(p("ovhcloud"),"odd"))}
        clock+=8*86_400_000L
        assertNotNull("The new window opens on its own",health(saved).available(p("ovhcloud"),"year"))
    }
    @Test fun anotherNetworkEndsConnectionFailuresButNeverAnAllowance(){
        val h=health()
        h.failure("apisfreellm","free-ai",null,"unreachable");h.failure("kilo","kilo-auto/free",429,"rate_limit",3_600);h.failure("blockrun","x",403,"http_403")
        h.networkChanged()
        assertNotNull(h.available(p("apisfreellm"),"free-ai"))
        assertNull(h.available(p("kilo"),"kilo-auto/free"));assertNull(h.available(p("blockrun"),"x"))
    }
    @Test fun aRefusedPictureDoesNotStopTextAnswersOfTheSameModel(){
        val h=health();h.success("kilo","sees:free",500)
        h.failure("kilo","sees:free",503,"http_503",images=true)
        assertNull(h.available(p("kilo"),"sees:free",images=true));assertNotNull(h.available(p("kilo"),"sees:free"))
        assertEquals("online",h.view("kilo").status)
        clock+=10*60_000L
        assertNotNull(health(saved).available(p("kilo"),"sees:free",images=true))
        assertFalse(h.seesImages("kilo","sees:free"));h.success("kilo","sees:free",500,images=true);assertTrue(health(saved).seesImages("kilo","sees:free"))
    }
    @Test fun aModelThatKeepsFailingWaitsLongerEachTimeUntilItAnswers(){
        val h=health();h.success("kilo","good",500)
        fun paused(x:PublicProviderHealth,model:String):Long{val from=clock;while(x.available(p("kilo"),model)==null)clock+=10_000;return (clock-from).also{clock=from}}
        h.failure("kilo","dead",503,"http_503");val first=paused(h,"dead")
        val waits=(1..12).map{clock+=paused(h,"dead");h.failure("kilo","dead",503,"http_503");paused(h,"dead")}
        assertEquals("One outage is still a short pause",30_000L,first)
        assertTrue(waits.toString(),waits.zipWithNext().all{(a,b)->b>=a}&&waits[1]>=2*first&&waits.last()==2*3_600_000L)
        assertNotNull("Its siblings are not held back",h.available(p("kilo"),"good"))
        assertEquals(waits.last(),paused(health(saved),"dead"))
        clock+=waits.last();h.success("kilo","dead",500);h.failure("kilo","dead",503,"http_503")
        assertEquals("An answer ends the series",30_000L,paused(h,"dead"))
        h.failure("kilo","dead",503,"http_503",45);assertEquals("A stated wait wins",60_000L,paused(h,"dead").coerceAtLeast(60_000L))
    }
    @Test fun beingAskedOftenIsNoMerit(){
        val h=health();h.success("kilo","a",500);repeat(40){h.success("ovhcloud","a",500)}
        assertEquals(h.reliability("kilo"),h.reliability("ovhcloud"),0.001)
        h.failure("ovhcloud","a",503,"http_503");h.failure("ovhcloud","b",503,"http_503")
        assertTrue(h.reliability("ovhcloud")<h.reliability("kilo"))
    }
    @Test fun oldBadMeasurementsFadeAndGoodOnesDoNot(){
        val h=health()
        h.success("kilo","slow",40_000);h.success("blockrun","fast",400)
        assertEquals(40_000.0,h.expectedFirstTokenMs("kilo","slow",8_000.0)!!,1.0)
        repeat(4){h.failure("ovhcloud","a",503,"http_503")}
        val down=h.reliability("ovhcloud")
        clock+=3*3_600_000L
        assertEquals(12_000.0,health(saved).expectedFirstTokenMs("kilo","slow",8_000.0)!!,1.0)
        clock+=3*86_400_000L
        val later=health(saved)
        assertEquals(8_000.0,later.expectedFirstTokenMs("kilo","slow",8_000.0)!!,1.0)
        assertEquals("Shown as measured",40_000.0,later.firstTokenMs("kilo","slow")!!,1.0)
        assertEquals(400.0,later.expectedFirstTokenMs("blockrun","fast",8_000.0)!!,1.0)
        assertTrue(later.reliability("ovhcloud")>down+0.2)
        assertNull(later.expectedFirstTokenMs("kilo","never",8_000.0))
    }
    @Test fun anAllowancePerModelIsStillSpentAfterARestart(){
        val h=health();repeat(2){assertTrue(h.use("ovhcloud","a"))}
        val next=health(saved)
        assertFalse(next.use("ovhcloud","a"));assertTrue(next.use("ovhcloud","b"))
        clock+=60_000;assertTrue(next.use("ovhcloud","a"))
    }
    @Test fun qualityComesFromObservedAnswersOnly(){
        val h=health()
        assertEquals("Nobody checked it: neither praised nor blamed",PublicProviderHealth.UNCHECKED,h.quality("kilo","new"),0.0)
        h.checked("kilo","able",PublicModelCheck.Result(1.0,true,emptyList()))
        h.checked("kilo","weak",PublicModelCheck.Result(0.5,false,listOf("a","b","c","d")))
        assertTrue(h.quality("kilo","able")>h.quality("kilo","new"));assertTrue(h.quality("kilo","weak")<h.quality("kilo","new")/2)
        assertTrue("Asked for JSON, it matters that it was none",h.quality("kilo","weak",structured=true)<h.quality("kilo","weak"))
        repeat(6){h.completed("kilo","cut",false)};assertTrue(h.quality("kilo","cut")<0.5)
        repeat(40){h.completed("kilo","cut",true)};assertTrue("It recovered",h.quality("kilo","cut")>0.7)
        repeat(4){h.proposed("kilo","calls",false)}
        assertTrue(h.quality("kilo","calls",actions=true)<0.4);assertEquals("Only where actions are offered",h.quality("kilo","new"),h.quality("kilo","calls"),0.001)
        assertEquals("Evidence survives a restart",h.quality("kilo","weak"),health(saved).quality("kilo","weak"),0.001)
    }
    @Test fun theQuestionSheetIsMarkedOnTheDevice(){
        val right="""{"a":34,"b":"Kumar","c":"Jumaat","d":10,"e":"ara","f":"perpustakaan","g":"no","h":[12,14,16],"i":"menyapu","j":"Kereta"}"""
        PublicModelCheck.mark(right).let{assertEquals(1.0,it.score,0.0);assertTrue(it.structured)}
        PublicModelCheck.mark("```json\n$right\n```").let{assertEquals(1.0,it.score,0.0);assertTrue(it.structured)}
        PublicModelCheck.mark("Sure! Here it is: $right Hope that helps").let{assertEquals(1.0,it.score,0.0);assertFalse("Extra text breaks a program that reads it",it.structured)}
        PublicModelCheck.mark(right.replace("34","29").replace("Kumar","Siti")).let{assertEquals(listOf("a","b"),it.missed);assertEquals(0.8,it.score,0.0)}
        for(bad in listOf("","I cannot","{broken","[]"))assertEquals(0.0,PublicModelCheck.mark(bad).score,0.0)
    }
}
