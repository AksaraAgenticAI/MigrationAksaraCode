package my.aksara.nativeapp.core.mcp

import org.json.JSONObject

/** Parses complete Streamable HTTP SSE events and selects the JSON-RPC response for this request. */
internal object McpSseParser {
    fun response(body: String, expectedId: Long): JSONObject {
        require(body.length <= MAX_EVENT_STREAM_CHARS)
        val events = body.replace("\r\n", "\n").split("\n\n")
        for (event in events) {
            val data = event.lineSequence()
                .filter { it.startsWith("data:") }
                .map { it.removePrefix("data:").removePrefix(" ").trimEnd() }
                .toList()
            if (data.isEmpty()) continue
            val jsonText = data.joinToString("\n")
            if (jsonText.isBlank() || jsonText == "[DONE]") continue
            val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: continue
            if (json.optString("jsonrpc") == "2.0" && json.opt("id")?.toString() == expectedId.toString()) {
                return json
            }
        }
        throw IllegalArgumentException("MCP event stream ended without the matching JSON-RPC response.")
    }

    private const val MAX_EVENT_STREAM_CHARS = 1_000_000
}
