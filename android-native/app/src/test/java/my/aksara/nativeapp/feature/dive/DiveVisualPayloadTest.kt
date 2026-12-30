package my.aksara.nativeapp.feature.dive

import my.aksara.nativeapp.core.network.NativeRequestPolicy
import my.aksara.nativeapp.core.network.PublicInferenceAdmission
import org.junit.Assert.*
import org.junit.Test

class DiveVisualPayloadTest {
    @Test fun approvedImageUsesExistingMediaAdmissionWithoutHistoryOrNativeTools() {
        // Protocol fixture only: never sent. The real capture produces a JPEG in memory.
        val image = "/9j/2Q=="
        val raw = DiveVisualPayload.create(image, "gelap")
        assertFalse(raw.optBoolean("nativeSynthesis")) // synthesis would reject image fallback
        assertTrue(raw.optBoolean("imageFallbackConsent"))
        assertTrue(raw.optBoolean("equalProviderPool"))
        assertFalse(raw.optBoolean("contextFallback"))
        assertFalse(raw.optBoolean("webSearchEnabled", true))
        assertFalse(raw.optBoolean("nativeIntentRouting"))
        assertEquals(0, raw.getJSONArray("allowedNativeHandoffActions").length())
        assertEquals(0, raw.getJSONArray("history").length())
        assertEquals("", raw.optString("memoryNotes"))
        assertEquals("", raw.optString("documentText"))
        assertTrue(raw.isNull("fileUploads"))
        val media = raw.getJSONArray("media")
        assertEquals(1, media.length())
        assertEquals("image/jpeg", media.getJSONObject(0).getString("mimeType"))
        assertEquals(image, media.getJSONObject(0).getString("data"))
        val prepared = NativeRequestPolicy.prepare(raw)
        val plan = prepared.getJSONObject("nativePlan")
        assertTrue(plan.optBoolean("equalProviderPool"))
        assertEquals("provider", plan.optString("contextAnswerMode"))
        assertFalse(plan.optBoolean("contextFallback"))
        assertNull(PublicInferenceAdmission.gatewayOnly(prepared))
    }
}
