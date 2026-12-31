package my.aksara.nativeapp.core.network

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AksaraBrainTest {
    private val brain=AksaraBrain.parse(listOf(
        "src/main/assets/aksara-brain.json","app/src/main/assets/aksara-brain.json","android-native/app/src/main/assets/aksara-brain.json"
    ).map{File(it)}.first{it.exists()}.readText())

    @Test fun coreIsCompactAndCarriesIdentity() {
        assertTrue(brain.core.startsWith("You are Aksara"))
        assertTrue("core must stay compact",brain.core.length<4000)
        assertTrue(brain.sections.size>=20)
    }

    @Test fun noSelectionAddsNothing() {
        assertEquals("",brain.knowledge(null))
        assertEquals("",brain.knowledge(emptyList()))
    }

    @Test fun unknownAndDuplicateIdsAreIgnoredAndCatalogueIsComplete() {
        val first=brain.sections.first().id
        assertEquals(listOf(first),brain.validIds(listOf("missing",first,first)))
        assertEquals(brain.sections.size,brain.validIds(brain.sections.map{it.id}).size)
    }

    @Test fun renderedKnowledgeIsBoundedAndMatchesGatewayHeading() {
        val out=brain.knowledge(brain.sections.map{it.id})
        assertTrue(out.contains(AksaraBrain.HEADING))
        assertTrue(out.length<=brain.maxChars)
        assertFalse(out.contains("REKONSILIASI"))
    }

    @Test fun personalRouteCarriesTheGatewayPersona() {
        val gateway=org.json.JSONObject(listOf("src/main/assets/aksara-brain.json","app/src/main/assets/aksara-brain.json","android-native/app/src/main/assets/aksara-brain.json")
            .map{File(it)}.first{it.exists()}.readText()).getJSONArray("persona")
        assertTrue(brain.persona.isNotBlank())
        val identity=brain.identity
        assertTrue(identity.startsWith(brain.core))
        for(i in 0 until gateway.length())assertTrue(identity.contains(gateway.getString(i)))
        assertTrue(identity.length+1+brain.knowledge(brain.sections.map{it.id}).length<=brain.maxChars)
    }

    private val fixture=org.json.JSONObject(listOf("../../contracts/aksara-brain-retrieval.json","contracts/aksara-brain-retrieval.json")
        .map{File(it)}.first{it.exists()}.readText()).getJSONArray("cases")
    private fun strings(a:org.json.JSONArray)=(0 until a.length()).map{a.getString(it)}

    @Test fun lexicalRankingIsIdenticalToTheGateway() {
        assertTrue(fixture.length()>=30)
        for(i in 0 until fixture.length()){
            val row=fixture.getJSONObject(i)
            assertEquals(row.getString("id"),strings(row.getJSONArray("ranked")),brain.rank(row.getString("question")))
        }
    }

    @Test fun aQuestionAboutAksaraItselfGetsTheOverviewWhateverE5Suggests() {
        for(question in listOf("explain aksara","Terangkan Aksara","apa itu aksara?"))
            assertEquals(question,listOf("aksara-overview"),brain.select(question,"Apa itu Liquid Touch?",listOf("forge-product","product-history")))
        assertTrue("creator-philosophy" in brain.select("siapa bina aksara",semantic=listOf("creator-philosophy")))
    }

    @Test fun coldSemanticEngineStillDeliversTheRelevantKnowledge() {
        // No E5 ids: this is what BYOK and local routes receive just after app start.
        assertTrue(brain.knowledge(brain.select("How do I delete a memory permanently?")).contains("KAWALAN MEMORI"))
        assertTrue(brain.select("Apakah maksud fotosintesis?").isEmpty())
        // A follow-up keeps the subject of the previous user turn.
        assertTrue("dreaming-memory" in brain.select("Boleh terangkan lagi?","Apa itu Dreaming Memory?"))
    }

    @Test fun aNameFoundOnlyInASectionsTextStillFindsThatSection() {
        for((question,id) in listOf("Bergamot Mozilla" to "live-translation","Macam mana host-key pinning" to "cortex-ssh-ui",
            "Apa fungsi Matplotlib" to "cortex-workstation","Android Keystore" to "privacy-data")){
            assertTrue(question,id in brain.select(question))
            // Fused with E5, also when E5 leans elsewhere.
            assertTrue(question,id in brain.select(question,semantic=listOf("ai-models","listening","backup-restore")))
        }
        // An ordinary word that a section uses once is no evidence.
        for(question in listOf("kucing aku tak nak makan","umur aku berapa","jelaskan eksistensialisme","hii"))
            assertEquals(question,emptyList<String>(),brain.select(question))
    }

    @Test fun broadQuestionCannotCollapseIntoOneModule() {
        val domains=brain.sections.associate{it.id to it.domain}
        // Even when the semantic ranking leans towards Cortex, the overview leads and Cortex gets one slot.
        val semantic=listOf("aksara-overview","linux-agent","cortex-workstation","cortex-agents")
        val picked=brain.select("Terangkan seni bina lengkap Aksara",semantic=semantic)
        assertEquals("aksara-overview",picked.first())
        assertTrue(picked.toString(),picked.count{domains[it]=="cortex"}<=1)
        // The always-on map names every part of the product with no selection at all.
        for(part in listOf("Adaptive AI","BYOK","Unified Memory","Voice Notes","Live Translation","Browser","Dashboard","Connector","Dynamic Island","Cortex"))
            assertTrue(part,brain.core.contains(part))
    }

    @Test fun semanticAndLexicalEvidenceAreFusedAndUnknownIdsIgnored() {
        val picked=brain.select("Apa itu Cortex?",semantic=listOf("missing","cortex-agents","linux-agent"))
        assertTrue(picked.containsAll(listOf("linux-agent","cortex-agents")))
        assertFalse("missing" in picked)
        assertTrue(picked.size<=brain.sections.size)
    }

    @Test fun completeSelectionAndActualTurnCostAgree() {
        val ids=brain.sections.map{it.id}
        val rendered=brain.knowledge(ids+ids+"unknown")
        assertEquals(AksaraBrain.HEADING+"\n"+brain.sections.joinToString("\n"){it.text},rendered)
        assertEquals(brain.identity.length,brain.promptChars(emptyList()))
        assertEquals(brain.identity.length+1+rendered.length,brain.promptChars(ids+ids))
        // Each product section is bounded, while the local excerpt still skips one
        // that does not fit the caller's actual UTF-8 byte budget.
        val large=brain.sections.maxBy{it.text.length}
        assertTrue("largest detailed section remains nontrivial and bounded",large.text.length in 1000..1300)
        assertTrue(brain.sections.all{it.text.length in 1..1300})
        val largeBytes=large.text.toByteArray(Charsets.UTF_8).size
        assertEquals(large.text,brain.localExcerpt(listOf(large.id),largeBytes))
        assertEquals("",brain.localExcerpt(listOf(large.id),largeBytes-1))
        val small=brain.sections.minBy{it.text.toByteArray(Charsets.UTF_8).size}
        val smallBytes=small.text.toByteArray(Charsets.UTF_8).size
        assertTrue("large section must exceed the smaller fixture's byte budget",largeBytes>smallBytes)
        assertEquals(small.text,brain.localExcerpt(listOf(large.id,small.id),smallBytes))
        val multibyte=brain.sections.first{it.text.toByteArray(Charsets.UTF_8).size>it.text.length}
        assertEquals("",brain.localExcerpt(listOf(multibyte.id),multibyte.text.length))
        assertEquals(multibyte.text,brain.localExcerpt(listOf(multibyte.id),multibyte.text.toByteArray(Charsets.UTF_8).size))
    }

    @Test fun excerptKeepsWholeSectionsWithinItsBudget() {
        val ids=listOf("live-translation","voice-audio")
        val first=brain.sections.first{it.id=="live-translation"}.text
        assertEquals(first,brain.excerpt(ids,first.length+1))
        assertEquals("",brain.excerpt(ids,10))
    }
}
