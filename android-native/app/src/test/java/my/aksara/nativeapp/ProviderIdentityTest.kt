package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.ProviderIdentity
import my.aksara.nativeapp.core.design.isKnownAksaraIcon
import org.junit.Assert.*
import org.junit.Test

class ProviderIdentityTest {
    @Test fun providerGlyphsAreUniqueAndRegistered() {
        val ids = listOf("gemini", "groq", "workers_ai", "nvidia", "openrouter",
            "zai", "typhoon", "sealion", "crowllm", "ai_horde", "aksara_local")
        val icons = ids.map { requireNotNull(ProviderIdentity.of(it)).icon }
        assertEquals(ids.size, icons.toSet().size)
        assertTrue(icons.all { isKnownAksaraIcon(it) })
        assertFalse(icons.contains("network"))
        assertFalse(icons.contains("adaptive_ai"))
        assertTrue(isKnownAksaraIcon("adaptive_ai"))
    }

    @Test fun identifiesOnlyActualBackendFinalProvider() {
        for (id in listOf("gemini", "groq", "workers_ai", "nvidia", "openrouter", "zai", "typhoon", "sealion", "crowllm", "ai_horde", "aksara_local")) {
            assertEquals(id, ProviderIdentity.of(id)?.id)
        }
        assertEquals("gemini", ProviderIdentity.normalize(" Gemini "))
        assertNull(ProviderIdentity.of(""))
        assertNull(ProviderIdentity.of("netlify"))
        assertNull(ProviderIdentity.of("local")) // never assume a fallback is genuinely local
        assertNull(ProviderIdentity.of("some_future_provider"))
    }
}
