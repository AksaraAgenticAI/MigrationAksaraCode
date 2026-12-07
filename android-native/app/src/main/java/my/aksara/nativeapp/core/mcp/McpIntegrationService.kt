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
        val createdAt: Long
    )

    private val registry = McpServerRegistry(context)
    private val clients = ConcurrentHashMap<String, StreamableMcpClient>()
    private val connectionMutex = Mutex()
    private val lifecycleLock = Any()
    private val connecting = mutableMapOf<String, StreamableMcpClient>()
    private var closed = false

    fun registrations(): List<ServerSummary> = registry.list().map {
        ServerSummary(it.id, it.name, it.endpoint, it.allowedTools, it.createdAt)
    }

    fun registerServer(
        id: String? = null,
        name: String,
        endpoint: String,
        bearerToken: String? = null,
        allowedTools: Set<String>
    ): ServerSummary = synchronized(lifecycleLock) {
        check(!closed)
        id?.let(::disconnect)
        val row = registry.register(id, name, endpoint, bearerToken, allowedTools)
        ServerSummary(row.id, row.name, row.endpoint, row.allowedTools, row.createdAt)
    }

    suspend fun connectServer(id: String): List<StreamableMcpClient.Tool> = connectionMutex.withLock {
        val client = synchronized(lifecycleLock) {
            check(!closed)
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
            }
            tools
        } catch (failure: Throwable) {
            synchronized(lifecycleLock) {
                if (connecting[id] === client) connecting.remove(id)
                if (clients[id] === client) clients.remove(id)
                client.close()
            }
            throw failure
        }
    }

    suspend fun callTool(
        serverId: String,
        toolName: String,
        arguments: JSONObject,
        userApproved: Boolean
    ): StreamableMcpClient.ToolResult {
        require(userApproved) { "MCP tool execution requires explicit user approval." }
        val approvedArguments = JSONObject(arguments.toString())
        val client = synchronized(lifecycleLock) {
            check(!closed)
            clients[serverId] ?: error("Connect to the MCP server before calling a tool.")
        }
        return client.callTool(toolName, approvedArguments, userApproved)
    }

    fun disconnect(serverId: String) = synchronized(lifecycleLock) {
        connecting.remove(serverId)?.close()
        clients.remove(serverId)?.close()
        Unit
    }

    fun removeServer(serverId: String): Boolean = synchronized(lifecycleLock) {
        check(!closed)
        disconnect(serverId)
        registry.remove(serverId)
    }

    override fun close() = synchronized(lifecycleLock) {
        closed = true
        connecting.values.forEach { it.close() }
        connecting.clear()
        clients.values.forEach { it.close() }
        clients.clear()
    }
}
