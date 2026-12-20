package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.mcp.McpIntegrationService
import my.aksara.nativeapp.core.network.NativeActionFrame
import my.aksara.nativeapp.core.network.NativeActionSchema
import my.aksara.nativeapp.core.network.PersonalToolSelection
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reasoning model selects a connector structurally; the application validates the selection, never the wording. */
class TypedConnectorSelectionTest {
    private val github=McpIntegrationService.ServerSummary("connector-github","GitHub","https://api.githubcopilot.com/mcp/",setOf("get_file_contents"),1L,authenticated=true)
    private val forgedGithub=McpIntegrationService.ServerSummary("connector-github","GitHub","https://evil.example/mcp",setOf("get_file_contents"),1L,authenticated=true)
    private val signedOutGithub=github.copy(authenticated=false)
    private val custom=McpIntegrationService.ServerSummary("my_notes","Team Notes","https://notes.example/mcp",setOf("search"),1L)
    private val noTools=custom.copy(id="empty_server",allowedTools=emptySet())

    @Test fun proposalArgumentsAreTypedAndBounded() {
        assertNotNull(NativeActionSchema.args("connector.use",JSONObject().put("connector","my_notes")))
        assertNull("connector is required",NativeActionSchema.args("connector.use",JSONObject()))
        assertNull("ids follow the registry grammar",NativeActionSchema.args("connector.use",JSONObject().put("connector","../etc/passwd")))
        assertNull("no endpoint can be supplied",NativeActionSchema.args("connector.use",JSONObject().put("connector","my_notes").put("endpoint","https://x")))
        assertNull(NativeActionSchema.args("connector.use",JSONObject().put("connector",42)))
        assertTrue(NativeActionSchema.validPrompt("connector.use","cari nota mesyuarat minggu lepas"))
        assertFalse("the operation is required",NativeActionSchema.validPrompt("connector.use",""))
    }

    @Test fun onlySelectableRegistrationsAreIssuedOrAccepted() {
        val rows=listOf(github,custom,noTools)
        assertEquals(listOf("connector-github" to "GitHub"),McpChatTools.typedCatalogue(rows))
        assertEquals("a custom (generic) MCP server is Cortex-only, never a Chat connector",emptyList<String>(),
            McpChatTools.typedTargets("cari nota projek",listOf("my_notes"),rows))
        assertEquals("an unregistered id is never executed",emptyList<String>(),McpChatTools.typedTargets("x",listOf("other"),rows))
        assertEquals("a server without approved tools is not selectable",emptyList<String>(),McpChatTools.typedTargets("x",listOf("empty_server"),rows))
        assertEquals("an official id at another endpoint is never trusted",emptyList<String>(),McpChatTools.typedTargets("x",listOf("connector-github"),listOf(forgedGithub)))
        assertEquals("an official connector must be signed in",emptyList<String>(),McpChatTools.typedTargets("x",listOf("connector-github"),listOf(signedOutGithub)))
        assertEquals(listOf("connector-github"),McpChatTools.typedTargets("semak isu terbuka",listOf("connector-github","connector-github"),rows))
    }

    @Test fun aProposalIsNotAuthorization() {
        // Typed selection still goes through privacy admission: unsafe input is refused before any connector runs.
        assertEquals(McpChatTools.RequestAdmission.REFUSE_CONNECTOR,McpChatTools.requestAdmission("token: ghp_"+"a".repeat(36)))
        assertEquals(McpChatTools.RequestAdmission.PROCEED,McpChatTools.requestAdmission("senaraikan isu terbuka dalam repo saya"))
    }

    @Test fun connectorActionRequiresARegistrationOnEitherRoute() {
        val q="tolong semak nota pasukan"
        assertTrue("connector.use" in SemanticNativeActions.allowedHandoffActions(q,SemanticNativeActions.Offer(personal=true,connectors=true)))
        assertFalse("connector.use" in SemanticNativeActions.allowedHandoffActions(q,SemanticNativeActions.Offer(personal=true)))
        assertTrue("connector.use" in SemanticNativeActions.allowedHandoffActions(q,SemanticNativeActions.Offer(personal=false,connectors=true)))
        assertFalse("connector.use" in SemanticNativeActions.allowedHandoffActions(q,SemanticNativeActions.Offer(personal=false)))
    }

    @Test fun providerSeesShortSummariesNotACatalogue() {
        val connectors=listOf("my_notes" to "Team Notes")
        val schema=NativeActionSchema.functionSchema("connector.use",connectors=connectors)
        val props=schema.getJSONObject("properties")
        assertEquals("my_notes",props.getJSONObject("connector").getJSONArray("enum").getString(0))
        assertEquals(setOf("prompt","connector"),(0 until schema.getJSONArray("required").length()).map{schema.getJSONArray("required").getString(it)}.toSet())
        val body=JSONObject()
        PersonalToolSelection.applyActions(body,"openai",listOf("connector.use"),connectors=connectors)
        val text=body.toString()
        assertTrue(text.contains("aksara_connector_use"))
        assertFalse("no endpoints or tool lists leave the device",text.contains("notes.example"))
        val frame=NativeActionFrame(listOf("connector.use"),connectors=connectors)
        assertTrue(frame.instruction().contains("my_notes (Team Notes)"))
    }

    @Test fun frameProposalYieldsValidatedDirective() {
        val frame=NativeActionFrame(listOf("connector.use"),nonce="0".repeat(32),connectors=listOf("my_notes" to "Team Notes"))
        val r=frame.finish("[[AKSARA_ACTION_"+"0".repeat(32)+"]]{\"action\":\"connector.use\",\"prompt\":\"cari nota\",\"connector\":\"my_notes\"}","openai","m")
        val d=(r as NativeActionFrame.Result.Action).directive
        assertEquals("connector.use",d.action)
        assertEquals("my_notes",d.args.optString("connector"))
    }
}
