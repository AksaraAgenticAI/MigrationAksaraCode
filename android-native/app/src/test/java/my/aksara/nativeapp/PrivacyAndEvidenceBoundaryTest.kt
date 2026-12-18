package my.aksara.nativeapp

import my.aksara.nativeapp.core.network.NativeSensitiveInput
import my.aksara.nativeapp.core.network.EvidenceIntegrity
import org.junit.Assert.*
import org.junit.Test

class PrivacyAndEvidenceBoundaryTest {
    @Test fun credentialDefinitionsDoNotBlockOrdinaryInference(){
        listOf("Apa itu API key?", "Explain passwords", "What is a private key?").forEach{
            assertFalse(it,NativeSensitiveInput.blocksOrdinaryInference(it))
        }
        listOf("API key = fixture", "Explain password abc123", "Apa itu API key? token = fixture").forEach{
            assertTrue(it,NativeSensitiveInput.blocksOrdinaryInference(it))
        }
        assertTrue(NativeSensitiveInput.protectedMaterial("Apa itu API key?"))
        assertTrue(NativeSensitiveInput.detected("Apa itu API key?"))
    }
    @Test fun detectsSensitiveMarkersWithoutTreatingOrdinaryUrlsAsSecrets() {
        listOf("password fixture", "kata laluan", "API key", "seed phrase",
            "test@example.invalid", "123456", "4111 1111 1111 1111",
            "alamat rumah", "access key", "tarikh lahir").forEach {
            assertTrue(it, NativeSensitiveInput.detected(it))
        }
        listOf("Explain relativity", "https://example.org/articles/science", "2 + 2", "").forEach {
            assertFalse(it, NativeSensitiveInput.detected(it))
        }
    }

    @Test fun domainVocabularyIsNotProtectedMaterialButPublicPolicyStaysConservative() {
        listOf("Aku bekerja dalam sektor bank", "Aku minat kesihatan mental", "Aku menulis tentang diagnosis", "Terangkan gaji pekerja", "Projek aku mengenai peribadi").forEach {
            assertTrue(it,NativeSensitiveInput.detected(it))
            assertFalse(it,NativeSensitiveInput.protectedMaterial(it))
        }
        listOf("password fixture","token LLM = abcdef","kata laluan peribadi","token rahsia","test@example.invalid","4111 1111 1111 1111","https://example.org?token=abc","alamat rumah aku ialah lokasi ujian").forEach {
            assertTrue(it,NativeSensitiveInput.protectedMaterial(it))
        }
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
        assertTrue(output.contains("Kandungan laman belum disahkan"))
        assertFalse(output.contains("user:secret"))
        assertFalse(output.contains("javascript:"))
        assertFalse(output.contains("Duplicate"))
        assertFalse(output.contains("http://example.org"))
    }
}
