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

    fun registrations(): List<ServerSummary> = registry.list().map {
        ServerSummary(it.id, it.name, it.endpoint, it.allowedTools, it.createdAt)
    }

    fun registerServer(
        id: String? = null,
        name: String,
        endpoint: String,
        bearerToken: String? = null,
        allowedTools: Set<String>
    ): ServerSummary {
        id?.let(::disconnect)
        val row = registry.register(id, name, endpoint, bearerToken, allowedTools)
        return ServerSummary(row.id, row.name, row.endpoint, row.allowedTools, row.createdAt)
    }

    suspend fun connectServer(id: String): List<StreamableMcpClient.Tool> = connectionMutex.withLock {
        val client = registry.createClient(id) ?: error("MCP server registration was not found.")
        try {
            val tools = client.connectAndListTools()
            clients.put(id, client)?.close()
            tools
        } catch (failure: Exception) {
            client.close()
            throw failure
        }
    }

    suspend fun callTool(
        serverId: String,
        toolName: String,
        arguments: JSONObject,
        userApproved: Boolean
    ): StreamableMcpClient.ToolResult {
        val client = clients[serverId] ?: error("Connect to the MCP server before calling a tool.")
        return client.callTool(toolName, arguments, userApproved)
    }

    fun disconnect(serverId: String) {
        clients.remove(serverId)?.close()
    }

    fun updateAllowedTools(serverId: String, allowedTools: Set<String>): ServerSummary {
        val existing = registry.list().firstOrNull { it.id == serverId }
            ?: error("MCP server registration was not found.")
        val updated = registry.register(
            id = existing.id,
            name = existing.name,
            endpoint = existing.endpoint,
            bearerToken = existing.bearerToken,
            allowedTools = allowedTools
        )
        disconnect(serverId)
        return ServerSummary(updated.id, updated.name, updated.endpoint,
            updated.allowedTools, updated.createdAt)
    }

    fun removeServer(serverId: String): Boolean {
        disconnect(serverId)
        return registry.remove(serverId)
    }

    override fun close() {
        clients.values.forEach { it.close() }
        clients.clear()
    }
}
