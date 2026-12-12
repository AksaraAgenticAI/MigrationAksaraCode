package my.aksara.nativeapp

import my.aksara.nativeapp.core.mcp.GoogleMcpProtocol
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GoogleMcpProtocolTest {
    private fun challenge()=JSONObject("""{"resultType":"input_required","requestState":"opaque-fixture","inputRequests":{"approval_choice":{"method":"elicitation/create","params":{"mode":"form","message":"Review action","requestedSchema":{"type":"object","required":["approval_choice"],"properties":{"approval_choice":{"type":"string","title":"Allow this action?","enum":["ALLOW_ONCE","ALLOW_TOOL_ALWAYS","DENY_ONCE"]}}}}}}}""")
    @Test fun continuationPreservesExactArgumentsAndState(){
        val original=JSONObject("""{"recipient":"fixture@example.invalid","body":"fixture"}""")
        val state=challenge()
        val next=GoogleMcpProtocol.continuation("send_message",original,state,true)
        assertEquals(original.toString(),next.getJSONObject("arguments").toString())
        assertEquals("opaque-fixture",next.getString("requestState"))
        assertEquals("ALLOW_ONCE",next.getJSONObject("inputResponses").getJSONObject("approval_choice").getJSONObject("content").getString("approval_choice"))
        val denied=GoogleMcpProtocol.continuation("send_message",original,state,false).getJSONObject("inputResponses").getJSONObject("approval_choice")
        assertEquals("decline",denied.getString("action"));assertFalse(denied.has("content"))
    }
    @Test fun unexpectedFieldsAndUrlElicitationFailClosed(){
        val url=challenge()
        url.getJSONObject("inputRequests").getJSONObject("approval_choice").getJSONObject("params").put("mode","url")
        assertThrows(IllegalArgumentException::class.java){GoogleMcpProtocol.parseForm(url)}
        val extra=challenge()
        extra.getJSONObject("inputRequests").put("password",JSONObject())
        assertThrows(IllegalArgumentException::class.java){GoogleMcpProtocol.parseForm(extra)}
        assertEquals("2026-07-28",GoogleMcpProtocol.metadata().getString("io.modelcontextprotocol/protocolVersion"))
    }
}
