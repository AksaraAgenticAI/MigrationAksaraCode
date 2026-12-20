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

    @Test fun noSelectionRendersCoreOnly() {
        assertEquals(brain.core,brain.render(null))
        assertEquals(brain.core,brain.render(emptyList()))
    }

    @Test fun unknownAndDuplicateIdsAreIgnoredAndSelectionIsCapped() {
        val first=brain.sections.first().id
        assertEquals(listOf(first),brain.validIds(listOf("missing",first,first)))
        assertEquals(AksaraBrain.MAX_SECTIONS,brain.validIds(brain.sections.map{it.id}).size)
    }

    @Test fun renderedKnowledgeIsBoundedAndMatchesGatewayHeading() {
        val out=brain.render(brain.sections.map{it.id})
        assertTrue(out.contains(AksaraBrain.HEADING))
        assertTrue(out.length<=brain.maxChars)
        assertFalse(out.contains("REKONSILIASI"))
    }

    @Test fun personalRouteCarriesTheGatewayPersona() {
        val gateway=org.json.JSONObject(listOf("src/main/assets/aksara-brain.json","app/src/main/assets/aksara-brain.json","android-native/app/src/main/assets/aksara-brain.json")
            .map{File(it)}.first{it.exists()}.readText()).getJSONArray("persona")
        assertTrue(brain.persona.isNotBlank())
        val identity=brain.identity(null)
        assertTrue(identity.startsWith(brain.core))
        for(i in 0 until gateway.length())assertTrue(identity.contains(gateway.getString(i)))
        assertTrue(brain.identity(brain.sections.map{it.id}).length<=brain.maxChars)
    }
}
