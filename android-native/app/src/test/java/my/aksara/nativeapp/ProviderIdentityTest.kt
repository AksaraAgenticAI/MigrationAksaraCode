package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.ProviderIdentity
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

    @Test fun identifiesOnlyActualBackendFinalProvider() {
        for (id in listOf("gemini", "groq", "workers_ai", "openrouter", "sealion", "crowllm", "apisfreellm", "kilo", "ai_horde", "aksara_local")) {
            assertEquals(id, ProviderIdentity.of(id)?.id)
        }
        assertEquals("gemini", ProviderIdentity.normalize(" Gemini "))
        assertNull(ProviderIdentity.of(""))
        assertNull(ProviderIdentity.of("netlify"))
        assertNull(ProviderIdentity.of("local")) // never assume a fallback is genuinely local
        assertNull(ProviderIdentity.of("some_future_provider"))
        assertEquals("NaraRouter",ProviderIdentity.displayName("nararouter"))
        assertEquals("Aksara Local",ProviderIdentity.displayName("aksara_local"))
        assertEquals("ChatGPT (Codex)",ProviderIdentity.displayName("chatgpt_plan"))
        assertEquals("Groq (BYOK)",ProviderIdentity.displayName("byok_groq"))
        assertNull(ProviderIdentity.displayName("gemini-3.5-flash-lite"))
        assertNull(ProviderIdentity.displayName("some_future_provider"))
    }
}
