package my.aksara.nativeapp

import my.aksara.nativeapp.core.network.NativeSensitiveInput
import my.aksara.nativeapp.core.network.EvidenceIntegrity
import org.junit.Assert.*
import org.junit.Test

class PrivacyAndEvidenceBoundaryTest {
    /** The gateway runs the same cases in gateway/tests/aksara-native-gateway.test.cjs. */
    @Test fun valuesAreProtectedAndTheWordsOfATopicNeverAre(){
        val cases=org.json.JSONObject(java.io.File("../../tests/privacy-cases.json").readText())
        fun of(kind:String)=cases.getJSONArray(kind).let{a->(0 until a.length()).map{a.getString(it)}}
        of("protected").forEach{assertTrue(it,NativeSensitiveInput.protectedMaterial(it));assertTrue(it,NativeSensitiveInput.detected(it))}
        of("contact").forEach{assertFalse(it,NativeSensitiveInput.protectedMaterial(it));assertTrue(it,NativeSensitiveInput.detected(it))}
        of("ordinary").forEach{assertFalse(it,NativeSensitiveInput.detected(it))}
    }
    @Test fun externalEvidenceCannotBePromotedWithoutMatchingToolAndSources() {
        assertEquals("no_external_evidence", EvidenceIntegrity.normalizeLevel("page_text", listOf("native_web_read"), 0))
        assertEquals("links_only", EvidenceIntegrity.normalizeLevel("page_text", emptyList(), 1))
        assertEquals("search_excerpt", EvidenceIntegrity.normalizeLevel("page_text", listOf("brave_search"), 1))
        assertEquals("grounded_search", EvidenceIntegrity.normalizeLevel("page_text", listOf("google_search"), 1))
        assertEquals("page_text", EvidenceIntegrity.normalizeLevel("page_text", listOf("native_web_read"), 1))
        assertEquals("links_only", EvidenceIntegrity.normalizeLevel("unknown", listOf("native_web_read"), 1))
    }

    @Test fun sourceFormattingRejectsUnsafeSchemesAndCredentialsAndDeduplicates() {
        val output = EvidenceIntegrity.formatSources(listOf(
            "Unsafe" to "http://example.org",
            "Credential" to "https://user:secret@example.org/",
            "Script" to "javascript:alert(1)",
            "[Title](injected)\n" to "https://example.org/path",
            "Duplicate" to "https://example.org/path"
        ), "links_only")
        assertTrue(output.contains("[Title injected](https://example.org/path)"))
        assertTrue(output.contains("The pages were not checked"))
        assertFalse(output.contains("user:secret"))
        assertFalse(output.contains("javascript:"))
        assertFalse(output.contains("Duplicate"))
        assertFalse(output.contains("http://example.org"))
    }
}
