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
        assertEquals(listOf("GitHub","Netlify","Sentry","Notion"),entries.map{it.name})
        assertEquals(4,entries.map{it.id}.distinct().size)
        assertEquals(4,entries.map{it.endpoint}.distinct().size)
        assertTrue(entries.all{McpConnectorCatalog.isReserved(it.id)&&McpEndpointPolicy.validate(it.endpoint,false).scheme=="https"})
        assertEquals(3,entries.count{it.authorization==McpConnectorCatalog.Authorization.DISCOVERED_PUBLIC_CLIENT})
        assertEquals(McpConnectorCatalog.Authorization.REGISTERED_GITHUB_APP,entries.first().authorization)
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

    @Test fun retiredConnectorGrantIsDroppedWithoutLosingOtherRegistrations(){
        val row=McpServerRegistry.Registration("custom-fixture","Fixture","https://example.com/mcp",null,setOf("lookup"),1L)
        val stored=org.json.JSONArray(String(McpServerRegistryCodec.encode(listOf(row))))
        stored.put(org.json.JSONObject(stored.getJSONObject(0).toString()).put("id","connector-retired").put("name","Retired"))
        assertEquals(listOf(row),McpServerRegistryCodec.decode(stored.toString().toByteArray()))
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
