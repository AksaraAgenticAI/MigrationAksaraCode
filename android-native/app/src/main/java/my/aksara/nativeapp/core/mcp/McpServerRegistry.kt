package my.aksara.nativeapp.core.mcp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** Encrypted owner-managed MCP endpoint registry. Tokens never enter plaintext preferences or logs. */
internal class McpServerRegistry(context: Context) {
    data class GoogleGrant(val subject:String,val email:String,val scopes:Set<String>) {
        override fun toString() = "GoogleGrant(<redacted>)"
    }
    data class OAuthGrant(val tokenEndpoint: String, val clientId: String, val refreshToken: String?, val expiresAt: Long?, val resource: String? = null, val google:GoogleGrant? = null) {
        override fun toString() = "OAuthGrant(<redacted>)"
    }

    data class Registration(
        val id: String,
        val name: String,
        val endpoint: String,
        val bearerToken: String?,
        val allowedTools: Set<String>,
        val createdAt: Long,
        val oauth: OAuthGrant? = null,
        // Opaque grant identity: rotate on re-registration, preserve on token refresh.
        val authorizationRevision: String = "",
        val approvedFingerprints: Map<String,String> = emptyMap()
    ) {
        override fun toString(): String =
            "Registration(id=$id, name=$name, endpoint=$endpoint, bearerToken=<redacted>, " +
                "allowedTools=$allowedTools, createdAt=$createdAt)"
    }

    private val lock = registryLock
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, "mcp-servers-v1.enc"))
    private val registryCipher = McpRegistryCipher(::key)
    private val pendingOAuth=AtomicFile(File(context.applicationContext.noBackupFilesDir,"mcp-oauth-pending-v1.enc"))

    private val googleConsent=AtomicFile(File(context.applicationContext.noBackupFilesDir,"mcp-google-consent-v1.enc"))
    private fun readGoogleConsent():GoogleConnectorAuthorization.PendingConsent? =
        if(googleConsent.baseFile.exists()||File(googleConsent.baseFile.path+".bak").exists())
            GoogleConnectorAuthorization.decodePending(registryCipher.decrypt(googleConsent.readFully())) else null
    fun saveGoogleConsent(row:GoogleConnectorAuthorization.PendingConsent)=synchronized(lock){
        val bytes=registryCipher.encrypt(GoogleConnectorAuthorization.encodePending(row))
        val stream=googleConsent.startWrite()
        try{stream.write(bytes);googleConsent.finishWrite(stream)}
        catch(e:Exception){googleConsent.failWrite(stream);throw e}
    }
    fun clearGoogleConsent()=synchronized(lock){googleConsent.delete()}
    fun discardGoogleConsent(ticket:String)=synchronized(lock){
        if(readGoogleConsent()?.ticket==ticket)googleConsent.delete()
    }
    fun consumeGoogleConsent(ticket:String,epoch:Long):GoogleConnectorAuthorization.Consent=synchronized(lock){
        val row=readGoogleConsent()?:error("No pending Google authorization.")
        require(GoogleConnectorAuthorization.pendingMatches(row,ticket,epoch,System.currentTimeMillis())){"Google authorization expired or changed."}
        googleConsent.delete()
        check(!googleConsent.baseFile.exists()&&!File(googleConsent.baseFile.path+".bak").exists())
        row.consent
    }
    private val githubDevice=AtomicFile(File(context.applicationContext.noBackupFilesDir,"mcp-github-device-v1.enc"))
    fun saveGitHubDevice(flow:McpOAuth.GitHubDeviceGrant)=synchronized(lock){
        val bytes=registryCipher.encrypt(McpOAuth.encodeGitHubDevice(flow))
        val stream=githubDevice.startWrite()
        try{stream.write(bytes);githubDevice.finishWrite(stream)}
        catch(e:Exception){githubDevice.failWrite(stream);throw e}
    }
    fun readGitHubDevice():McpOAuth.GitHubDeviceGrant?=synchronized(lock){
        if(!githubDevice.baseFile.exists()&&!File(githubDevice.baseFile.path+".bak").exists())return@synchronized null
        val data=registryCipher.decrypt(githubDevice.readFully())
        try{McpOAuth.decodeGitHubDevice(data,System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime())}
        catch(e:IllegalArgumentException){githubDevice.delete();null}
    }
    fun clearGitHubDevice()=synchronized(lock){githubDevice.delete()}
    fun discardGitHubDevice(deviceCode:String)=synchronized(lock){
        if(readGitHubDevice()?.deviceCode==deviceCode)githubDevice.delete()
    }
    fun savePendingOAuth(flow:McpOAuth.Pending)=synchronized(lock){
        val data=registryCipher.encrypt(McpOAuth.encodePending(flow))
        val stream=pendingOAuth.startWrite()
        try{stream.write(data);pendingOAuth.finishWrite(stream)}
        catch(e:Exception){pendingOAuth.failWrite(stream);throw e}
    }
    private fun readPendingOAuth():McpOAuth.Pending? =
        if(pendingOAuth.baseFile.exists()||File(pendingOAuth.baseFile.path+".bak").exists())
            McpOAuth.decodePending(registryCipher.decrypt(pendingOAuth.readFully())) else null
    fun clearPendingOAuth()=synchronized(lock){pendingOAuth.delete()}
    fun discardPendingOAuth(state:String)=synchronized(lock){
        if(readPendingOAuth()?.state==state)pendingOAuth.delete()
    }
    fun consumePendingOAuth(state:String,epoch:Long):McpOAuth.Pending=synchronized(lock){
        val flow=readPendingOAuth()?:error("No active OAuth request.")
        val now=System.currentTimeMillis()
        if(now>flow.deadline||flow.authorizationEpoch!=epoch){
            pendingOAuth.delete()
            error("OAuth authorization expired or revoked.")
        }
        require(McpOAuth.matchesPending(flow,state,epoch,now)){"OAuth state invalid."}
        // Consume before token exchange. A callback cannot submit the same code twice.
        pendingOAuth.delete()
        check(!pendingOAuth.baseFile.exists()&&!File(pendingOAuth.baseFile.path+".bak").exists())
        flow
    }

    fun list(): List<Registration> = synchronized(lock) {
        if (!exists()) emptyList() else McpServerRegistryCodec.decode(decrypt(file.readFully()))
    }

    fun register(
        id: String? = null,
        name: String,
        endpoint: String,
        bearerToken: String? = null,
        allowedTools: Set<String>,
        oauth: OAuthGrant? = null
    ): Registration = synchronized(lock) {
        val uri = McpEndpointPolicy.validate(endpoint, allowLocalDevelopment = false)
        require(uri.scheme == "https") { "Registered MCP servers must use HTTPS." }
        val normalizedName = name.trim()
        require(normalizedName.length in 1..64)
        require(bearerToken == null || bearerToken.length in 1..4096)
        require(allowedTools.all { it.matches(Regex("[A-Za-z0-9_.-]{1,96}")) })
        val current = list().toMutableList()
        val stableId = id ?: UUID.randomUUID().toString()
        require(stableId.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        val previous = current.firstOrNull { it.id == stableId }
        previous?.oauth?.google?.let { require(oauth?.google?.subject == it.subject) { "Disconnect Google Workspace before switching accounts." } }
        val row = Registration(stableId, normalizedName, uri.toASCIIString(), bearerToken,
            allowedTools.toSet(), previous?.createdAt ?: System.currentTimeMillis(), oauth,
            UUID.randomUUID().toString())
        if (previous == null) require(current.size < MAX_SERVERS) { "MCP server limit reached." }
        current.removeAll { it.id == stableId }
        current += row
        persist(current)
        row
    }

    fun replaceIfCurrent(expected: Registration, replacement: Registration): Boolean = synchronized(lock) {
        require(expected.id == replacement.id && expected.endpoint == replacement.endpoint)
        val rows = list().toMutableList()
        val index = rows.indexOf(expected)
        if (index < 0) return@synchronized false
        rows[index] = replacement
        persist(rows)
        true
    }

    fun remove(id: String): Boolean = removeMany(setOf(id))

    fun removeMany(ids:Set<String>): Boolean = synchronized(lock) {
        val current = list().toMutableList()
        val removed = current.removeAll { it.id in ids }
        if (removed) persist(current)
        removed
    }

    fun createClient(id: String): StreamableMcpClient? = list().firstOrNull { it.id == id }?.let {
        StreamableMcpClient(it.endpoint, it.bearerToken, it.allowedTools, approvedFingerprints=it.approvedFingerprints)
    }

    private fun exists() = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()

    private fun persist(rows: List<Registration>) {
        val encrypted = encrypt(McpServerRegistryCodec.encode(rows))
        val stream = file.startWrite()
        try {
            stream.write(encrypted)
            file.finishWrite(stream)
        } catch (failure: Exception) {
            file.failWrite(stream)
            throw failure
        }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(KEY_ALIAS, null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build())
            }.generateKey()
    }

    private fun encrypt(plain: ByteArray): ByteArray = registryCipher.encrypt(plain)

    private fun decrypt(payload: ByteArray): ByteArray = registryCipher.decrypt(payload)

    companion object {
        private val registryLock = Any()
        private const val KEY_ALIAS = "aksara.mcp-registry.v1"
        // 8 existing public presets + 13 approved connectors + room for custom endpoints.
        internal const val MAX_SERVERS = 32
    }
}

/** Pure codec kept separate so registry schema and secret bounds are JVM-testable. */
internal object McpServerRegistryCodec {
    fun encode(rows: List<McpServerRegistry.Registration>): ByteArray {
        require(rows.size <= McpServerRegistry.MAX_SERVERS && rows.map { it.id }.distinct().size == rows.size)
        require(rows.mapNotNull { it.oauth?.google?.subject }.distinct().size <= 1) { "Google Workspace account mismatch." }
        val array = JSONArray()
        rows.forEach { row ->
            validate(row)
            array.put(JSONObject()
                .put("id", row.id).put("name", row.name).put("endpoint", row.endpoint)
                .put("token", row.bearerToken ?: JSONObject.NULL)
                .put("tools", JSONArray(row.allowedTools.sorted()))
                .put("createdAt", row.createdAt)
                .put("authorizationRevision", row.authorizationRevision)
                .put("approvedFingerprints", JSONObject().apply{row.approvedFingerprints.toSortedMap().forEach{(name,digest)->put(name,digest)}})
                .put("oauth", row.oauth?.let { grant -> JSONObject().put("tokenEndpoint", grant.tokenEndpoint)
                    .put("clientId", grant.clientId).put("refreshToken", grant.refreshToken ?: JSONObject.NULL)
                    .put("expiresAt", grant.expiresAt ?: JSONObject.NULL).put("resource", grant.resource ?: JSONObject.NULL)
                    .put("google",grant.google?.let { g -> JSONObject().put("subject",g.subject).put("email",g.email)
                        .put("scopes",JSONArray(g.scopes.sorted())) } ?: JSONObject.NULL) } ?: JSONObject.NULL))
        }
        val bytes = array.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= 256 * 1024)
        return bytes
    }

    fun decode(bytes: ByteArray): List<McpServerRegistry.Registration> {
        require(bytes.size in 2..256 * 1024)
        val array = JSONArray(String(bytes, Charsets.UTF_8))
        require(array.length() <= McpServerRegistry.MAX_SERVERS)
        val rows = (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            val tools = row.getJSONArray("tools")
            McpServerRegistry.Registration(
                id = row.getString("id"),
                name = row.getString("name"),
                endpoint = row.getString("endpoint"),
                bearerToken = row.optString("token").takeIf { !row.isNull("token") && it != "null" },
                allowedTools = (0 until tools.length()).map { tools.getString(it) }.toSet(),
                createdAt = row.getLong("createdAt"),
                oauth = row.optJSONObject("oauth")?.let { grant -> McpServerRegistry.OAuthGrant(
                    grant.getString("tokenEndpoint"), grant.getString("clientId"),
                    grant.optString("refreshToken").takeIf { !grant.isNull("refreshToken") },
                    grant.optLong("expiresAt").takeIf { !grant.isNull("expiresAt") },
                    grant.optString("resource").takeIf { !grant.isNull("resource") },
                    grant.optJSONObject("google")?.let { g ->
                        val scopes=g.getJSONArray("scopes");require(scopes.length() in 1..20)
                        McpServerRegistry.GoogleGrant(g.getString("subject"),g.getString("email"),
                            (0 until scopes.length()).map{scopes.getString(it)}.toSet())
                    }) },
                authorizationRevision = row.optString("authorizationRevision", ""),
                approvedFingerprints = row.optJSONObject("approvedFingerprints")?.let{digests->
                    digests.keys().asSequence().associateWith{digests.getString(it)}
                }.orEmpty()
            ).also(::validate)
        }
        require(rows.map { it.id }.distinct().size == rows.size)
        require(rows.mapNotNull { it.oauth?.google?.subject }.distinct().size <= 1) { "Google Workspace account mismatch." }
        return rows
    }

    private fun validate(row: McpServerRegistry.Registration) {
        require(row.id.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        require(row.name.length in 1..64)
        require(row.endpoint.length in 1..2048)
        val uri = McpEndpointPolicy.validate(row.endpoint, allowLocalDevelopment = false)
        require(uri.scheme == "https")
        require(row.bearerToken == null || row.bearerToken.length in 1..4096)
        require(row.allowedTools.all { it.matches(Regex("[A-Za-z0-9_.-]{1,96}")) })
        row.oauth?.let { grant ->
            require(row.bearerToken != null)
            McpEndpointPolicy.validate(grant.tokenEndpoint, false)
            require(grant.clientId.length in 1..1024)
            require(grant.refreshToken == null || grant.refreshToken.length in 1..4096)
            require(grant.expiresAt == null || grant.expiresAt >= 0L)
            grant.google?.let { g ->
                require(McpConnectorCatalog.find(row.id)?.authorization == McpConnectorCatalog.Authorization.GOOGLE_WORKSPACE_CLIENT)
                require(grant.tokenEndpoint=="https://oauth2.googleapis.com/token"&&grant.refreshToken==null&&grant.resource==row.endpoint)
                require(g.subject.length in 1..128&&g.subject.all{it.isLetterOrDigit()||it in "-_"})
                require(g.email.length in 3..320&&g.email.contains("@")&&g.email.none{it.isWhitespace()||it.isISOControl()})
                require(GoogleConnectorAuthorization.validScopes(row.id,g.scopes))
            }
            grant.resource?.let { resource ->
                McpEndpointPolicy.validate(resource, false)
                require(resource == row.endpoint || (row.endpoint == "https://mcp.exa.ai/mcp?login" && resource == "https://mcp.exa.ai/mcp"))
            }
        }
        if (McpConnectorCatalog.isReserved(row.id)) {
            McpConnectorCatalog.requireRegistration(row.id, row.name, row.endpoint, row.bearerToken != null,
                row.oauth != null, row.allowedTools)
        }
        require(row.approvedFingerprints.keys.all{it in row.allowedTools}&&row.approvedFingerprints.values.all{it.matches(Regex("[a-f0-9]{64}"))})
        require(row.createdAt > 0)
        require(row.authorizationRevision.isEmpty() ||
            row.authorizationRevision.matches(Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")))
    }
}
