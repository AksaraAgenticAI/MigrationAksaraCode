package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.selectedProviderGlyph
import org.junit.Assert.*
import org.junit.Test

/** The decorative ten-node orbit was retired by product decision.
 * Keep coverage of the still-mounted provider glyph's factual selection. */
class AdaptiveMotionEvidenceTest {
    @Test fun previousProviderDoesNotBecomeLiveRoute() {
        assertFalse(selectedProviderGlyph("gemini","gemini",true))
        assertTrue(selectedProviderGlyph("gemini","gemini",false))
        assertFalse(selectedProviderGlyph("gemini","groq",false))
        assertFalse(selectedProviderGlyph("gemini","aksara_local",false))
    }
    @Test fun retiredAndUnknownProvidersCannotReceiveSelection() {
        for(id in listOf("nvidia","typhoon","unknown","aksara_local","")){
            assertFalse(selectedProviderGlyph(id,id,false))
        }
    }
}
