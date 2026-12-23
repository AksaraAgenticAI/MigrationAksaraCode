package my.aksara.nativeapp.core.mcp

import my.aksara.nativeapp.core.network.SseEvents
import okio.BufferedSource
import org.json.JSONObject

/** Selects the JSON-RPC response for one request from a Streamable HTTP event stream. */
internal object McpSseParser {
    /** Read only through the matching event, not until a long-lived SSE stream closes. */
    fun readResponse(source: BufferedSource, expectedId: Long): JSONObject {
        var total = 0L
        val lines = SseEvents.lines(source, MAX_EVENT_STREAM_CHARS).onEach { line ->
            total += line.length + 1
            require(total <= MAX_EVENT_STREAM_CHARS) { "MCP event stream exceeds size limit." }
        }
        for (event in SseEvents.events(lines, MAX_EVENT_STREAM_CHARS)) {
            // Other messages of the session, and events that are not JSON, are not this answer.
            val json = runCatching { JSONObject(event) }.getOrNull() ?: continue
            if (json.optString("jsonrpc") == "2.0" && json.opt("id")?.toString() == expectedId.toString()) return json
        }
        throw IllegalArgumentException("MCP event stream ended without the matching JSON-RPC response.")
    }

    private const val MAX_EVENT_STREAM_CHARS = 1_000_000
}
