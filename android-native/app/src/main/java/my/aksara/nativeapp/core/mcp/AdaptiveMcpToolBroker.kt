package my.aksara.nativeapp.core.mcp

import android.content.Context
import org.json.JSONObject
import java.io.Closeable

/** Adaptive AI adapter for MCP. This broker is not exposed to Linux, Cortex or terminal runtimes. */
internal class AdaptiveMcpToolBroker(context: Context) : Closeable {
    private val service = McpIntegrationService(context)

    fun registrations(): List<McpIntegrationService.ServerSummary> = service.registrations()

    fun registerServer(
        name: String,
        endpoint: String,
        bearerToken: String?,
        allowedTools: Set<String> = emptySet()
    ): McpIntegrationService.ServerSummary = service.registerServer(
        name = name, endpoint = endpoint, bearerToken = bearerToken, allowedTools = allowedTools
    )

    fun updateAllowedTools(
        serverId: String,
        allowedTools: Set<String>
    ): McpIntegrationService.ServerSummary = service.updateAllowedTools(serverId, allowedTools)

    suspend fun connect(serverId: String): List<StreamableMcpClient.Tool> =
        service.connectServer(serverId)

    suspend fun execute(
        mode: String,
        serverId: String,
        toolName: String,
        arguments: JSONObject,
        userApproved: Boolean
    ): StreamableMcpClient.ToolResult {
        AdaptiveMcpExecutionPolicy.requireAllowed(mode, userApproved)
        return service.callTool(serverId, toolName, arguments, userApproved = true)
    }

    fun removeServer(serverId: String): Boolean = service.removeServer(serverId)

    override fun close() = service.close()
}

/** Small, testable gate. MCP calls are only reachable from Adaptive AI after owner approval. */
internal object AdaptiveMcpExecutionPolicy {
    fun requireAllowed(mode: String, userApproved: Boolean) {
        require(mode == "adaptive") { "MCP tools are available only through Adaptive AI." }
        require(userApproved) { "MCP tool execution requires explicit user approval." }
    }
}
