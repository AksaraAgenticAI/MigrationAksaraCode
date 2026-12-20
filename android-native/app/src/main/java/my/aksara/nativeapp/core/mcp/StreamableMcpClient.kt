package my.aksara.nativeapp.core.mcp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap

/**
 * MCP Streamable HTTP client. Tool discovery is read-only; calls require an allow-list and
 * explicit per-call user approval. Redirects and private-network DNS targets are rejected.
 */
internal class McpHttpFailure(val status: Int) : java.io.IOException("MCP HTTP status $status.")

internal class StreamableMcpClient(
    private val endpoint: String,
    private val bearerToken: String?,
    private val allowedTools: Set<String>,
    client: OkHttpClient? = null,
    allowLocalDevelopment: Boolean = my.aksara.nativeapp.BuildConfig.DEBUG,
    private val discoveryOnly: Boolean = false,
    private val approvedFingerprints: Map<String,String> = emptyMap()
) : Closeable {
    data class Tool(val name: String, val description: String, val inputSchema: JSONObject)
    /** Counts only; never retain server error bodies or credentials in diagnostics. */
    data class DiscoveryReport(val advertised:Int=0,val compatible:Int=0,val unapproved:Int=0,
                               val changed:Int=0,val unsupported:Int=0,val executable:Int=0)
    @Volatile var discoveryReport=DiscoveryReport()
        private set
    data class ToolResult(val content: JSONArray, val isError: Boolean, val structuredContent:JSONObject?=null)

    private val googleStateless = McpConnectorCatalog.googleEntries.any { it.endpoint == endpoint }
    private val uri = McpEndpointPolicy.validate(endpoint, allowLocalDevelopment)
    private val client = buildClient(client, allowLocalDevelopment)
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val protocolMutex = Mutex()
    private var sessionId: String? = null
    private var negotiatedProtocol = PREFERRED_PROTOCOL_VERSION
    private var requestId = 0L
    private var initialized = false
    @Volatile private var closed = false
    private var discoveredTools: Map<String, Tool> = emptyMap()
    private val activeCalls = ConcurrentHashMap.newKeySet<okhttp3.Call>()

    init {
        require(allowedTools.all {
            it.matches(Regex("[A-Za-z0-9_.-]{1,96}"))
        })
        require(bearerToken == null || bearerToken.length in 1..4096)
    }

    suspend fun connectAndListTools(): List<Tool> = protocolMutex.withLock {
        withContext(Dispatchers.IO) {
            checkOpen()
            check(!initialized) { "Reconnect using a new MCP client." }
            if(googleStateless){
                negotiatedProtocol=GoogleMcpProtocol.VERSION
                val result=rpc("server/discover",JSONObject()).optJSONObject("result")?:error("Google MCP discovery failed.")
                require(result.optJSONObject("_meta")?.optJSONObject("io.modelcontextprotocol/serverInfo")!=null) { "Google MCP server identity is missing." }
                initialized=true
            }else{
            negotiatedProtocol = PREFERRED_PROTOCOL_VERSION
            val init = rpc("initialize", JSONObject()
                .put("protocolVersion", negotiatedProtocol)
                .put("capabilities", JSONObject())
                .put("clientInfo", JSONObject().put("name", "Aksara Android").put("version", "1")))
            val result = init.optJSONObject("result") ?: error("MCP initialize response is invalid.")
            val agreed = result.optString("protocolVersion")
            require(agreed in SUPPORTED_PROTOCOL_VERSIONS) {
                "MCP server negotiated an unsupported protocol version."
            }
            negotiatedProtocol = agreed
            initialized = true
            notification("notifications/initialized")
            }

            val parsed = linkedMapOf<String, Tool>()
            var cursor: String? = null
            val seenCursors = mutableSetOf<String>()
            var catalogBytes = 0L
            var advertised=0;var compatible=0;var unapproved=0;var changed=0;var unsupported=0
            val catalogBudget = (Runtime.getRuntime().maxMemory()/32).coerceIn(1_000_000L,16_000_000L)
            do {
                val params = JSONObject()
                cursor?.let { params.put("cursor", it) }
                val page = rpc("tools/list", params).optJSONObject("result")
                    ?: error("MCP tools/list response is invalid.")
                val listed = page.optJSONArray("tools") ?: JSONArray()
                catalogBytes += page.toString().toByteArray(Charsets.UTF_8).size
                require(catalogBytes <= catalogBudget) { "MCP catalog exceeds the available discovery memory budget." }
                for (i in 0 until listed.length()) {
                    advertised++
                    val row = listed.optJSONObject(i)
                    val name = row?.optString("name").orEmpty()
                    val schema = row?.optJSONObject("inputSchema")
                    if(!name.matches(Regex("[A-Za-z0-9_.-]{1,96}"))||schema==null||
                        runCatching{McpArgumentSchema.validateSchema(schema)}.isFailure){
                        unsupported++;continue
                    }
                    compatible++
                    if(!discoveryOnly&&name !in allowedTools){unapproved++;continue}
                    val tool=Tool(name,row!!.optString("description").take(1000),schema)
                    if(!discoveryOnly&&approvedFingerprints[name]?.let{it!=toolFingerprint(tool)}==true){
                        changed++;continue
                    }
                    require(name !in parsed) { "MCP server returned a duplicate tool name." }
                    parsed[name] = tool
                }
                cursor = page.optString("nextCursor").takeIf { it.isNotBlank() && it != "null" }
                if (cursor != null) require(cursor!!.length <= 1024) { "MCP pagination cursor is too long." }
                if (cursor != null) require(seenCursors.add(cursor!!)) {
                    "MCP server repeated a pagination cursor."
                }
            } while (cursor != null)
            discoveryReport=DiscoveryReport(advertised,compatible,unapproved,changed,unsupported,
                if(discoveryOnly)0 else parsed.size)
            require(parsed.isNotEmpty() || allowedTools.isEmpty()) {
                "No approved compatible MCP tools available (advertised=$advertised, incompatible=$unsupported, changed=$changed)."
            }
            discoveredTools = parsed
            parsed.values.toList()
        }
    }

    suspend fun callTool(name: String, arguments: JSONObject, userApproved: Boolean, expectedTool:Tool?=null,approveForm:(suspend (GoogleMcpProtocol.Form)->Boolean)?=null): ToolResult =
        protocolMutex.withLock {
            withContext(Dispatchers.IO) {
                checkOpen()
                check(initialized) { "Connect to the MCP server before calling a tool." }
                check(!discoveryOnly) { "Discovery-only MCP sessions cannot execute tools." }
                require(userApproved) { "MCP tool execution requires explicit user approval." }
                require(name in allowedTools) { "MCP tool is not in the configured allow-list." }
                val tool = discoveredTools[name] ?: error("MCP tool has not been discovered.")
                if(expectedTool!=null)require(toolMatchesApproval(expectedTool,tool)) { "MCP tool changed; review and approve again." }
                McpArgumentSchema.validate(arguments, tool.inputSchema)
                val frozen=JSONObject(arguments.toString())
                val initial=JSONObject().put("name",name).put("arguments",frozen)
                var result=rpc("tools/call",initial).optJSONObject("result")?:error("MCP tool response is invalid.")
                if(googleStateless){
                    var rounds=0
                    while(result.optString("resultType")=="input_required"){
                        require(++rounds<=3) { "Google approval round limit reached." }
                        val form=GoogleMcpProtocol.parseForm(result)
                        val granted=approveForm?.invoke(form)==true
                        checkOpen()
                        val continuation=GoogleMcpProtocol.continuation(name,frozen,result,granted)
                        result=rpc("tools/call",continuation).optJSONObject("result")?:error("Google MCP continuation failed.")
                        if(!granted)return@withContext ToolResult(JSONArray(),true)
                    }
                    require(result.optString("resultType")=="complete") { "Google MCP result is not complete." }
                }else require(result.optString("resultType")!="input_required") { "Unsupported MCP continuation." }
                val content = result.optJSONArray("content") ?: JSONArray()
                result.optJSONObject("structuredContent")?.let { structured ->
                    if (content.length() == 0) content.put(JSONObject().put("type", "text").put("text", structured.toString()))
                }
                ToolResult(content, result.optBoolean("isError"), result.optJSONObject("structuredContent"))
            }
        }

    private suspend fun rpc(method: String, params: JSONObject): JSONObject {
        checkOpen()
        val id = ++requestId
        val wireParams=if(googleStateless&&method in setOf("tools/list","tools/call"))
            JSONObject(params.toString()).put("_meta",GoogleMcpProtocol.metadata()) else params
        val response = post(JSONObject().put("jsonrpc", "2.0").put("id", id)
            .put("method", method).put("params", wireParams), id)
        require(response.optString("jsonrpc") == "2.0") { "MCP response is not JSON-RPC 2.0." }
        require(response.opt("id")?.toString() == id.toString()) { "MCP response ID mismatch." }
        val rpcError = response.optJSONObject("error")
        // Do not echo server-controlled errors that may include credential data.
        if (rpcError != null) error("MCP $method failed (JSON-RPC ${rpcError.optInt("code")}).")
        return response
    }

    private suspend fun notification(method: String) {
        post(JSONObject().put("jsonrpc", "2.0").put("method", method), null)
    }

    private suspend fun post(payload: JSONObject, expectedId: Long?): JSONObject {
        val request = Request.Builder().url(endpoint)
            .header("Accept", "application/json, text/event-stream")
            .header("MCP-Protocol-Version", negotiatedProtocol)
            .header("Content-Type", "application/json")
            .apply {
                bearerToken?.let { header("Authorization", "Bearer $it") }
                if(endpoint==McpConnectorCatalog.find("connector-github")?.endpoint) header("X-MCP-Toolsets","all")
                if(!googleStateless)sessionId?.let { header("Mcp-Session-Id", it) }
                if(googleStateless){
                    header("Mcp-Method",payload.getString("method"))
                    payload.optJSONObject("params")?.optString("name")?.takeIf{it.isNotBlank()}?.let{header("Mcp-Name",it)}
                }
            }
            .post(payload.toString().toRequestBody(jsonType)).build()
        val call = client.newCall(request)
        activeCalls.add(call)
        // A disconnect between checkOpen and call registration must not send a request.
        if (closed) {
            activeCalls.remove(call)
            call.cancel()
            checkOpen()
        }
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel(); activeCalls.remove(call) }
            call.enqueue(object : Callback {
                override fun onFailure(call: okhttp3.Call, e: IOException) {
                    activeCalls.remove(call)
                    if (continuation.isActive) continuation.resumeWith(Result.failure(e))
                }
                override fun onResponse(call: okhttp3.Call, response: Response) {
                    val outcome = runCatching { response.use { parseResponse(it, expectedId) } }
                    activeCalls.remove(call)
                    if (continuation.isActive) continuation.resumeWith(outcome)
                }
            })
        }
    }

    private fun parseResponse(response: Response, expectedId: Long?): JSONObject {
                require(response.request.url.scheme == uri.scheme &&
                    response.request.url.host.equals(uri.host, ignoreCase = true) &&
                    response.request.url.port == (uri.port.takeIf { it >= 0 } ?: if (uri.scheme.equals("https", true)) 443 else 80)) {
                    "MCP redirects or origin changes are not allowed."
                }
                if (response.code == 202 || response.code == 204) {
                    require(expectedId == null) { "MCP server accepted a request without returning its response." }
                    return JSONObject()
                }
                if (!response.isSuccessful) throw McpHttpFailure(response.code)
                if(!googleStateless)response.header("Mcp-Session-Id")?.let { value ->
                    require(value.length in 1..256 && value.all { it.code in 0x21..0x7e }) {
                        "MCP session identifier is invalid."
                    }
                    sessionId = value
                }
                val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()
                if (contentType.equals("text/event-stream", ignoreCase = true)) {
                    require(expectedId != null) { "MCP notification unexpectedly returned an event stream." }
                    val input = response.body?.charStream() ?: error("MCP event stream is empty.")
                    return McpSseParser.readResponse(input, expectedId)
                }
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
                if (expectedId == null && body.isBlank()) return JSONObject()
                return when {
                    contentType.equals("application/json", ignoreCase = true) ||
                        contentType.equals("application/json-rpc", ignoreCase = true) -> {
                        require(body.isNotBlank()) { "MCP server returned an empty JSON response." }
                        JSONObject(body)
                    }
                    else -> error("MCP server returned an unsupported content type.")
                }
    }


    private fun buildClient(injected: OkHttpClient?, allowLocalDevelopment: Boolean): OkHttpClient {
        val builder = (injected ?: my.aksara.nativeapp.core.network.SharedHttp.base).newBuilder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .dns(McpEndpointPolicy.dns(allowLocalDevelopment))
        // Exa documents direct IPv4 as the supported keyless network path.
        if (endpoint == "https://mcp.exa.ai/mcp" && bearerToken == null) {
            builder.dns(object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> {
                    val addresses = McpEndpointPolicy.dns(false).lookup(hostname)
                    return addresses.filterIsInstance<java.net.Inet4Address>().ifEmpty { throw java.net.UnknownHostException("Exa keyless IPv4 unavailable; authorize instead.") }
                }
            })
        }
        if (injected == null) {
            builder.callTimeout(20, TimeUnit.SECONDS)
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
        }
        return builder.build()
    }

    private fun checkOpen() = check(!closed) { "MCP client is closed." }

    override fun close() {
        closed = true
        sessionId = null
        discoveredTools = emptyMap()
        activeCalls.toList().forEach { it.cancel() }
        activeCalls.clear()
    }

    companion object {
        private fun canonicalJson(value:Any?):String=when(value){
            is JSONObject->value.keys().asSequence().sorted().joinToString(",", "{", "}"){
                JSONObject.quote(it)+":"+canonicalJson(value.get(it))}
            is JSONArray->(0 until value.length()).joinToString(",", "[", "]"){canonicalJson(value.get(it))}
            is String->JSONObject.quote(value)
            null,JSONObject.NULL->"null"
            else->value.toString()
        }
        internal fun toolFingerprint(tool:Tool):String{
            val bytes=canonicalJson(JSONObject().put("name",tool.name).put("description",tool.description)
                .put("schema",tool.inputSchema)).toByteArray(Charsets.UTF_8)
            return java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString(""){(it.toInt() and 255).toString(16).padStart(2,'0')}
        }
        internal fun toolMatchesApproval(expected:Tool,actual:Tool):Boolean =
            toolFingerprint(expected)==toolFingerprint(actual)
        private const val PREFERRED_PROTOCOL_VERSION = "2025-11-25"
        private val SUPPORTED_PROTOCOL_VERSIONS = setOf("2025-03-26", "2025-06-18", "2025-11-25")
        private const val MAX_RESPONSE_BYTES = 1_000_000
    }
}
