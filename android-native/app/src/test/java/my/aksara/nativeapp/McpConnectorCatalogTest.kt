package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpEndpointPolicy
import my.aksara.nativeapp.core.mcp.McpServerRegistry
import my.aksara.nativeapp.core.mcp.McpServerRegistryCodec
import org.junit.Assert.*
import org.junit.Test

class McpConnectorCatalogTest {
    @Test fun approvedSchemaFingerprintSurvivesRegistryAndIgnoresObjectKeyOrder(){
        val client=my.aksara.nativeapp.core.mcp.StreamableMcpClient
        val tool=my.aksara.nativeapp.core.mcp.StreamableMcpClient.Tool("lookup","Read fixture",
            org.json.JSONObject("""{"type":"object","properties":{}}"""))
        val digest=client.toolFingerprint(tool)
        assertEquals(digest,client.toolFingerprint(tool.copy(inputSchema=org.json.JSONObject("""{"properties":{},"type":"object"}"""))))
        val row=McpServerRegistry.Registration("custom-fixture","Fixture","https://example.com/mcp",null,
            setOf("lookup"),1L,approvedFingerprints=mapOf("lookup" to digest))
        assertEquals(row,McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(row))).single())
        assertFalse(digest==client.toolFingerprint(tool.copy(description="Change fixture")))
        assertThrows(IllegalArgumentException::class.java){McpServerRegistryCodec.encode(listOf(row.copy(allowedTools=emptySet())))}
    }

    @Test fun officialCatalogPreservesOwnerOrderAndUniquePinnedHttpsEndpoints() {
        val entries=McpConnectorCatalog.entries
        assertEquals(listOf("GitHub","Netlify","Sentry","Notion","Gmail","Google Drive","Google Calendar",
            "Google Docs","Google Sheets","Google Slides","Google Chat","Google Tasks","Google Contacts"),entries.map{it.name})
        assertEquals(13,entries.map{it.id}.distinct().size)
        assertEquals(13,entries.map{it.endpoint}.distinct().size)
        assertTrue(entries.all{McpConnectorCatalog.isReserved(it.id)&&McpEndpointPolicy.validate(it.endpoint,false).scheme=="https"})
        assertEquals(9,entries.count{it.authorization==McpConnectorCatalog.Authorization.GOOGLE_WORKSPACE_CLIENT})
        assertEquals(listOf("GitHub","Netlify","Sentry","Notion"), McpConnectorCatalog.standaloneEntries.map { it.name })
        assertEquals(entries.drop(4), McpConnectorCatalog.googleEntries)
        assertEquals(3,entries.count{it.authorization==McpConnectorCatalog.Authorization.DISCOVERED_PUBLIC_CLIENT})
        assertEquals(McpConnectorCatalog.Authorization.REGISTERED_GITHUB_APP,entries.first().authorization)
    }

    @Test fun googleScopeRequestsStayInsideSelectedService() {
        val google = my.aksara.nativeapp.core.mcp.GoogleConnectorAuthorization
        val read = google.scopes("connector-gmail", false)
        val write = google.scopes("connector-gmail", true)
        assertTrue("https://www.googleapis.com/auth/gmail.readonly" in read)
        assertFalse("https://www.googleapis.com/auth/gmail.modify" in read)
        assertTrue("https://www.googleapis.com/auth/gmail.modify" in write)
        assertTrue(read.none { it.contains("/drive") })
        assertFalse(google.supportsWrite("connector-contacts"))
        assertThrows(IllegalArgumentException::class.java) { google.scopes("connector-github", false) }
    }

    @Test fun reservedConnectorCannotUseAnUnpinnedEndpointOrUnauthenticatedRegistration() {
        val entry=requireNotNull(McpConnectorCatalog.find("connector-sentry"))
        val grant=McpServerRegistry.OAuthGrant("https://mcp.sentry.dev/token","fixture-client",null,null,entry.endpoint)
        val row=McpServerRegistry.Registration(entry.id,entry.name,entry.endpoint,"fixture-access",setOf("lookup"),1L,grant)
        assertEquals(row,McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(row))).single())
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(listOf(row.copy(endpoint="https://example.com/mcp",oauth=grant.copy(resource="https://example.com/mcp"))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(listOf(row.copy(bearerToken=null,oauth=null)))
        }
        val discoveryOnly = row.copy(allowedTools=emptySet())
        assertEquals(discoveryOnly, McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(discoveryOnly))).single())
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(listOf(row.copy(id="connector-fake")))
        }
    }

    @Test fun workspaceAccountBindingAndScopeSetsRemainIsolated(){
        val g=my.aksara.nativeapp.core.mcp.GoogleConnectorAuthorization
        val first=requireNotNull(McpConnectorCatalog.find("connector-gmail"))
        val second=requireNotNull(McpConnectorCatalog.find("connector-drive"))
        fun row(e:McpConnectorCatalog.Entry,sub:String,scopes:Set<String>)=McpServerRegistry.Registration(
            e.id,e.name,e.endpoint,"fixture-access",emptySet(),1L,McpServerRegistry.OAuthGrant(
                "https://oauth2.googleapis.com/token","fixture.apps.googleusercontent.com",null,1000L,e.endpoint,
                McpServerRegistry.GoogleGrant(sub,"fixture@example.invalid",scopes)))
        val a=row(first,"fixtureA",g.scopes(first.id,false))
        val b=row(second,"fixtureA",g.scopes(second.id,false))
        assertEquals(listOf(a,b),McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(a,b))))
        assertThrows(IllegalArgumentException::class.java){McpServerRegistryCodec.encode(listOf(a,row(second,"fixtureB",g.scopes(second.id,false))))}
        assertThrows(IllegalArgumentException::class.java){McpServerRegistryCodec.encode(listOf(row(first,"fixtureA",g.scopes(second.id,false))))}
        assertTrue("openid" in g.scopes(first.id,false))
        assertEquals(setOf("https://www.googleapis.com/auth/userinfo.email"),g.canonicalScopes(setOf("email")))
    }

    @Test fun changedToolDescriptionOrSchemaRequiresFreshApproval(){
        val client=my.aksara.nativeapp.core.mcp.StreamableMcpClient
        val schema=org.json.JSONObject("""{"type":"object","properties":{}}""")
        val tool=my.aksara.nativeapp.core.mcp.StreamableMcpClient.Tool("lookup","Read fixture",schema)
        assertTrue(client.toolMatchesApproval(tool,tool.copy(inputSchema=org.json.JSONObject(schema.toString()))))
        assertFalse(client.toolMatchesApproval(tool,tool.copy(description="Delete fixture")))
        assertFalse(client.toolMatchesApproval(tool,tool.copy(inputSchema=org.json.JSONObject("""{"type":"object","additionalProperties":false}"""))))
    }
}
