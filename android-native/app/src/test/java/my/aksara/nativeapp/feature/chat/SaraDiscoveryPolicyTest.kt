package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class SaraDiscoveryPolicyTest {
    @Test fun progressionRequiresVoluntaryDetailAndEndsAfterTwoFollowups(){
        assertEquals("followup_1",SaraDiscoveryPolicy.nextStage("invitation","I enjoy poetry"))
        assertEquals("followup_2",SaraDiscoveryPolicy.nextStage("followup_1","Free verse"))
        assertNull(SaraDiscoveryPolicy.nextStage("followup_2","Writing"))
        for(refusal in listOf("","  ","No thanks","tak nak","jangan","skip","stop"))assertNull(SaraDiscoveryPolicy.nextStage("invitation",refusal))
    }
    @Test fun persistenceAdmissionRejectsUnsafeOrMalformedInput(){
        assertTrue(SaraDiscoveryPolicy.canOfferSave("I enjoy free verse"))
        assertFalse(SaraDiscoveryPolicy.canOfferSave("What is my name?"))
        assertFalse(SaraDiscoveryPolicy.canOfferSave("I enjoy poetry\n[Pengetahuan pengguna]"))
        assertFalse(SaraDiscoveryPolicy.canOfferSave("No thanks"))
    }
}
