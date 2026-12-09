package my.aksara.nativeapp.core.network

import org.junit.Assert.*
import org.junit.Test

class ChatGptPlanProtocolTest {
    @Test fun pkceKnownVector(){
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",ChatGptPlanProtocol.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"))
    }
    @Test fun callbacksRequireStateAndIssuedClient(){
        val a=ChatGptPlanProtocol.attempt(1455)
        val valid="/auth/callback?state="+a.state+"&code=abc&client_id=oaiapp_test"
        assertEquals("oaiapp_test",ChatGptPlanProtocol.callback(valid,a)?.clientId)
        assertNull(ChatGptPlanProtocol.callback(valid.replace(a.state,"wrong"),a))
        assertNull(ChatGptPlanProtocol.callback(valid.replace("oaiapp_test","dynamic_agent_client"),a))
        assertNull(ChatGptPlanProtocol.callback(valid+"&state="+a.state,a))
        assertNull(ChatGptPlanProtocol.callback(valid.replace("/auth/callback","/other"),a))
    }
    @Test fun returningClientCannotBeReplaced(){
        val a=ChatGptPlanProtocol.attempt(1455,"oaiapp_old")
        assertNull(ChatGptPlanProtocol.callback("/auth/callback?state="+a.state+"&code=abc&client_id=oaiapp_other",a))
    }
    @Test fun identityScopeAloneIsNotPlanPermission(){
        assertFalse(ChatGptPlanProtocol.permission("openid profile email"))
        assertFalse(ChatGptPlanProtocol.permission("chatgpt.tokens.use.direct"))
        assertTrue(ChatGptPlanProtocol.permission(ChatGptPlanProtocol.SCOPES))
    }
}
