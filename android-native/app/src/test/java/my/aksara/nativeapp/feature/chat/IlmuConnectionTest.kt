package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.AksaraVectorIcons
import my.aksara.nativeapp.core.network.AdaptiveProviders
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class IlmuConnectionTest {
    private fun read(state:String,row:String="online")=IlmuConnection.parse(JSONObject(
        """{"ilmu":{"state":"$state","spentMyr":1.5,"limitMyr":10},"providers":[{"id":"groq","status":"online"},{"id":"ilmu","status":"$row"}]}"""))

    @Test fun connectedNeedsBothTheTokenAndTheProvider(){
        assertTrue(read("ready").connected);assertTrue(read("ready","ready").connected)
        assertTrue(read("ready").label().endsWith("RM1.50 / RM10.00"))
        assertFalse("the provider refused the gateway's key",read("ready","offline").connected)
        for(state in listOf("owner_token_rejected","owner_token_required","server_not_configured",""))assertFalse(state,read(state).connected)
    }
    /** A gateway from before ILMU, or an unreadable amount, never looks like a connection or a price. */
    @Test fun missingEvidenceIsNeverAConnection(){
        assertFalse(IlmuConnection.parse(JSONObject("""{"providers":[{"id":"ilmu","status":"online"}]}""")).connected)
        assertFalse(IlmuConnection.parse(JSONObject("""{"ilmu":{"state":"ready"}}""")).connected)
        val unpriced=IlmuConnection.parse(JSONObject("""{"ilmu":{"state":"ready"},"providers":[{"id":"ilmu","status":"ready"}]}"""))
        assertTrue(unpriced.connected);assertFalse(unpriced.label().contains("RM"))
    }
    @Test fun theMainProviderHasItsOwnPageAndCountsAsEvidence(){
        assertFalse(IlmuConnection.PROVIDER in ProviderConnectionStatus.expected)
        assertTrue(IlmuConnection.PROVIDER in ProviderConnectionStatus.served)
        assertEquals("ILMU AI",ProviderIdentity.displayName(IlmuConnection.PROVIDER))
        assertEquals(AdaptiveProviders.all.size-1,AdaptiveProviders.free.size)
        assertTrue(AksaraVectorIcons.uniqueGlyph("ilmu"))
    }
}
