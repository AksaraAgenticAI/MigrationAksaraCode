package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test
import java.time.ZonedDateTime

class AksaraIntelligenceV8Test {
    private val raw="""{"schema_version":1,"entries":[{"id":"linux","title":"Aksara Linux","facts":["Terminal Alpine ARM64."]},{"id":"explorer","title":"Aksara Explorer","facts":["Pengurus fail native."]}]}"""
    @Test fun compareActualOwnerPrompt(){
        val answer=requireNotNull(AksaraIntelligenceV8.answer("Apa beza Aksara Explorer dengan Aksara Linux?",raw))
        assertTrue(answer.contains("Pengurus fail native."))
        assertTrue(answer.contains("Terminal Alpine ARM64."))
        assertTrue(answer.indexOf("**Aksara Explorer**")<answer.indexOf("**Aksara Linux**"))
        assertTrue(requireNotNull(AksaraIntelligenceV8.followUp("jelaskan yang kedua","Apa beza Aksara Explorer dengan Aksara Linux?",raw)).contains("Terminal Alpine ARM64."))
        assertNull(AksaraIntelligenceV8.answer("Bagaimana cara pasang Aksara Linux?",raw))
        assertNull(AksaraIntelligenceV8.answer("Status Aksara Linux sekarang?",raw))
    }
    @Test fun actualMalaysiaClockAndLegacyGuard(){
        val now=ZonedDateTime.parse("2026-11-24T16:05:00Z")
        assertTrue(requireNotNull(AksaraIntelligenceV8.clockAnswer("Apa tarikh hari ini?",now)).contains("25 November 2026"))
        assertTrue(requireNotNull(AksaraIntelligenceV8.clockAnswer("Pukul berapa sekarang?",now)).contains("00:05"))
        assertNull(AksaraIntelligenceV8.clockAnswer("Pukul berapa di Tokyo?",now))
        val old="tiada hasil Browser Search yang dapat disahkan. berita 2 November 2026. Ini kegagalan carian semasa"
        assertFalse(AksaraIntelligenceV8.repairLegacyGuard(old,emptyList()).contains("2 November 2026"))
        assertEquals(old,AksaraIntelligenceV8.repairLegacyGuard(old,listOf("article" to "https://example.org")))
    }
    @Test fun nativePublicNewsOnlyOnExplicitGenericQuery(){
        assertTrue(AksaraPublicNews.eligible("Apakah berita teknologi terkini? Sertakan sumber sebenar."))
        assertFalse(AksaraPublicNews.eligible("Berita teknologi terkini mengenai telefon aku"))
        assertFalse(AksaraPublicNews.eligible("Jangan cari web, berita teknologi terkini"))
    }
    @Test fun selfKnowledgeBatchIsBoundedAndDoesNotSplitOneQuestion(){
        assertEquals(listOf("Apa itu Aksara Forge?","Siapa kau?"),AksaraIntelligenceV8.batchQuestions("1. Apa itu Aksara Forge?\n2. Siapa kau?"))
        assertEquals(listOf("Apa itu Aksara Forge?","Siapa kau?"),AksaraIntelligenceV8.batchQuestions("  1) Apa itu Aksara Forge?\r\n\r\n  2.   Siapa kau?"))
        assertEquals(listOf("Apa itu Aksara Forge?","Siapa kau?"),AksaraIntelligenceV8.batchQuestions("Apa itu Aksara Forge?\nSiapa kau?"))
        assertNull(AksaraIntelligenceV8.batchQuestions("1. Apa itu Aksara Forge?"))
        assertNull(AksaraIntelligenceV8.batchQuestions("Apa itu Aksara Forge?"))
        assertNull(AksaraIntelligenceV8.batchQuestions((1..13).joinToString("\n"){"Soalan "+it}))
    }
    @Test fun forgeKnowledgeComesFromBundledRegistry(){
        val facts="""{"schema_version":1,"entries":[{"id":"forge","title":"Aksara Forge","facts":["Infrastruktur pembangunan sahaja."]}]}"""
        assertEquals("Infrastruktur pembangunan sahaja.",AksaraIntelligenceV8.answer("Apa itu Aksara Forge?",facts))
        assertNull(AksaraIntelligenceV8.answer("Status Forge sekarang?",facts))
    }
    @Test fun refreshedAppModulesAreAvailableWithoutCloudOrRuntimeClaims(){
        val facts="""{"schema_version":1,"entries":[{"id":"byok","title":"Bring Your Own API Keys","aliases":["byok"],"facts":["Profil personal."]},{"id":"camera","title":"Camera Vision","aliases":["camera vision"],"facts":["CameraX."]}]}"""
        assertTrue(requireNotNull(AksaraIntelligenceV8.answer("Apa itu BYOK?",facts)).contains("Profil personal."))
        assertTrue(requireNotNull(AksaraIntelligenceV8.answer("Apa itu Camera Vision?",facts)).contains("CameraX."))
        assertNull(AksaraIntelligenceV8.answer("Status Camera Vision sekarang?",facts))
    }
}
