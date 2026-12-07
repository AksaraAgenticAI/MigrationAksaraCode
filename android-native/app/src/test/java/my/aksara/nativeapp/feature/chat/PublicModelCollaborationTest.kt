package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.network.ChatEvent
import org.junit.Assert.*
import org.junit.Test

class PublicModelCollaborationTest {
    private val source="https://example.org/source"
    private val evidence=ChatEvent.Done("Observed evidence","gemini",listOf("Source" to source),
        model="evidence-model",evidenceLevel="search_excerpt",toolsUsed=listOf("web.search"))
    @Test fun collaborationCallsEachRoleOnceAndRetainsAttribution()=runBlocking {
        var publicCalls=0
        var personalCalls=0
        val stages=mutableListOf<Pair<String,String>>()
        val result=DeepResearchEngine.collaboratePublic("Cari web tentang Kotlin",{a,b->stages.add(a to b)},
            evidence={publicCalls++;evidence},
            synthesis={prompt->
                personalCalls++
                assertTrue(prompt.contains("Observed evidence"));assertTrue(prompt.contains(source))
                ChatEvent.Done("Reviewed","byok_openai",emptyList(),model="review-model")
            })
        assertEquals(1,publicCalls);assertEquals(1,personalCalls)
        assertEquals("research_findings",result.researchStatus)
        assertEquals("byok_openai",result.provider)
        assertEquals("gemini",result.nativeAudit["Evidence provider"])
        assertEquals("review-model",result.nativeAudit["Synthesis model"])
        assertEquals(listOf("Source" to source),result.sources)
        assertTrue(stages.contains("research.synthesis" to "returned"))
    }
    @Test fun missingEvidenceDoesNotSpendPersonalAllowance()=runBlocking {
        val result=DeepResearchEngine.collaboratePublic("Cari web tentang Kotlin",{_,_->},
            evidence={evidence.copy(evidenceLevel="links_only")},
            synthesis={error("Personal inference must not be called")})
        assertEquals("native_unavailable",result.researchStatus)
    }
    @Test fun failedSynthesisKeepsRealEvidenceWithoutReplay()=runBlocking {
        var calls=0
        val result=DeepResearchEngine.collaboratePublic("Cari web tentang Kotlin",{_,_->},
            evidence={evidence},synthesis={calls++;throw java.io.IOException("failed")})
        assertEquals(1,calls)
        assertEquals("research_partial",result.researchStatus)
        assertEquals("aksara_local",result.provider)
        assertTrue(result.reply.contains("Observed evidence"))
        assertEquals(listOf("Source" to source),result.sources)
    }
}
