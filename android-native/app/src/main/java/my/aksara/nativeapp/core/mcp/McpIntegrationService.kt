package my.aksara.nativeapp.core.mcp

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap

/**
 * App-facing MCP integration boundary: encrypted registration, explicit connection/discovery,
 * and approved tool calls. It deliberately exposes no shell/task runner or autonomous execution.
 */
internal class McpIntegrationService(context: Context) : Closeable {
    data class ServerSummary(
        val id: String,
        val name: String,
        val endpoint: String,
        val allowedTools: Set<String>,
        val createdAt: Long,
        val authorizationRevision: String = "",
        val authenticated: Boolean = false
    )

    private val appContext=context.applicationContext
    private val registry = McpServerRegistry(appContext)
    private val clients = ConcurrentHashMap<String, StreamableMcpClient>()
    private val connectionMutex = Mutex()
    private val lifecycleLock = Any()
    private val connecting = mutableMapOf<String, StreamableMcpClient>()
    private var closed = false
    private val authorizationState=appContext.getSharedPreferences("mcp-authorization-epoch",Context.MODE_PRIVATE)
    private var authorizationEpoch = authorizationState.getLong("epoch",0L)
    fun authorizationEpoch(): Long = synchronized(lifecycleLock) { authorizationEpoch }
    internal fun <T> withAuthorizationEpoch(expected:Long,action:()->T):T=synchronized(lifecycleLock){
        check(!closed&&expected==authorizationEpoch){"MCP authorization was revoked."}
        action()
    }
    private fun revokePendingAuthorization(){
        val next=Math.addExact(authorizationEpoch,1L)
        check(authorizationState.edit().putLong("epoch",next).commit()){"Could not persist authorization revocation."}
        authorizationEpoch=next
        McpOAuth.cancelPending(appContext)
    }
    private val discovered = mutableMapOf<String, List<StreamableMcpClient.Tool>>()
    private val connectorReviews = mutableMapOf<String, Pair<ServerSummary, Map<String,String>>>()
    private val discoveryReports=mutableMapOf<String,StreamableMcpClient.DiscoveryReport>()
    fun discoveryReport(id:String)=synchronized(lifecycleLock){discoveryReports[id]}

    companion object {
        @Volatile private var shared: McpIntegrationService? = null
        fun get(context: Context): McpIntegrationService = shared ?: synchronized(this) {
            shared ?: McpIntegrationService(context.applicationContext).also { shared = it }
        }
    }

    fun connectedTools(id: String): List<StreamableMcpClient.Tool> = synchronized(lifecycleLock) {
        discovered[id].orEmpty()
    }

    fun isConnected(id: String): Boolean = synchronized(lifecycleLock) { clients.containsKey(id) }

    suspend fun enablePublic(id: String): List<StreamableMcpClient.Tool> {
        val entry = McpPublicCatalog.find(id) ?: error("Unknown public MCP server.")
        val existing = registrations().firstOrNull { it.id == id }
        if (existing == null) registerServer(id, entry.name, entry.endpoint, null, entry.allowedTools)
        else require(McpPublicCatalog.matchesEndpoint(entry, existing.endpoint, true) && existing.allowedTools == entry.allowedTools) {
            "Public MCP registration does not match the pinned catalog. Disconnect and reconnect."
        }
        try {
            return connectServer(id)
        } catch (failure: Throwable) {
            if (existing == null) removeServer(id)
            throw failure
        }
    }

    fun googleAccount():McpServerRegistry.GoogleGrant?=synchronized(lifecycleLock){registry.list().firstNotNullOfOrNull{it.oauth?.google}}

    fun disconnectGoogleWorkspace()=synchronized(lifecycleLock){
        check(!closed)
        revokePendingAuthorization()
        val ids=McpConnectorCatalog.googleEntries.map{it.id}.toSet()
        ids.forEach(::disconnect)
        registry.removeMany(ids)
    }

    fun registrations(): List<ServerSummary> = registry.list().map {
        ServerSummary(it.id, it.name, it.endpoint, it.allowedTools, it.createdAt, it.authorizationRevision, it.bearerToken != null)
    }

    fun registerServer(
        id: String? = null,
        name: String,
        endpoint: String,
        bearerToken: String? = null,
        allowedTools: Set<String>,
        oauth: McpServerRegistry.OAuthGrant? = null,
        expectedAuthorizationEpoch: Long? = null
    ): ServerSummary = synchronized(lifecycleLock) {
        check(!closed)
        require(expectedAuthorizationEpoch == null || expectedAuthorizationEpoch == authorizationEpoch) { "MCP authorization was revoked." }
        if (id != null && McpConnectorCatalog.isReserved(id)) {
            McpConnectorCatalog.requireRegistration(id, name, endpoint, bearerToken != null, oauth != null, allowedTools)
        }
        if (id != null && McpPublicCatalog.isReserved(id)) {
            val entry = requireNotNull(McpPublicCatalog.find(id))
            require(name == entry.name && McpPublicCatalog.matchesEndpoint(entry, endpoint, oauth != null) && ((bearerToken == null && oauth == null) || (bearerToken != null && oauth != null)) && allowedTools == entry.allowedTools) {
                "Public MCP registration must use the pinned catalog."
            }
        }
        val row = registry.register(id, name, endpoint, bearerToken, allowedTools, oauth)
        id?.let(::disconnect)
        ServerSummary(row.id, row.name, row.endpoint, row.allowedTools, row.createdAt, row.authorizationRevision, row.bearerToken != null)
    }

    private fun expired(row: McpServerRegistry.Registration): Boolean =
        row.oauth?.expiresAt?.let { it <= System.currentTimeMillis() + 30000L } == true

    private suspend fun refreshIfNeeded(id: String) {
        val current = registry.list().firstOrNull { it.id == id } ?: error("MCP registration missing.")
        val google=McpConnectorCatalog.find(id)?.authorization==McpConnectorCatalog.Authorization.GOOGLE_WORKSPACE_CLIENT
        if(google)require(current.oauth?.google!=null) { "Reauthorize Google Workspace to bind the account." }
        if (!expired(current)) return
        val fresh = if(google)GoogleConnectorAuthorization.renew(appContext,current) else McpOAuth.refresh(current)
        synchronized(lifecycleLock) {
            check(!closed && registry.replaceIfCurrent(current, fresh)) { "MCP registration changed during refresh." }
        }
    }

    /** Read-only discovery uses the existing OAuth grant, never an executable client. */
    suspend fun discoverConnectorTools(id: String): List<StreamableMcpClient.Tool> = connectionMutex.withLock {
        require(McpConnectorCatalog.find(id) != null)
        refreshIfNeeded(id)
        val (snapshot, client) = synchronized(lifecycleLock) {
            check(!closed)
            val row = registry.list().firstOrNull { it.id == id } ?: error("Authorize connector first.")
            check(row.oauth != null && row.bearerToken != null)
            val summary = registrations().first { it.id == id }
            connectorReviews.remove(id)
            val temporary = StreamableMcpClient(row.endpoint, row.bearerToken, emptySet(), discoveryOnly = true)
            connecting[id] = temporary
            summary to temporary
        }
        try {
            val tools = client.connectAndListTools()
            synchronized(lifecycleLock) {
                check(!closed && connecting[id] === client && registrations().firstOrNull { it.id == id } == snapshot) {
                    "Connector authorization changed during discovery."
                }
                connectorReviews[id] = snapshot to tools.associate{it.name to StreamableMcpClient.toolFingerprint(it)}
                discoveryReports[id]=client.discoveryReport
            }
            tools
        } finally {
            synchronized(lifecycleLock) {
                if (connecting[id] === client) connecting.remove(id)
                client.close()
            }
        }
    }

    fun approveConnectorTools(id: String, selected: Set<String>): ServerSummary = synchronized(lifecycleLock) {
        check(!closed)
        val review = connectorReviews[id] ?: error("Discover tools before approving them.")
        require(selected.isNotEmpty() && review.second.keys.containsAll(selected))
        require(registrations().firstOrNull { it.id == id } == review.first) { "Connector authorization changed." }
        val row = registry.list().first { it.id == id }
        val updated = row.copy(allowedTools = selected.toSet(), authorizationRevision = java.util.UUID.randomUUID().toString(),
            approvedFingerprints=review.second.filterKeys{it in selected})
        check(registry.replaceIfCurrent(row, updated)) { "Connector authorization changed." }
        disconnect(id)
        registrations().first { it.id == id }
    }

    suspend fun connectServer(id: String): List<StreamableMcpClient.Tool> = connectionMutex.withLock {
        refreshIfNeeded(id)
        val client = synchronized(lifecycleLock) {
            check(!closed)
            if (McpConnectorCatalog.isReserved(id)) require(registrations().firstOrNull { it.id == id }?.allowedTools?.isNotEmpty() == true) {
                "Review and approve connector tools before connecting."
            }
            disconnect(id)
            (registry.createClient(id) ?: error("MCP server registration was not found."))
                .also { connecting[id] = it }
        }
        try {
            val tools = client.connectAndListTools()
            synchronized(lifecycleLock) {
                check(!closed && connecting[id] === client) { "MCP connection was revoked." }
                connecting.remove(id)
                clients.put(id, client)?.close()
                discovered[id] = tools
                discoveryReports[id]=client.discoveryReport
            }
            tools
        } catch (failure: Throwable) {
            synchronized(lifecycleLock) {
                if (connecting[id] === client) {
                    connecting.remove(id)
                    discoveryReports[id]=client.discoveryReport
                }
                if (clients[id] === client) {
                    clients.remove(id)
                    discovered.remove(id)
                }
                client.close()
            }
            throw failure
        }
    }

    suspend fun ensureConnected(id: String): List<StreamableMcpClient.Tool> {
        val current = connectedTools(id)
        if (isConnected(id) && current.isNotEmpty()) {
            val row = registry.list().firstOrNull { it.id == id }
            if (row != null && !expired(row)) return current
        }
        return connectServer(id)
    }

    /** Only reviewed reads under the current official connector authorization. */
    fun eligibleScopedRead(expected:ServerSummary,tool:String):Boolean=synchronized(lifecycleLock){
        if(closed||registrations().firstOrNull{it.id==expected.id}!=expected)return@synchronized false
        val row=registry.list().firstOrNull{it.id==expected.id}?:return@synchronized false
        GitHubReadToolPolicy.eligible(expected,tool)||GoogleReadToolPolicy.eligible(expected,tool,row.oauth?.google?.scopes)
    }

    suspend fun callTool(
        serverId: String,
        toolName: String,
        arguments: JSONObject,
        userApproved: Boolean,
        expectedServer: ServerSummary,
        expectedTool: StreamableMcpClient.Tool? = null,
        approveForm: (suspend (GoogleMcpProtocol.Form)->Boolean)? = null,
        scopedRead:ConnectorSharingPolicy.Snapshot?=null
    ): StreamableMcpClient.ToolResult {
        require(userApproved) { "MCP tool execution requires explicit user approval." }
        val approvedArguments = JSONObject(arguments.toString())
        require(expectedServer.id == serverId && registrations().firstOrNull { it.id == serverId } == expectedServer) {
            "MCP registration changed; approve a new request."
        }
        ensureConnected(serverId)
        val client = synchronized(lifecycleLock) {
            check(!closed)
            require(registrations().firstOrNull { it.id == serverId } == expectedServer) {
                "MCP registration changed; approve a new request."
            }
            if(scopedRead!=null)require(scopedRead.mode==ConnectorSharingPolicy.Mode.AUTOMATIC&&
                ConnectorSharingPolicy.read(appContext)==scopedRead&&eligibleScopedRead(expectedServer,toolName)&&expectedTool!=null) {
                "Scoped read permission changed; start a new request."
            }
            clients[serverId] ?: error("MCP connection was revoked.")
        }
        // Never retry a submitted tool call: it may already have executed remotely.
        val guardedApproval: (suspend (GoogleMcpProtocol.Form) -> Boolean)? = if (approveForm == null) null else {
            { form: GoogleMcpProtocol.Form ->
                    val decision=approveForm(form)
                    synchronized(lifecycleLock){
                        check(!closed&&clients[serverId]===client&&registrations().firstOrNull{it.id==serverId}==expectedServer) { "Connector authorization changed during approval." }
                    }
                    decision
            }
        }
        return try {
            client.callTool(toolName, approvedArguments, userApproved, expectedTool, guardedApproval)
        } catch (failure: java.io.IOException) {
            synchronized(lifecycleLock) {
                if (clients[serverId] === client) {
                    disconnect(serverId)
                    if (failure is McpHttpFailure && failure.status == 401) {
                        registry.list().firstOrNull { it.id == serverId }?.let { row ->
                            row.oauth?.let { grant -> registry.replaceIfCurrent(row, row.copy(oauth = grant.copy(expiresAt = 0L))) }
                        }
                    }
                }
            }
            throw failure
        }
    }

    fun disconnect(serverId: String) = synchronized(lifecycleLock) {
        connecting.remove(serverId)?.close()
        clients.remove(serverId)?.close()
        discovered.remove(serverId)
        discoveryReports.remove(serverId)
        connectorReviews.remove(serverId)
        Unit
    }

    fun clearRegistrations() = synchronized(lifecycleLock) {
        check(!closed)
        revokePendingAuthorization()
        registry.list().forEach { row -> disconnect(row.id); registry.remove(row.id) }
    }

    fun removeServer(serverId: String): Boolean = synchronized(lifecycleLock) {
        check(!closed)
        revokePendingAuthorization()
        disconnect(serverId)
        registry.remove(serverId)
    }

    override fun close() = synchronized(lifecycleLock) {
        closed = true
        connecting.values.forEach { it.close() }
        connecting.clear()
        clients.values.forEach { it.close() }
        clients.clear()
        discovered.clear()
        discoveryReports.clear()
        connectorReviews.clear()
    }
}
