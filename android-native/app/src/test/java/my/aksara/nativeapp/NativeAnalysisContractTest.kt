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
    @Test fun selectedRouteTextAccountingIsNumericAndScoped(){
        val payload=JSONObject("""{"nativeAnalysis":{"dispatch":{"scope":"selected_route_text_only_excludes_wire_tools_media_and_internal_calls","systemBytes":22643,"questionBytes":120,"historyBytes":40,"totalTextBytes":22803,"historyTurns":1,"raw":"secret"}}}""")
        val audit=NativeResponseAudit.parse(payload)
        assertEquals("22643",audit["System text bytes"])
        assertEquals("22803",audit["Dispatch text bytes"])
        assertEquals("1",audit["Dispatch history turns"])
        assertFalse(audit.values.any{it.contains("secret")})
        payload.getJSONObject("nativeAnalysis").getJSONObject("dispatch").put("scope","unverified")
        assertFalse(NativeResponseAudit.parse(payload).containsKey("Dispatch text bytes"))
    }
    @Test fun gatewayComparisonNamesKnownProvidersAndNumbersOnly(){
        val payload=JSONObject("""{"routing":{"compared":[{"provider":"groq","tries":12,"failed":2,"responseMs":400},{"provider":"gemini","tries":0},{"provider":"secret text","tries":2}]}}""")
        assertEquals("groq (0.4 s, 12 tries, 2 failed) · gemini (untried)",NativeResponseAudit.parse(payload)["Gateway providers compared"])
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

    @Test fun networkLaneDoesNotConsumeComputeSlotsAndReleasesAfterCancellation()=runBlocking{
        val computeSeen=java.util.concurrent.atomic.AtomicInteger(-1)
        val gate=kotlinx.coroutines.CompletableDeferred<Unit>()
        // Six long cloud calls saturate the network lane, yet a compute task is still admitted at once.
        val cloud=(1..6).map{launch{NativeInferenceScheduler.runNetwork{gate.await()}}}
        kotlinx.coroutines.yield()
        assertTrue(NativeInferenceScheduler.busy)
        withTimeout(1000){NativeInferenceScheduler.run{computeSeen.set(NativeInferenceScheduler.activeCount.value)}}
        assertEquals(1,computeSeen.get())
        cloud.last().cancel()
        gate.complete(Unit)
        cloud.joinAll()
        assertEquals(0,NativeInferenceScheduler.activeCount.value)
        assertTrue(!NativeInferenceScheduler.busy)
    }

    @Test fun manyCloudCallsEndingAtOnceLeaveTheCounterAtZero()=runBlocking{
        (1..4000).map{launch(kotlinx.coroutines.Dispatchers.Default){NativeInferenceScheduler.runNetwork{}}}.joinAll()
        assertTrue(!NativeInferenceScheduler.busy)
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
