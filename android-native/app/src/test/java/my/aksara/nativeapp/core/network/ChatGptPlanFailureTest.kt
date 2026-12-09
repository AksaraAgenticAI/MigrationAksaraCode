package my.aksara.nativeapp.core.network

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ChatGptPlanFailureTest {
    @Test fun distinguishesUsageAndTemporaryAdmissionFailure(){
        val limit=ChatGptPlanFailure.parse(429,JSONObject("""{"error":{"code":"subscription_sharing_usage_limit_exceeded"}}"""),"req_test")
        assertEquals("Usage limit reached",limit.pause)
        assertEquals("req_test",limit.requestId)
        assertEquals("structured",limit.shape)
        assertFalse(limit.terminalRefresh)
        val transient=ChatGptPlanFailure.parse(503,JSONObject("""{"detail":"private server diagnostics"}"""),"")
        assertEquals("",transient.pause)
        assertEquals("detail",transient.shape)
        assertFalse(transient.message.orEmpty().contains("private server diagnostics"))
    }
    @Test fun terminalRefreshIsNotAConnectivityFailure(){
        val error=ChatGptPlanFailure.parse(400,JSONObject("""{"error":"invalid_grant"}"""),"")
        assertTrue(error.terminalRefresh)
        assertFalse(ChatGptPlanFailure.parse(503,null,"").terminalRefresh)
    }
    @Test fun returningConsentIsExplicit(){
        val attempt=ChatGptPlanProtocol.attempt(1455,"oaiapp_test")
        assertTrue(ChatGptPlanProtocol.authorization(attempt,"urn:uuid:test",reconsent=true).contains("prompt=consent"))
        assertFalse(ChatGptPlanProtocol.authorization(attempt,"urn:uuid:test").contains("prompt=consent"))
    }
}
