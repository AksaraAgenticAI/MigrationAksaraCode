package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceEntryPolicyTest {
    @Test fun externalRouteStaysInertEvenWithBothConsents() {
        val external = requireNotNull(VoiceEntryPolicy.externalVoiceRoute(null))
        for (mic in listOf(false,true)) for (cloud in listOf(false,true)) {
            assertEquals(VoiceEntryPolicy.EXTERNAL_CONFIRM,VoiceEntryPolicy.route(external,mic,cloud))
            assertFalse(VoiceEntryPolicy.route(external,mic,cloud) in VoiceEntryPolicy.activeRoutes)
        }
        assertNull(VoiceEntryPolicy.externalVoiceRoute("voice"))
        // The notification of a conversation that goes on leads back to it without a question.
        assertEquals("voice",VoiceEntryPolicy.externalVoiceRoute(null,live=true))
        assertNull(VoiceEntryPolicy.externalVoiceRoute("voice",live=true))
        assertNull(VoiceEntryPolicy.externalVoiceRoute("voice-audio"))
    }

    @Test fun internalOwnerActionsPreservePriorConsentButNeverInventNewCloudConsent() {
        assertEquals("voice",VoiceEntryPolicy.route("voice-permission",true,true))
        assertEquals("voice-permission",VoiceEntryPolicy.route("voice-permission",true,false))
        assertEquals("voice-permission",VoiceEntryPolicy.route("voice",true,false))
        assertEquals("voice-permission-audio",VoiceEntryPolicy.route("voice-audio",true,false))
        assertEquals("voice",VoiceEntryPolicy.route("voice",false,true)) // owner just tapped Start, OS mic prompt still required
    }
}
