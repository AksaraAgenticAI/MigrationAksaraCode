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
    private val registry = McpServerRegistry(context)
    private val clients = ConcurrentHashMap<String, StreamableMcpClient>()
    private val connectionMutex = Mutex()

    fun registrations(): List<McpServerRegistry.Registration> = registry.list()

    fun registerServer(
        id: String? = null,
        name: String,
        endpoint: String,
        bearerToken: String? = null,
        allowedTools: Set<String>
    ): McpServerRegistry.Registration {
        id?.let(::disconnect)
        return registry.register(id, name, endpoint, bearerToken, allowedTools)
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

    fun removeServer(serverId: String): Boolean {
        disconnect(serverId)
        return registry.remove(serverId)
    }

    override fun close() {
        clients.values.forEach { it.close() }
        clients.clear()
    }
}
