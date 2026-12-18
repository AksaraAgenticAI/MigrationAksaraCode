package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.ProviderStatusPalette
import my.aksara.nativeapp.core.design.AksaraSemanticColour
import org.junit.Assert.*
import org.junit.Test

class ProviderStatusPaletteTest {
    @Test fun ordinaryProviderStatusUsesNeutralInkWhileFailuresStaySemantic() {
        assertEquals(ProviderStatusPalette.online, ProviderStatusPalette.ready)
        assertNotEquals(ProviderStatusPalette.ready, ProviderStatusPalette.offline)
        assertNotEquals(ProviderStatusPalette.offline, ProviderStatusPalette.unknown)
        assertEquals(ProviderStatusPalette.online, ProviderStatusPalette.color("Online"))
        assertEquals(ProviderStatusPalette.ready, ProviderStatusPalette.color("ready"))
        assertEquals(ProviderStatusPalette.offline, ProviderStatusPalette.color("Backend unreachable"))
        assertEquals(ProviderStatusPalette.unknown, ProviderStatusPalette.color("Unverified"))
    }

    @Test fun summaryCountsOnlyActualProviderStates() {
        assertEquals("2 Online · 2 Ready", ProviderStatusPalette.summary(listOf(
            "gemini" to "online", "groq" to "online",
            "workers_ai" to "ready", "openrouter" to "ready")))
        assertEquals("0 Online · 0 Ready",
            ProviderStatusPalette.summary(listOf("backend" to "Backend unreachable")))
    }

    @Test fun ordinaryLabelsShareInkAndRetainSemanticExceptions(){
        val states=listOf("Online","Ready","Verified","Installed","Not installed","Default","Active","Private","Evaluating","Downloading","Quick Thinking","Autonomous","Deep Reasoning","Unverified","Configured")
        assertTrue(states.all{AksaraSemanticColour.status(it)==AksaraSemanticColour.secondary})
        assertEquals(AksaraSemanticColour.error,AksaraSemanticColour.status("Failed"))
        assertEquals(AksaraSemanticColour.warning,AksaraSemanticColour.status("Resource restricted"))
        assertEquals(AksaraSemanticColour.status("Private"),ProviderStatusPalette.color("Private"))
        assertEquals(AksaraSemanticColour.status("Degraded"),ProviderStatusPalette.color("Degraded"))
        assertEquals(AksaraSemanticColour.status("Unavailable"),ProviderStatusPalette.color("Unavailable"))
    }
}
