package my.aksara.nativeapp.core.mcp

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import java.util.Base64

/** Public-client OAuth authorization code flow. No client secret, embedded WebView or
 * silent credential forwarding. Pending authorization is encrypted, durable and single-use.
 * Providers requiring pre-registration can use an explicit public client ID. */
internal object McpOAuth {
    const val REDIRECT = "my.aksara.nativeapp.mcp:/oauth/callback"
    private val random = SecureRandom()
    private val http = OkHttpClient.Builder()
        .dns(McpEndpointPolicy.dns(false)).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).callTimeout(15, TimeUnit.SECONDS).build()
    internal data class Pending(val name: String, val resource: String, val issuer: String,
        val tokenEndpoint: String, val clientId: String, val verifier: String,
        val state: String, val allowedTools: Set<String>, val deadline: Long, val catalogId: String?, val connectionEndpoint: String, val authorizationEpoch: Long) {
        override fun toString() = "PendingOAuth(<redacted>)"
    }
    internal fun encodePending(flow:Pending):ByteArray = JSONObject()
        .put("name",flow.name).put("resource",flow.resource).put("issuer",flow.issuer)
        .put("tokenEndpoint",flow.tokenEndpoint).put("clientId",flow.clientId)
        .put("verifier",flow.verifier).put("state",flow.state).put("tools",JSONArray(flow.allowedTools.sorted()))
        .put("deadline",flow.deadline).put("catalogId",flow.catalogId?:JSONObject.NULL)
        .put("connectionEndpoint",flow.connectionEndpoint).put("epoch",flow.authorizationEpoch)
        .toString().toByteArray(Charsets.UTF_8)
    internal fun decodePending(bytes:ByteArray):Pending {
        val j=JSONObject(String(bytes,Charsets.UTF_8))
        val tools=j.getJSONArray("tools")
        val flow=Pending(j.getString("name"),j.getString("resource"),j.getString("issuer"),j.getString("tokenEndpoint"),
            j.getString("clientId"),j.getString("verifier"),j.getString("state"),
            (0 until tools.length()).map{tools.getString(it)}.toSet(),j.getLong("deadline"),
            j.optString("catalogId").takeUnless{j.isNull("catalogId")},j.getString("connectionEndpoint"),j.getLong("epoch"))
        require(flow.state.matches(Regex("[A-Za-z0-9_-]{43}"))&&flow.verifier.matches(Regex("[A-Za-z0-9_-]{43}")))
        require(flow.name.length in 1..64&&flow.clientId.length in 1..1024&&flow.authorizationEpoch>=0)
        listOf(flow.resource,flow.issuer,flow.tokenEndpoint,flow.connectionEndpoint).forEach{validate(it)}
        require(flow.allowedTools.all{it.matches(Regex("[A-Za-z0-9_.-]{1,96}"))})
        return flow
    }
    internal fun matchesPending(flow:Pending,state:String,epoch:Long,now:Long):Boolean =
        flow.authorizationEpoch==epoch&&now<=flow.deadline&&
            MessageDigest.isEqual(flow.state.toByteArray(Charsets.UTF_8),state.toByteArray(Charsets.UTF_8))
    fun cancelPending(context:Context) {
        McpServerRegistry(context).clearPendingOAuth()
        McpServerRegistry(context).clearGitHubDevice()
        McpServerRegistry(context).clearGoogleConsent()
    }

    internal fun verifier(): String = randomText(32)
    internal fun challenge(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII)))
    private fun randomText(bytes: Int): String = ByteArray(bytes).also(random::nextBytes)
        .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }

    internal fun wellKnown(uri: URI, name: String): List<String> {
        val origin = "${uri.scheme}://${uri.rawAuthority}"
        val path = uri.rawPath.orEmpty().trimEnd('/')
        return listOf(origin + "/.well-known/" + name + path, origin + "/.well-known/" + name).distinct()
    }

    private fun validate(url: String): URI = McpEndpointPolicy.validate(url, false)
    private fun document(request: Request): JSONObject? {
        validate(request.url.toString())
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val source = response.body?.source() ?: return@use null
            if (source.request(262145L)) error("OAuth metadata too large.")
            JSONObject(source.readUtf8())
        }
    }
    private fun get(url: String): JSONObject? = document(Request.Builder().url(validate(url).toASCIIString())
        .header("Accept", "application/json").build())
    private fun metadata(urls: List<String>): JSONObject = urls.firstNotNullOfOrNull { url ->
        get(url)
    } ?: error("OAuth discovery unavailable.")

    /** Reuse the existing public-client PKCE flow for compatible official connectors.
     * Registered GitHub and Google Workspace authorization require their own documented
     * client configuration before being admitted; never guess credentials or scopes.
     * The caller must supply an explicitly reviewed tool allowlist.
     */
    suspend fun beginConnector(context: Context, id: String, allowedTools: Set<String> = emptySet(), publicClientId: String = "") {
        val entry = requireNotNull(McpConnectorCatalog.find(id))
        require(entry.authorization == McpConnectorCatalog.Authorization.DISCOVERED_PUBLIC_CLIENT) {
            "This connector requires its registered service-specific OAuth configuration."
        }
        begin(context, entry.name, entry.endpoint, allowedTools, publicClientId, entry.id)
    }

    suspend fun begin(context: Context, name: String, endpoint: String, allowedTools: Set<String>,
                      suppliedClientId: String = "", catalogId: String? = null) {
        val epoch = McpIntegrationService.get(context).authorizationEpoch()
        val launchUri = withContext(Dispatchers.IO) {
            val requestedEndpoint = validate(endpoint).toASCIIString()
            val connectionEndpoint = if (catalogId == "public-exa") "https://mcp.exa.ai/mcp?login" else requestedEndpoint
            if (catalogId != null) {
                if (McpConnectorCatalog.isReserved(catalogId)) {
                    val entry = requireNotNull(McpConnectorCatalog.find(catalogId))
                    require(entry.authorization == McpConnectorCatalog.Authorization.DISCOVERED_PUBLIC_CLIENT)
                    require(entry.name == name && entry.endpoint == requestedEndpoint)
                } else {
                    val entry = requireNotNull(McpPublicCatalog.find(catalogId))
                    require(entry.name == name && entry.endpoint == requestedEndpoint && entry.allowedTools == allowedTools)
                }
            }
            require(name.trim().length in 1..64 && (allowedTools.isNotEmpty() || catalogId?.let(McpConnectorCatalog::isReserved) == true))
            require(allowedTools.all { it.matches(Regex("[A-Za-z0-9_.-]{1,96}")) })
            val resourceMetadata = metadata(wellKnown(validate(connectionEndpoint), "oauth-protected-resource"))
            val resource = validate(resourceMetadata.getString("resource")).toASCIIString()
            require(resource == connectionEndpoint || (catalogId == "public-exa" && resource == requestedEndpoint)) { "OAuth resource mismatch." }
            val issuer = validate(resourceMetadata.getJSONArray("authorization_servers").getString(0)).toASCIIString()
            val server = metadata(wellKnown(validate(issuer), "oauth-authorization-server"))
            require(server.getString("issuer") == issuer) { "OAuth issuer mismatch." }
            val methods = server.optJSONArray("code_challenge_methods_supported") ?: JSONArray()
            require((0 until methods.length()).any { methods.optString(it) == "S256" }) { "OAuth PKCE S256 is required." }
            val authUrl = validate(server.getString("authorization_endpoint")).toASCIIString()
            val tokenUrl = validate(server.getString("token_endpoint")).toASCIIString()
            val clientId = suppliedClientId.trim().ifBlank {
                val registrationUrl = validate(server.getString("registration_endpoint")).toASCIIString()
                val body = JSONObject().put("client_name", "Aksara Android")
                    .put("redirect_uris", JSONArray().put(REDIRECT))
                    .put("grant_types", JSONArray().put("authorization_code").put("refresh_token"))
                    .put("response_types", JSONArray().put("code"))
                    .put("token_endpoint_auth_method", "none")
                val registered = document(Request.Builder().url(registrationUrl)
                    .post(body.toString().toRequestBody("application/json".toMediaType())).build())
                    ?: error("OAuth public client registration failed.")
                require(registered.optString("client_secret").isBlank()) { "Confidential OAuth clients are not supported." }
                registered.getString("client_id")
            }
            require(clientId.length in 1..1024)
            val verifier = verifier()
            val state = randomText(32)
            // Scope selection is left to the server's authorization/consent screen; do not request all advertised scopes.
            val uri = Uri.parse(authUrl).buildUpon()
                .appendQueryParameter("response_type", "code").appendQueryParameter("client_id", clientId)
                .appendQueryParameter("redirect_uri", REDIRECT).appendQueryParameter("resource", resource)
                .appendQueryParameter("code_challenge", challenge(verifier)).appendQueryParameter("code_challenge_method", "S256")
                .appendQueryParameter("state", state).build()
            McpIntegrationService.get(context).withAuthorizationEpoch(epoch){
                McpServerRegistry(context).savePendingOAuth(Pending(name.trim(), resource, issuer, tokenUrl, clientId, verifier, state,
                    allowedTools.toSet(), System.currentTimeMillis() + 300000L, catalogId, connectionEndpoint, epoch))
            }
            uri
        }
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, launchUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            val state=launchUri.getQueryParameter("state")
            if(state!=null)McpServerRegistry(context).discardPendingOAuth(state)
            throw e
        }
    }

    suspend fun finish(context: Context, callback: Uri): String = withContext(Dispatchers.IO) {
        require(callback.isHierarchical && callback.scheme == "my.aksara.nativeapp.mcp" && callback.authority == null &&
            callback.path == "/oauth/callback" && callback.fragment == null) { "Invalid OAuth callback." }
        val state = callback.getQueryParameters("state").singleOrNull() ?: error("OAuth state missing.")
        val service=McpIntegrationService.get(context)
        val epoch=service.authorizationEpoch()
        // Serialize epoch validation and single-use consumption with revocation.
        // A stale callback must not delete a new transaction after revocation.
        val flow=service.withAuthorizationEpoch(epoch){McpServerRegistry(context).consumePendingOAuth(state,epoch)}
        check(service.authorizationEpoch()==flow.authorizationEpoch){"OAuth authorization was revoked."}
        require(callback.getQueryParameter("error") == null) { "OAuth authorization denied." }
        val returnedIssuer = callback.getQueryParameters("iss")
        require(returnedIssuer.isEmpty() || returnedIssuer.singleOrNull() == flow.issuer) { "OAuth issuer mismatch." }
        val code = callback.getQueryParameters("code").singleOrNull() ?: error("OAuth code missing.")
        require(code.length in 1..4096)
        val form = FormBody.Builder().add("grant_type", "authorization_code")
            .add("client_id", flow.clientId).add("code", code).add("code_verifier", flow.verifier)
            .add("redirect_uri", REDIRECT).add("resource", flow.resource).build()
        val token = document(Request.Builder().url(flow.tokenEndpoint).post(form).build())
            ?: error("OAuth token exchange failed.")
        require(token.optString("token_type").equals("Bearer", true)) { "Unsupported OAuth token type." }
        val access = token.getString("access_token")
        require(access.length in 1..4096 && access.none { it.isISOControl() || it.isWhitespace() })
        val grant = grantFrom(token, flow.tokenEndpoint, flow.clientId, null).copy(resource = flow.resource)
        val service = McpIntegrationService.get(context)
        val existing = service.registrations().firstOrNull { it.endpoint == flow.resource && it.name == flow.name && !McpPublicCatalog.isReserved(it.id) && !McpConnectorCatalog.isReserved(it.id) }
        val registration = service.registerServer(id = flow.catalogId ?: existing?.id, name = flow.name, endpoint = flow.connectionEndpoint,
            bearerToken = access, allowedTools = flow.allowedTools, oauth = grant, expectedAuthorizationEpoch = flow.authorizationEpoch)
        if (McpConnectorCatalog.isReserved(registration.id) && registration.allowedTools.isEmpty())
            return@withContext "OAuth authorized. Review connector tools before connecting."
        try {
            service.connectServer(registration.id)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { return@withContext "OAuth authorized. MCP connection requires verification." }
        "OAuth connected"
    }

    private const val GITHUB_TOKEN_ENDPOINT = "https://github.com/login/oauth/access_token"
    internal class GitHubDeviceGrant internal constructor(
        val userCode: String, internal val deviceCode: String, internal val clientId: String,
        internal val deadline: Long, internal val intervalSeconds: Long, internal val epoch: Long,
        internal val expiresAt:Long
    ) { override fun toString() = "GitHubDeviceGrant(<redacted>)" }
    private val githubPolling=Mutex()
    internal fun encodeGitHubDevice(flow:GitHubDeviceGrant):ByteArray=JSONObject()
        .put("userCode",flow.userCode).put("deviceCode",flow.deviceCode).put("clientId",flow.clientId)
        .put("expiresAt",flow.expiresAt).put("interval",flow.intervalSeconds).put("epoch",flow.epoch)
        .toString().toByteArray(Charsets.UTF_8)
    internal fun decodeGitHubDevice(bytes:ByteArray,now:Long,elapsed:Long):GitHubDeviceGrant {
        val row=JSONObject(String(bytes,Charsets.UTF_8))
        val expires=row.getLong("expiresAt")
        val remaining=expires-now
        require(remaining in 1..1_800_000L)
        val code=row.getString("userCode")
        val device=row.getString("deviceCode")
        val client=row.getString("clientId")
        val interval=row.getLong("interval")
        val epoch=row.getLong("epoch")
        require(code.matches(Regex("[A-Za-z0-9-]{4,24}"))&&device.length in 1..4096&&
            client.matches(Regex("[A-Za-z0-9_-]{1,128}"))&&interval in 1..300&&epoch>=0)
        return GitHubDeviceGrant(code,device,client,elapsed+remaining,interval,epoch,expires)
    }
    suspend fun resumeGitHubDevice(context:Context):GitHubDeviceGrant?=withContext(Dispatchers.IO){
        val registry=McpServerRegistry(context)
        val flow=registry.readGitHubDevice()?:return@withContext null
        if(flow.epoch!=McpIntegrationService.get(context).authorizationEpoch()||
            flow.clientId!=my.aksara.nativeapp.BuildConfig.GITHUB_MCP_CLIENT_ID.trim()){
            registry.discardGitHubDevice(flow.deviceCode);null
        }else flow
    }
    suspend fun cancelGitHubDevice(context:Context,flow:GitHubDeviceGrant)=withContext(Dispatchers.IO){
        val service=McpIntegrationService.get(context)
        // Revoked transactions are already invalid; cancellation is idempotent.
        if(service.authorizationEpoch()==flow.epoch){
            try{service.withAuthorizationEpoch(flow.epoch){McpServerRegistry(context).discardGitHubDevice(flow.deviceCode)}}
            catch(e:IllegalStateException){if(service.authorizationEpoch()==flow.epoch)throw e}
        }
    }

    private fun githubPost(url: String, form: FormBody): JSONObject =
        document(Request.Builder().url(url).header("Accept", "application/json").post(form).build())
            ?: error("GitHub OAuth request failed.")

    /** Registered GitHub App device flow. No APK secret, no third-party app identity. */
    suspend fun beginGitHubDevice(context: Context): GitHubDeviceGrant = withContext(Dispatchers.IO) {
        val clientId = my.aksara.nativeapp.BuildConfig.GITHUB_MCP_CLIENT_ID.trim()
        require(clientId.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "Configure the registered GitHub App client ID." }
        val epoch = McpIntegrationService.get(context).authorizationEpoch()
        val response = githubPost("https://github.com/login/device/code", FormBody.Builder()
            .add("client_id", clientId).build())
        require(response.getString("verification_uri") == "https://github.com/login/device")
        val userCode = response.getString("user_code")
        val deviceCode = response.getString("device_code")
        val seconds = response.getLong("expires_in")
        val interval = response.getLong("interval")
        require(userCode.matches(Regex("[A-Za-z0-9-]{4,24}")) && deviceCode.length in 1..4096)
        require(seconds in 1..1800 && interval in 1..60)
        GitHubDeviceGrant(userCode,deviceCode,clientId,android.os.SystemClock.elapsedRealtime()+seconds*1000L,
            interval,epoch,System.currentTimeMillis()+seconds*1000L).also{flow->
            McpIntegrationService.get(context).withAuthorizationEpoch(epoch){McpServerRegistry(context).saveGitHubDevice(flow)}
        }
    }

    suspend fun finishGitHubDevice(context: Context, flow: GitHubDeviceGrant):Unit = githubPolling.withLock { withContext(Dispatchers.IO) {
        val service = McpIntegrationService.get(context)
        val registry=McpServerRegistry(context)
        fun current()=registry.readGitHubDevice()?.deviceCode==flow.deviceCode&&service.authorizationEpoch()==flow.epoch
        var interval = flow.intervalSeconds
        while (android.os.SystemClock.elapsedRealtime() < flow.deadline&&System.currentTimeMillis()<flow.expiresAt) {
            delay(interval * 1000L)
            currentCoroutineContext().ensureActive()
            check(android.os.SystemClock.elapsedRealtime()<flow.deadline&&System.currentTimeMillis()<flow.expiresAt&&current()) { "GitHub authorization expired or cancelled." }
            val response = githubPost(GITHUB_TOKEN_ENDPOINT, FormBody.Builder().add("client_id", flow.clientId)
                .add("device_code", flow.deviceCode).add("grant_type", "urn:ietf:params:oauth:grant-type:device_code").build())
            when (response.optString("error")) {
                "authorization_pending" -> continue
                "slow_down" -> {
                    interval=maxOf(interval+5,response.optLong("interval",interval+5));require(interval<=300)
                    service.withAuthorizationEpoch(flow.epoch){
                        check(current())
                        registry.saveGitHubDevice(GitHubDeviceGrant(flow.userCode,flow.deviceCode,flow.clientId,flow.deadline,interval,flow.epoch,flow.expiresAt))
                    }
                    continue
                }
                "" -> Unit
                else -> {registry.discardGitHubDevice(flow.deviceCode);error("GitHub device authorization denied or expired.")}
            }
            require(response.optString("token_type").equals("Bearer", true))
            val access = response.getString("access_token")
            require(access.length in 1..4096 && access.none { it.isISOControl() || it.isWhitespace() })
            currentCoroutineContext().ensureActive()
            val entry = requireNotNull(McpConnectorCatalog.find("connector-github"))
            val grant = grantFrom(response, GITHUB_TOKEN_ENDPOINT, flow.clientId, null).copy(resource = entry.endpoint)
            service.withAuthorizationEpoch(flow.epoch){
                check(current()){"GitHub authorization was cancelled."}
                registry.discardGitHubDevice(flow.deviceCode)
                service.registerServer(entry.id, entry.name, entry.endpoint, access, emptySet(), grant, flow.epoch)
            }
            return@withContext
        }
        registry.discardGitHubDevice(flow.deviceCode)
        error("GitHub device authorization expired.")
    } }

    internal fun grantFrom(token: JSONObject, tokenEndpoint: String, clientId: String,
                           previousRefresh: String?, now: Long = System.currentTimeMillis()): McpServerRegistry.OAuthGrant {
        val refresh = token.optString("refresh_token").takeIf { it.isNotBlank() && it != "null" } ?: previousRefresh
        require(refresh == null || refresh.length in 1..4096)
        val expires = if (token.has("expires_in") && !token.isNull("expires_in")) {
            val seconds = token.getLong("expires_in")
            require(seconds in 0..31536000)
            now + seconds * 1000L
        } else null
        return McpServerRegistry.OAuthGrant(tokenEndpoint, clientId, refresh, expires)
    }

    internal suspend fun refresh(row: McpServerRegistry.Registration): McpServerRegistry.Registration =
        withContext(Dispatchers.IO) {
            val grant = requireNotNull(row.oauth)
            val refresh = grant.refreshToken ?: error("OAuth session expired. Authorize again.")
            val githubDevice = row.id == "connector-github" && grant.tokenEndpoint == GITHUB_TOKEN_ENDPOINT
            val form = FormBody.Builder().add("grant_type", "refresh_token")
                .add("client_id", grant.clientId).add("refresh_token", refresh)
                .apply { if (!githubDevice) add("resource", grant.resource ?: row.endpoint) }.build()
            val response = document(Request.Builder().url(grant.tokenEndpoint).header("Accept", "application/json").post(form).build())
                ?: error("OAuth refresh failed. Authorize again.")
            require(response.optString("token_type").equals("Bearer", true))
            val access = response.getString("access_token")
            require(access.length in 1..4096 && access.none { it.isISOControl() || it.isWhitespace() })
            row.copy(bearerToken = access, oauth = grantFrom(response, grant.tokenEndpoint, grant.clientId, refresh).copy(resource = grant.resource))
        }
}
