package my.aksara.nativeapp.core.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.job
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Minimal MCP Streamable HTTP client.
 * Discovery is read-only. Tool execution requires both a configured allow-list and
 * an explicit per-call approval flag supplied by the owning UI/workflow.
 */
internal class StreamableMcpClient(
    private val endpoint: String,
    private val bearerToken: String?,
    private val allowedTools: Set<String>,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) : Closeable {
    data class Tool(val name: String, val description: String, val inputSchema: JSONObject)
    data class ToolResult(val content: JSONArray, val isError: Boolean)

    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private var sessionId: String? = null
    private var requestId = 0L
    private var initialized = false
    private var closed = false
    private var discoveredTools: Map<String, Tool> = emptyMap()

    init {
        val uri = java.net.URI(endpoint)
        val localHost = uri.host?.lowercase() in setOf("10.0.2.2", "localhost", "127.0.0.1", "::1")
        require(uri.host != null && (uri.scheme == "https" || (uri.scheme == "http" && localHost))) {
            "MCP endpoint must use HTTPS (HTTP is allowed only for local development)."
        }
        require(uri.userInfo == null && uri.fragment == null)
        require(allowedTools.size <= 64 && allowedTools.all { it.matches(Regex("[A-Za-z0-9_.-]{1,96}")) })
        require(bearerToken == null || bearerToken.length in 1..4096)
    }

    suspend fun connectAndListTools(): List<Tool> = withContext(Dispatchers.IO) {
        checkOpen()
        val init = rpc("initialize", JSONObject()
            .put("protocolVersion", "2025-03-26")
            .put("capabilities", JSONObject())
            .put("clientInfo", JSONObject().put("name", "Aksara Android").put("version", "1")))
        val result = init.optJSONObject("result") ?: error("MCP initialize response is invalid.")
        require(result.optString("protocolVersion") == "2025-03-26") {
            "MCP server negotiated an unsupported protocol version."
        }
        initialized = true
        notification("notifications/initialized")
        val listed = rpc("tools/list", JSONObject()).optJSONObject("result")
            ?.optJSONArray("tools") ?: JSONArray()
        val parsed = linkedMapOf<String, Tool>()
        for (i in 0 until minOf(listed.length(), 128)) {
            val row = listed.optJSONObject(i) ?: continue
            val name = row.optString("name").take(96)
            if (!name.matches(Regex("[A-Za-z0-9_.-]{1,96}"))) continue
            parsed[name] = Tool(name, row.optString("description").take(1000),
                row.optJSONObject("inputSchema") ?: JSONObject().put("type", "object"))
        }
        discoveredTools = parsed
        parsed.values.toList()
    }

    suspend fun callTool(name: String, arguments: JSONObject, userApproved: Boolean): ToolResult =
        withContext(Dispatchers.IO) {
            checkOpen()
            check(initialized) { "Connect to the MCP server before calling a tool." }
            require(userApproved) { "MCP tool execution requires explicit user approval." }
            require(name in allowedTools) { "MCP tool is not in the configured allow-list." }
            val tool = discoveredTools[name] ?: error("MCP tool has not been discovered.")
            McpArgumentSchema.validate(arguments, tool.inputSchema)
            val result = rpc("tools/call", JSONObject()
                .put("name", name).put("arguments", arguments))
                .optJSONObject("result") ?: error("MCP tool response is invalid.")
            ToolResult(result.optJSONArray("content") ?: JSONArray(), result.optBoolean("isError"))
        }

    private suspend fun rpc(method: String, params: JSONObject): JSONObject {
        checkOpen()
        val id = ++requestId
        val payload = JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("method", method).put("params", params)
        val response = post(payload)
        val rpcError = response.optJSONObject("error")
        if (rpcError != null) error("MCP $method failed: ${rpcError.optString("message").take(300)}")
        require(response.optLong("id", -1) == id) { "MCP response ID mismatch." }
        return response
    }

    private suspend fun notification(method: String) {
        val payload = JSONObject().put("jsonrpc", "2.0").put("method", method)
        post(payload)
    }

    private suspend fun post(payload: JSONObject): JSONObject {
        val request = Request.Builder().url(endpoint)
            .header("Accept", "application/json, text/event-stream")
            .header("MCP-Protocol-Version", "2025-03-26")
            .header("Content-Type", "application/json")
            .apply {
                bearerToken?.let { header("Authorization", "Bearer $it") }
                sessionId?.let { header("Mcp-Session-Id", it) }
            }
            .post(payload.toString().toRequestBody(jsonType)).build()
        val call = client.newCall(request)
        val cancellation = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        try {
            call.execute().use { response ->
            require(response.request.url.scheme == java.net.URI(endpoint).scheme &&
                response.request.url.host.equals(java.net.URI(endpoint).host, ignoreCase = true)) {
                "MCP redirects to another origin are not allowed."
            }
            require(response.isSuccessful) { "MCP HTTP status ${response.code}." }
            response.header("Mcp-Session-Id")?.let { sessionId = it.take(256) }
            val body = response.body?.byteStream()?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_RESPONSE_BYTES) { "MCP response exceeds the size limit." }
                    output.write(buffer, 0, count)
                }
                String(output.toByteArray(), Charsets.UTF_8)
            }.orEmpty()
            val isSse = response.header("Content-Type")
                ?.substringBefore(';')?.trim()?.equals("text/event-stream", ignoreCase = true) == true
            val json = if (isSse) {
                body.lineSequence().filter { it.startsWith("data:") }
                    .map { it.removePrefix("data:").trim() }
                    .firstOrNull { it.startsWith("{") } ?: "{}"
            } else body
            return if (json.isBlank()) JSONObject() else JSONObject(json)
            }
        } finally {
            cancellation.dispose()
        }
    }

    private fun checkOpen() = check(!closed) { "MCP client is closed." }

    override fun close() {
        closed = true
        sessionId = null
        discoveredTools = emptyMap()
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    companion object { private const val MAX_RESPONSE_BYTES = 1_000_000 }
}
