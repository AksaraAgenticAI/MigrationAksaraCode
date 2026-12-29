package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.AksaraVectorIcons
import my.aksara.nativeapp.core.network.AdaptiveProviders
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class IlmuConnectionTest {
    private fun read(state:String,row:String="online")=IlmuConnection.parse(JSONObject(
        """{"ilmu":{"state":"$state","spentMyr":1.5},"providers":[{"id":"groq","status":"online"},{"id":"ilmu","status":"$row"}]}"""))

    @Test fun previewAdmissionFailureIsNotAnUnreachableGatewayOrAProviderRefusal(){
        val failure=my.aksara.nativeapp.core.network.ApiFailure(403,"Gateway preview access denied.")
        val denied=IlmuConnection.failed(failure,preview=true)
        assertEquals("preview_access_denied",denied.state)
        assertEquals(403,denied.httpStatus?:-1)
        assertFalse(denied.connected)
        assertTrue(denied.label{english,_->english}.contains("HTTP 403"))
        assertEquals("gateway_http",IlmuConnection.failed(failure,preview=false).state)
    }
    @Test fun connectedNeedsTheGatewayAndTheProvider(){
        assertTrue(read("ready").connected);assertTrue(read("ready","ready").connected)
        assertFalse("no amount is shown, even if a gateway sends one",read("ready").label().contains("RM"))
        assertFalse("the provider refused the gateway's key",read("ready","offline").connected)
        for(state in listOf("server_not_configured",""))assertFalse(state,read(state).connected)
    }
    /** A limit or an empty balance is a rest that ends by itself, not a refusal of the key. */
    @Test fun aRestIsNamedInTheLanguageOfTheApp(){
        fun state(own:String,row:String)=IlmuConnection.parse(JSONObject("""{"ilmu":{"state":"$own"},"providers":[{"id":"ilmu",$row}]}"""))
        val rests=listOf(state("resting",""""status":"ready""""),state("ready",""""status":"offline","reason":"cooldown","http":402"""))
        for(rest in rests){
            assertEquals("resting",rest.state);assertFalse(rest.connected)
            assertEquals("Resting, Free Fallback answers",rest.label{english,_->english})
            assertEquals("Berehat, Free Fallback menjawab",rest.label{_,malay->malay})
        }
        assertEquals("provider_unavailable",state("resting",""""status":"offline","reason":"cooldown","http":401""").state)
    }
    /** A gateway from before ILMU, never looks like a connection. */
    @Test fun missingEvidenceIsNeverAConnection(){
        assertFalse(IlmuConnection.parse(JSONObject("""{"providers":[{"id":"ilmu","status":"online"}]}""")).connected)
        assertFalse(IlmuConnection.parse(JSONObject("""{"ilmu":{"state":"ready"}}""")).connected)
    }
    /** Shares in percent, for one page with two entrances. */
    @Test fun whatIsLeftIsShownInPercentAndNeverGuessed(){
        fun usage(json:String)=IlmuUsage.parse(JSONObject(json))
        val whole=IlmuConnection.parse(JSONObject("""{"ilmu":{"state":"ready","usage":{"paid":true,"today":{"left":82,"resetSeconds":59000},"week":{"left":40,"resetSeconds":200000},"month":{"left":9,"resetSeconds":345000},"plan":{"left":0}}},"providers":[{"id":"ilmu","status":"ready"}]}"""))
        assertEquals(IlmuUsage(IlmuUsage.Share(82,59000),IlmuUsage.Share(9,345000),0,true,IlmuUsage.Share(40,200000)),whole.usage);assertNull("nothing to add when all is well",whole.notice())
        assertEquals("ILMU credit used up, Claw Free answers",whole.copy(usage=whole.usage!!.copy(paid=false)).notice{english,_->english})
        assertEquals("Berehat, Free Fallback menjawab",whole.copy(state="resting").notice{_,malay->malay})
        assertEquals("an older gateway","Connected",whole.copy(usage=null).notice{english,_->english})
        val older=usage("""{"today":{"left":50,"resetSeconds":1},"month":{"left":50,"resetSeconds":1}}""")!!
        assertNull(older.plan);assertNull("a gateway without a weekly limit",older.week)
        for(json in listOf("{}","""{"today":{"left":50,"resetSeconds":1}}""","""{"today":{"left":120,"resetSeconds":1},"month":{"left":50,"resetSeconds":1}}""","""{"today":{"left":50},"month":{"left":50,"resetSeconds":1}}"""))assertNull(json,usage(json))
        assertEquals(listOf("Used up","1% left","100% left"),listOf(0,1,100).map{IlmuUsage.leftLabel(it){english,_->english}})
        assertEquals(listOf("Habis","Berbaki 9%"),listOf(0,9).map{IlmuUsage.leftLabel(it){_,malay->malay}})
        assertEquals(listOf("Resets in 1 min","Resets in 1 hr","Resets in 17 hr","Resets in 48 hr","Resets in 2 days","Resets in 4 days"),
            listOf(0L,3600,59000,172799,172800,345000).map{IlmuUsage.Share(1,it).resets{english,_->english}})
        assertEquals("Set semula dalam 17 jam",IlmuUsage.Share(1,59000).resets{_,malay->malay})
    }
    @Test fun theMainProviderHasItsOwnPageAndCountsAsEvidence(){
        assertFalse(IlmuConnection.PROVIDER in ProviderConnectionStatus.expected)
        assertTrue(IlmuConnection.PROVIDER in ProviderConnectionStatus.served)
        assertEquals("ILMU",ProviderIdentity.displayName(IlmuConnection.PROVIDER))
        assertEquals(AdaptiveProviders.all.size-1,AdaptiveProviders.free.size)
        assertTrue(AksaraVectorIcons.uniqueGlyph("ilmu"))
    }
}
