package my.aksara.nativeapp

import my.aksara.nativeapp.core.network.NativeSensitiveInput
import my.aksara.nativeapp.core.network.EvidenceIntegrity
import org.junit.Assert.*
import org.junit.Test

class PrivacyAndEvidenceBoundaryTest {
    /** The gateway runs the same cases in gateway/tests/aksara-native-gateway.test.cjs. */
    @Test fun linksOfASearchAboutSomethingElseAreNotPutUnderTheAnswer() {
        val answer="Zarathustra (Zoroaster) ialah pengasas kepercayaan purba dari Parsi."
        fun shown(question:String,answer:String,vararg sources:Pair<String,String>)=EvidenceIntegrity.formatSources(sources.toList(),"search_excerpt",question,answer)
        val stray=shown("zarahtrusta",answer,"Fixture Person - sound director" to "https://example.org/fixture-person","m4nj4r0" to "https://example.net/m4nj4r0")
        assertFalse(stray.contains("https://"));assertTrue(stray.contains("something else"))
        // One related source keeps them all, in whichever word or language it meets the answer.
        for((title,url) in listOf("Zoroastrianism | Britannica" to "https://example.org/z","Artikel" to "https://example.org/wiki/Zoroaster","\u30be\u30ed\u30a2\u30b9\u30bf\u30fc\u6559" to "https://example.org/x"))
            assertTrue(title,shown("zarahtrusta",answer,"m4nj4r0" to "https://example.net/m",title to url).contains(url))
        assertTrue(shown("harga bitcoin","Sekitar 90000 sekarang.","Bitcoin price" to "https://example.org/b").contains("https://example.org/b"))
        // A page the owner asked for is never judged by its words.
        assertTrue(EvidenceIntegrity.formatSources(listOf("m4nj4r0" to "https://example.net/m"),"page_text","baca ini",answer).contains("https://example.net/m"))
    }
    @Test fun valuesAreProtectedAndTheWordsOfATopicNeverAre(){
        val cases=org.json.JSONObject(java.io.File("../../tests/privacy-cases.json").readText())
        fun of(kind:String)=cases.getJSONArray(kind).let{a->(0 until a.length()).map{a.getString(it)}}
        of("protected").forEach{assertTrue(it,NativeSensitiveInput.protectedMaterial(it));assertTrue(it,NativeSensitiveInput.detected(it))}
        of("contact").forEach{assertFalse(it,NativeSensitiveInput.protectedMaterial(it));assertTrue(it,NativeSensitiveInput.detected(it))}
        of("ordinary").forEach{assertFalse(it,NativeSensitiveInput.detected(it))}
        of("connector_ordinary").forEach{assertFalse(it,NativeSensitiveInput.connectorPayloadDetected(it))}
        of("connector_sensitive").forEach{assertTrue(it,NativeSensitiveInput.connectorPayloadDetected(it))}
        of("protected").forEach{assertFalse(it,NativeSensitiveInput.protectedMaterial(NativeSensitiveInput.redacted(it)))}
        cases.getJSONArray("redacted").let{a->(0 until a.length()).map{a.getJSONArray(it)}}.forEach{
            assertEquals(it.getString(1),NativeSensitiveInput.redacted(it.getString(0)))}
    }
    @Test fun aSharedConversationTravelsWithoutTheSecretsInIt(){
        fun payload()=org.json.JSONObject().put("question","teruskan").put("equalProviderPool",true).put("contextFallback",true)
            .put("memoryNotes","password: kucing hitam").put("summary","otp 482913")
            .put("history",org.json.JSONArray().put(org.json.JSONObject().put("role","user").put("content","kunci\napi_key=abcdefgh")))
            .put("thoughtLedger",org.json.JSONArray().put(org.json.JSONObject().put("idea","password: kucing hitam")))
        val policy=my.aksara.nativeapp.core.network.NativeRequestPolicy
        val shared=policy.prepare(payload())
        assertTrue(shared.getJSONObject("nativePlan").getJSONArray("providers").length()>1)
        for(value in listOf("kucing","482913","abcdefgh"))assertFalse(value,shared.toString().contains(value))
        assertEquals("kunci\n[removed]",shared.getJSONArray("history").getJSONObject(0).getString("content"))
        assertTrue("A provider chosen by name gets the conversation as it is",policy.prepare(payload(),personalTextTransport=true).toString().contains("abcdefgh"))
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
