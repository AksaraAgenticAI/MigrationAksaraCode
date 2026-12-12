package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpEndpointPolicy
import my.aksara.nativeapp.core.mcp.McpServerRegistry
import my.aksara.nativeapp.core.mcp.McpServerRegistryCodec
import org.junit.Assert.*
import org.junit.Test

class McpConnectorCatalogTest {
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
}
