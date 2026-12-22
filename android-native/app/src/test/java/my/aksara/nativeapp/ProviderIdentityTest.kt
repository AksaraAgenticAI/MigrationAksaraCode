package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.*
import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import org.junit.Assert.*
import org.junit.Test

class ProviderIdentityTest {
    @Test fun providerGlyphsAreUniqueAndRegistered() {
        val ids = listOf("gemini", "groq", "workers_ai", "openrouter", "sealion",
            "crowllm", "apisfreellm", "kilo", "ai_horde", "aksara_local")
        val icons = ids.map { requireNotNull(ProviderIdentity.of(it)).icon }
        assertEquals(ids.size, icons.toSet().size)
        assertTrue(icons.all { isKnownAksaraIcon(it) })
        assertFalse(icons.contains("network"))
        assertFalse(icons.contains("adaptive_ai"))
        assertTrue(isKnownAksaraIcon("adaptive_ai"))
    }

    @Test fun freeFallbackListsEveryProviderInOwnerOrderWithItsAccessLabel() {
        assertEquals(listOf(
            "Nara Router" to "API Key", "Open Router" to "API Key", "Groq" to "API Key", "Gemini" to "API Key",
            "SEA Lion" to "API Key", "Cloud Flare" to "API Key", "Crow LLM" to "API Key", "ApisFree LLM" to "IP Based",
            "Faucet LLM" to "Anonymous", "Kilo" to "IP Based", "Horde" to "Anonymous", "OVH Cloud" to "IP Based",
            "Block Run" to "IP Based"
        ), ProviderConnectionStatus.expected.map { requireNotNull(ProviderIdentity.of(it)).name to providerAccessLabel(it) })
        // Services without an available official mark share one neutral symbol instead of an invented logo.
        assertEquals(setOf("llmfaucet", "blockrun"), humanisticProviderArtwork.filterValues { it == "globe" }.keys)
    }

    @Test fun identifiesOnlyActualBackendFinalProvider() {
        for (id in listOf("gemini", "groq", "workers_ai", "openrouter", "sealion", "crowllm", "apisfreellm", "kilo", "ai_horde", "aksara_local")) {
            assertEquals(id, ProviderIdentity.of(id)?.id)
        }
        assertEquals("gemini", ProviderIdentity.normalize(" Gemini "))
        assertNull(ProviderIdentity.of(""))
        assertNull(ProviderIdentity.of("netlify"))
        assertNull(ProviderIdentity.of("local")) // never assume a fallback is genuinely local
        assertNull(ProviderIdentity.of("some_future_provider"))
        assertEquals("Nara Router",ProviderIdentity.displayName("nararouter"))
        assertEquals("Aksara Local",ProviderIdentity.displayName("aksara_local"))
        assertEquals("ChatGPT (Codex)",ProviderIdentity.displayName("chatgpt_plan"))
        assertEquals("Groq (BYOK)",ProviderIdentity.displayName("byok_groq"))
        assertNull(ProviderIdentity.displayName("gemini-3.5-flash-lite"))
        assertNull(ProviderIdentity.displayName("some_future_provider"))
    }
}
