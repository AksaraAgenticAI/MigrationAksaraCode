package my.aksara.nativeapp

import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.mcp.McpArgumentSchema
import my.aksara.nativeapp.core.mcp.McpEndpointPolicy
import my.aksara.nativeapp.core.mcp.McpServerRegistry
import my.aksara.nativeapp.core.mcp.McpServerRegistryCodec
import my.aksara.nativeapp.core.mcp.McpSseParser
import my.aksara.nativeapp.core.mcp.StreamableMcpClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.buffer
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class McpSecurityProtocolTest {
    @Test fun googleConsentRestoresExactScopesAndRejectsOtherTicketOrEpoch(){
        val g=my.aksara.nativeapp.core.mcp.GoogleConnectorAuthorization
        val consent=my.aksara.nativeapp.core.mcp.GoogleConnectorAuthorization.Consent("connector-gmail",g.scopes("connector-gmail",true),9L)
        val row=my.aksara.nativeapp.core.mcp.GoogleConnectorAuthorization.PendingConsent("00000000-0000-4000-8000-000000000001",consent,10000L)
        val restored=g.decodePending(g.encodePending(row))
        assertEquals(row,restored)
        assertTrue(g.pendingMatches(restored,row.ticket,9L,9999L))
        assertFalse(g.pendingMatches(restored,row.ticket,10L,9999L))
        assertFalse(g.pendingMatches(restored,row.ticket,9L,10001L))
        assertFalse(g.pendingMatches(restored,"other",9L,9999L))
    }
    @Test fun githubDeviceRecoveryPreservesExpiryAndAccountEpoch(){
        val oauth=my.aksara.nativeapp.core.mcp.McpOAuth
        val flow=my.aksara.nativeapp.core.mcp.McpOAuth.GitHubDeviceGrant("ABCD-1234","device-code","client",3000L,5L,7L,10000L)
        val restored=oauth.decodeGitHubDevice(oauth.encodeGitHubDevice(flow),4000L,1000L)
        assertEquals(7000L,restored.deadline)
        assertEquals(7L,restored.epoch)
        assertEquals(flow.deviceCode,restored.deviceCode)
        assertFalse(restored.toString().contains(flow.deviceCode))
        assertThrows(IllegalArgumentException::class.java){oauth.decodeGitHubDevice(oauth.encodeGitHubDevice(flow),10000L,1000L)}
    }
    @Test fun pendingOAuthRoundTripRetainsStateAndRevocationBinding(){
        val oauth=my.aksara.nativeapp.core.mcp.McpOAuth
        val flow=my.aksara.nativeapp.core.mcp.McpOAuth.Pending("Example","https://example.com/mcp",
            "https://example.com","https://example.com/token","client",oauth.verifier(),oauth.verifier(),
            setOf("lookup"),2000L,null,"https://example.com/mcp",7L)
        val restored=oauth.decodePending(oauth.encodePending(flow))
        assertEquals(flow,restored)
        assertTrue(oauth.matchesPending(restored,flow.state,7L,1999L))
        assertFalse(oauth.matchesPending(restored,flow.state,8L,1999L))
        assertFalse(oauth.matchesPending(restored,flow.state,7L,2001L))
        assertFalse(oauth.matchesPending(restored,oauth.verifier(),7L,1999L))
        assertFalse(restored.toString().contains(flow.verifier))
    }
    @Test fun liveSseReturnsMatchingEventWithoutReadingUntilEof() {
        val prefix = "data: {\"jsonrpc\":\"2.0\",\"id\":8,\"result\":{}}\n\n" +
            "data: {\"jsonrpc\":\"2.0\",\"id\":9,\"result\":{\"ok\":true}}\n\n"
        val live = object : java.io.InputStream() {
            val bytes = prefix.toByteArray()
            var position = 0
            override fun read(): Int {
                check(position < bytes.size) { "Must stop at the matching SSE event, not wait for EOF." }
                return bytes[position++].toInt() and 0xff
            }
            override fun read(target: ByteArray, off: Int, len: Int): Int {
                target[off] = read().toByte()
                return 1
            }
        }.source().buffer()
        assertTrue(McpSseParser.readResponse(live,9).getJSONObject("result").getBoolean("ok"))
    }

    @Test fun exaLoginIsPinnedAndResourceBound() {
        val catalog = my.aksara.nativeapp.core.mcp.McpPublicCatalog
        val exa = requireNotNull(catalog.find("public-exa"))
        val login = "https://mcp.exa.ai/mcp?login"
        assertEquals("login", McpEndpointPolicy.validate(login,false).rawQuery)
        assertTrue(catalog.matchesEndpoint(exa,login,true))
        assertFalse(catalog.matchesEndpoint(exa,login,false))
        assertFalse(catalog.matchesEndpoint(exa,"https://example.com/mcp?login",true))
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate(login + "&api_key=secret",false)
        }
        val grant = McpServerRegistry.OAuthGrant("https://example.com/token","client","refresh",null,exa.endpoint)
        val row = McpServerRegistry.Registration("public-exa","Exa",login,"access",exa.allowedTools,1L,grant)
        assertEquals(row,McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(row))).single())
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(listOf(row.copy(oauth=grant.copy(resource="https://other.example/mcp"))))
        }
    }

    @Test fun oauthRefreshRotationAndEncryptedRegistryCodecRoundTrip() {
        val oauth = my.aksara.nativeapp.core.mcp.McpOAuth
        val grant = oauth.grantFrom(JSONObject("""{"refresh_token":"rotated","expires_in":3600}"""),
            "https://example.com/token","client","previous",1000L)
        assertEquals("rotated",grant.refreshToken)
        assertEquals(3601000L,grant.expiresAt)
        val retained = oauth.grantFrom(JSONObject(),"https://example.com/token","client","rotated",1000L)
        assertEquals("rotated",retained.refreshToken)
        val row = McpServerRegistry.Registration("oauth-test","Example","https://example.com/mcp",
            "access",setOf("lookup"),1L,grant)
        assertEquals(row,McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(row))).single())
        assertFalse(grant.toString().contains("rotated"))
    }

    @Test fun registrationRevisionSurvivesStorageAndRefreshButInvalidatesPriorApproval() {
        val grant = McpServerRegistry.OAuthGrant("https://example.com/token", "client", "refresh", 1000L)
        val original = McpServerRegistry.Registration("custom-test", "Example", "https://example.com/mcp",
            "access", setOf("lookup"), 1L, grant, "00000000-0000-4000-8000-000000000001")
        val replacement = original.copy(bearerToken = "different-account-token",
            authorizationRevision = "00000000-0000-4000-8000-000000000002")
        fun summary(row: McpServerRegistry.Registration) =
            my.aksara.nativeapp.core.mcp.McpIntegrationService.ServerSummary(
                row.id, row.name, row.endpoint, row.allowedTools, row.createdAt, row.authorizationRevision, row.bearerToken != null)
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(listOf(original.copy(id = "connector-test")))
        }
        assertEquals(original, McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(original))).single())
        assertEquals(summary(original), summary(original.copy(bearerToken = "refreshed", oauth = grant.copy(expiresAt = 2000L))))
        assertFalse(summary(original) == summary(replacement))
        val legacy = JSONArray(String(McpServerRegistryCodec.encode(listOf(original)), Charsets.UTF_8))
        legacy.getJSONObject(0).remove("authorizationRevision")
        assertEquals("", McpServerRegistryCodec.decode(legacy.toString().toByteArray()).single().authorizationRevision)
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(listOf(original.copy(authorizationRevision = "not-a-revision")))
        }
    }

    @Test fun onlyPinnedHuggingFaceProfileMayUseQuery() {
        assertEquals("bouquet=openai", McpEndpointPolicy.validate("https://huggingface.co/mcp?bouquet=openai",false).rawQuery)
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("https://huggingface.co/mcp?bouquet=openai&token=secret",false)
        }
    }

    @Test fun oauthPkceMatchesRfc7636AndDiscoveryUsesResourcePath() {
        val oauth = my.aksara.nativeapp.core.mcp.McpOAuth
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            oauth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
        assertTrue(oauth.verifier().matches(Regex("[A-Za-z0-9_-]{43}")))
        assertFalse(oauth.verifier() == oauth.verifier())
        assertEquals(listOf("https://example.com/.well-known/oauth-protected-resource/mcp",
            "https://example.com/.well-known/oauth-protected-resource"),
            oauth.wellKnown(java.net.URI("https://example.com/mcp"), "oauth-protected-resource"))
    }

    @Test fun schemaSupportsNonExecutableAnnotationsAndStillChecksValues() {
        val schema = JSONObject("""{"type":"object","properties":{"limit":{"type":"integer","default":5,"minimum":1}}}""")
        McpArgumentSchema.validateSchema(schema)
        McpArgumentSchema.validate(JSONObject().put("limit", 2),schema)
        assertThrows(IllegalArgumentException::class.java) { McpArgumentSchema.validate(JSONObject().put("limit",0),schema) }
    }

    @Test fun rejectsPrivateAndReservedDnsTargets() {
        listOf("10.1.2.3", "172.20.1.2", "192.168.1.1", "100.64.0.1", "169.254.1.1", "127.0.0.1")
            .forEach { assertFalse("$it must not be a remote MCP target",
                McpEndpointPolicy.isPublicAddress(InetAddress.getByName(it))) }
        assertFalse(McpEndpointPolicy.isPublicAddress(InetAddress.getByName("fd12::1")))
        assertFalse(McpEndpointPolicy.isPublicAddress(InetAddress.getByName("fe80::1")))
        assertFalse(McpEndpointPolicy.isPublicAddress(InetAddress.getByName("2001:db8::1")))
        assertFalse(McpEndpointPolicy.isPublicAddress(InetAddress.getByName("2002::1")))
        assertFalse(McpEndpointPolicy.isPublicAddress(InetAddress.getByName("::ffff:10.1.2.3")))
        assertTrue(McpEndpointPolicy.isPublicAddress(InetAddress.getByName("::ffff:8.8.8.8")))
        assertTrue(McpEndpointPolicy.isPublicAddress(InetAddress.getByName("8.8.8.8")))
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.dns(allowLocalDevelopment = false).lookup("10.0.0.9")
        }
    }

    @Test fun productionEndpointRequiresHttpsAndNoEmbeddedCredentials() {
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("http://example.com/mcp", allowLocalDevelopment = false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("https://user:pass@example.com/mcp", allowLocalDevelopment = false)
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpEndpointPolicy.validate("https://example.com/mcp?token=secret", allowLocalDevelopment = false)
        }
        assertEquals("https", McpEndpointPolicy.validate(
            "https://mcp.example.com/api", allowLocalDevelopment = false).scheme)
    }

    @Test fun sseParserJoinsDataLinesAndMatchesRequestId() {
        val body = "event: message\ndata: {\"jsonrpc\":\"2.0\",\ndata: \"id\":7,\"result\":{\"ok\":true}}\n\n"
        val parsed = McpSseParser.readResponse(Buffer().writeUtf8(body), 7)
        assertTrue(parsed.getJSONObject("result").getBoolean("ok"))
        assertThrows(IllegalArgumentException::class.java) {
            McpSseParser.readResponse(Buffer().writeUtf8(body), 8)
        }
    }

    @Test fun registryAccommodatesApprovedConnectorCatalogWithoutRemovingByteBound() {
        val rows = (1..McpServerRegistry.MAX_SERVERS).map { n ->
            McpServerRegistry.Registration("server-$n", "Server $n", "https://example.com/mcp",
                null, setOf("lookup"), n.toLong())
        }
        assertTrue(rows.size >= 21)
        assertEquals(rows, McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(rows)))
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(rows + rows.first().copy(id = "overflow"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(rows.map { it.copy(bearerToken = "x".repeat(4096),
                oauth = McpServerRegistry.OAuthGrant("https://example.com/token", "client",
                    "y".repeat(4096), null)) })
        }
    }

    @Test fun registryCodecRoundTripsOnlyBoundedHttpsRegistrations() {
        val row = McpServerRegistry.Registration(
            id = "server-1",
            name = "Research",
            endpoint = "https://mcp.example.com/api",
            bearerToken = "secret-token",
            allowedTools = setOf("search", "fetch"),
            createdAt = 1_800_000_000_000L
        )
        val decoded = McpServerRegistryCodec.decode(McpServerRegistryCodec.encode(listOf(row)))
        assertEquals(row, decoded.single())
        val invalid = row.copy(endpoint = "http://127.0.0.1:8080/mcp")
        assertThrows(IllegalArgumentException::class.java) {
            McpServerRegistryCodec.encode(listOf(invalid))
        }
    }

    @Test fun schemaRejectsUnsupportedValidationKeywordsAndInvalidArguments() {
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validateSchema(JSONObject()
                .put("type", "object")
                .put("properties", JSONObject().put("path", JSONObject()
                    .put("type", "string").put("pattern", ".*"))))
        }
        val schema = JSONObject().put("type", "object")
            .put("required", JSONArray().put("query"))
            .put("properties", JSONObject().put("query", JSONObject()
                .put("type", "string").put("minLength", 2)))
            .put("additionalProperties", false)
        McpArgumentSchema.validateSchema(schema)
        McpArgumentSchema.validate(JSONObject().put("query", "hello"), schema)
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validate(JSONObject().put("query", "x"), schema)
        }
        assertThrows(IllegalArgumentException::class.java) {
            McpArgumentSchema.validate(JSONObject().put("query", "hello").put("shell", "id"), schema)
        }
    }

    @Test fun rejectsRedirectsAndOversizedHttpBodies(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "https://attacker.example/mcp"))
            val redirectClient = StreamableMcpClient(
                endpoint = server.url("/mcp").toString(),
                bearerToken = null,
                allowedTools = emptySet(),
                client = OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build(),
                allowLocalDevelopment = true
            )
            try {
                assertThrows(my.aksara.nativeapp.core.mcp.McpHttpFailure::class.java) {
                    runBlocking { redirectClient.connectAndListTools() }
                }
            } finally {
                redirectClient.close()
            }

            server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                .setBody("x".repeat(1_000_001)))
            val oversizedClient = StreamableMcpClient(
                endpoint = server.url("/mcp").toString(),
                bearerToken = null,
                allowedTools = emptySet(),
                client = OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build(),
                allowLocalDevelopment = true
            )
            try {
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { oversizedClient.connectAndListTools() }
                }
            } finally {
                oversizedClient.close()
            }
        } finally {
            server.shutdown()
        }
    }

    @Test fun streamableHttpNegotiatesSseAndRequiresApprovalAndAllowlist(): Unit = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26","capabilities":{},"serverInfo":{"name":"fixture","version":"1"}}}"""))
            server.enqueue(MockResponse().setResponseCode(202))
            server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream")
                .setBody("""event: message
data: {"jsonrpc":"2.0",
data: "id":2,"result":{"tools":[{"name":"search","description":"Search","inputSchema":{"type":"object","properties":{"query":{"type":"string","minLength":2}},"required":["query"],"additionalProperties":false}}]}}

"""))
            server.enqueue(MockResponse().setHeader("Content-Type", "application/json")
                .setBody("""{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"ok"}],"isError":false}}"""))

            val client = StreamableMcpClient(
                endpoint = server.url("/mcp").toString(),
                bearerToken = null,
                allowedTools = setOf("search"),
                client = OkHttpClient.Builder().callTimeout(3, TimeUnit.SECONDS).build(),
                allowLocalDevelopment = true
            )
            try {
                assertEquals("search", client.connectAndListTools().single().name)
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { client.callTool("search", JSONObject().put("query", "hello"), userApproved = false) }
                }
                assertThrows(IllegalArgumentException::class.java) {
                    runBlocking { client.callTool("shell", JSONObject(), userApproved = true) }
                }
                val result = client.callTool("search", JSONObject().put("query", "hello"), userApproved = true)
                assertFalse(result.isError)
                assertEquals("ok", result.content.getJSONObject(0).getString("text"))
                val initialization = server.takeRequest(1, TimeUnit.SECONDS)!!
                assertEquals("2025-11-25", JSONObject(initialization.body.readUtf8()).getJSONObject("params").getString("protocolVersion"))
                repeat(3) {
                    assertEquals("2025-03-26", server.takeRequest(1, TimeUnit.SECONDS)!!.getHeader("MCP-Protocol-Version"))
                }
            } finally {
                client.close()
            }
        } finally {
            server.shutdown()
        }
    }
}
