package my.aksara.nativeapp.feature.voice

import org.junit.Assert.*
import org.junit.Test

class VoiceEntryPolicyTest {
    @Test fun externalRouteStaysInertEvenWithBothConsents() {
        val external = requireNotNull(VoiceEntryPolicy.externalVoiceRoute(null))
        for (cloud in listOf(false,true)) {
            assertEquals(VoiceEntryPolicy.EXTERNAL_CONFIRM,VoiceEntryPolicy.route(external,cloud))
            assertFalse(VoiceEntryPolicy.route(external,cloud) in VoiceEntryPolicy.activeRoutes)
        }
        assertNull(VoiceEntryPolicy.externalVoiceRoute("voice"))
        // The notification of a conversation that goes on leads back to it without a question.
        assertEquals("voice",VoiceEntryPolicy.externalVoiceRoute(null,live=true))
        assertNull(VoiceEntryPolicy.externalVoiceRoute("voice",live=true))
        assertNull(VoiceEntryPolicy.externalVoiceRoute("voice-audio"))
    }

    @Test fun internalOwnerActionsPreservePriorConsentButNeverInventNewCloudConsent() {
        assertEquals("voice",VoiceEntryPolicy.route("voice-permission",true))
        assertEquals("voice-permission",VoiceEntryPolicy.route("voice-permission",false))
        assertEquals("voice-permission",VoiceEntryPolicy.route("voice",false))
        assertEquals("voice-permission-audio",VoiceEntryPolicy.route("voice-audio",false))
        assertEquals("voice",VoiceEntryPolicy.route("voice",true)) // the session asks Android for the microphone
    }
}
