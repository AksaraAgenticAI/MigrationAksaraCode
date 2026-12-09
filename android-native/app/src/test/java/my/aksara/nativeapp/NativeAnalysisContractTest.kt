package my.aksara.nativeapp

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import my.aksara.nativeapp.core.network.NativeResponseAudit
import my.aksara.nativeapp.core.network.NativeEvidenceLinks
import my.aksara.nativeapp.core.network.NativeInferenceScheduler
import kotlinx.coroutines.*

class NativeAnalysisContractTest{
    @Test fun auditOnlyExposesAllowedMetadata(){
        val payload=JSONObject("""{"nativeAnalysis":{"prompt":{"outputSections":4,"duplicates":1,"characters":88},"documentCharacters":123,"secret":"do not export"},"responseAudit":{"issues":["invalid_json","private raw text"]},"evidenceGraph":{"linkedClaims":2}}""")
        val audit=NativeResponseAudit.parse(payload)
        assertEquals("4",audit["Prompt sections"])
        assertEquals("invalid_json",audit["Format audit"])
        assertFalse(audit.values.any{it.contains("private")||it.contains("secret")})
    }
    @Test fun evidenceLinksRejectUnknownSourceAndUnsafeUrl(){
        val payload=JSONObject("""{"evidenceGraph":{"sources":[{"id":"s1","url":"https://example.org/a","title":"Source"},{"id":"s2","url":"http://bad.test","title":"Bad"}],"claims":[{"id":"c1","text":"Claim","edges":[{"source":"s1","relation":"cited"},{"source":"s2","relation":"cited"},{"source":"s3","relation":"lexical_overlap"}]}]}}""")
        assertEquals(1,NativeEvidenceLinks.parse(payload,setOf("https://example.org/a")).size)
        assertEquals("https://example.org/a",NativeEvidenceLinks.parse(payload,setOf("https://example.org/a")).first().sourceUrl)
    }
    @Test fun evidenceParserPreservesBoundedProvenanceWithoutCallingItProof(){
        val payload=JSONObject("""{"evidenceGraph":{"sources":[{"id":"s1","url":"https://example.org/a","title":"Source"}],"claims":[{"id":"c1","text":"Latency is reported as 20 ms","edges":[{"source":"s1","relation":"lexical_overlap","sharedTerms":3,"matchedTerms":["latency","reported"],"evidenceExcerpt":"The source reports average latency as 20 ms."}]}],"scope":"citation_and_text_alignment_not_entailment"}}""")
        val link=NativeEvidenceLinks.parse(payload,setOf("https://example.org/a")).single()
        assertEquals(listOf("latency","reported"),link.matchedTerms)
        assertEquals("The source reports average latency as 20 ms.",link.evidenceExcerpt)
        assertEquals("lexical_overlap",link.relation)
    }
    @Test fun schedulerBoundsConcurrencyAndReleasesAfterCancellation()=runBlocking{
        val peak=java.util.concurrent.atomic.AtomicInteger()
        val jobs=(1..5).map{launch{
            NativeInferenceScheduler.run {
                peak.updateAndGet{maxOf(it,NativeInferenceScheduler.activeCount.value)}
                delay(30)
            }
        }}
        jobs.last().cancel()
        jobs.joinAll()
        assertTrue(peak.get() in 1..2)
        assertEquals(0,NativeInferenceScheduler.activeCount.value)
    }

    @Test fun graphCannotIntroduceUnreportedOrAmbiguousSources(){
        val payload=JSONObject("""{"evidenceGraph":{"sources":[{"id":"s1","url":"https://example.org/a"},{"id":"s1","url":"https://example.org/b"},{"id":"s2","url":"https://other.test/unreported"},{"id":"s3","url":"https://example.org/a"}],"claims":[{"id":"c1","text":"claim","edges":[{"source":"s1","relation":"cited"},{"source":"s2","relation":"cited"},{"source":"s3","relation":"lexical_overlap"}]}]}}""")
        val link=NativeEvidenceLinks.parse(payload,setOf("https://example.org/a","https://example.org/b")).single()
        assertEquals("https://example.org/a",link.sourceUrl)
        assertEquals("cited",link.relation)
        assertTrue(link.matchedTerms.isEmpty())
        assertEquals("",link.evidenceExcerpt)
        assertTrue(NativeEvidenceLinks.parse(payload,emptySet()).isEmpty())
    }
}
