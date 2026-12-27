package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.AksaraVectorIcons
import my.aksara.nativeapp.core.network.AdaptiveProviders
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class IlmuConnectionTest {
    private fun read(state:String,row:String="online")=IlmuConnection.parse(JSONObject(
        """{"ilmu":{"state":"$state","spentMyr":1.5},"providers":[{"id":"groq","status":"online"},{"id":"ilmu","status":"$row"}]}"""))

    @Test fun connectedNeedsTheGatewayAndTheProvider(){
        assertTrue(read("ready").connected);assertTrue(read("ready","ready").connected)
        assertFalse("no amount is shown, even if a gateway sends one",read("ready").label().contains("RM"))
        assertFalse("the provider refused the gateway's key",read("ready","offline").connected)
        for(state in listOf("server_not_configured",""))assertFalse(state,read(state).connected)
    }
    /** A gateway from before ILMU, never looks like a connection. */
    @Test fun missingEvidenceIsNeverAConnection(){
        assertFalse(IlmuConnection.parse(JSONObject("""{"providers":[{"id":"ilmu","status":"online"}]}""")).connected)
        assertFalse(IlmuConnection.parse(JSONObject("""{"ilmu":{"state":"ready"}}""")).connected)
    }
    @Test fun theMainProviderHasItsOwnPageAndCountsAsEvidence(){
        assertFalse(IlmuConnection.PROVIDER in ProviderConnectionStatus.expected)
        assertTrue(IlmuConnection.PROVIDER in ProviderConnectionStatus.served)
        assertEquals("ILMU AI",ProviderIdentity.displayName(IlmuConnection.PROVIDER))
        assertEquals(AdaptiveProviders.all.size-1,AdaptiveProviders.free.size)
        assertTrue(AksaraVectorIcons.uniqueGlyph("ilmu"))
    }
}
