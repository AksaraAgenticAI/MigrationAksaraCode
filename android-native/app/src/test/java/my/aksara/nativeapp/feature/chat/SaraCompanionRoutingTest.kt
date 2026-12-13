package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class SaraCompanionRoutingTest {
    @Test fun standardTurnIsNotImplicitlySara() {
        assertEquals("Hello",SaraPersonalAssistant.forInference("Hello",false))
        assertEquals("Hello",SaraPersonalAssistant.forInference("Hello"))
    }
    @Test fun saraTurnIsExplicitAndIdempotent() {
        assertEquals("Sara: Hello",SaraPersonalAssistant.forInference("Hello",true))
        assertEquals("Sara: Hello",SaraPersonalAssistant.forInference("Sara: Hello",true))
        assertEquals("Hello",SaraPersonalAssistant.request("Sara: Hello"))
    }
    @Test fun retryKeepsAdmittedIdentityAcrossModeSwitch(){
        assertTrue(SaraPersonalAssistant.admittedIdentity("Hello",false,true))
        assertFalse(SaraPersonalAssistant.admittedIdentity("Hello",true,false))
        assertTrue(SaraPersonalAssistant.admittedIdentity("Sara: Hello",false,false))
        assertTrue(SaraPersonalAssistant.admittedIdentity("Hello",true,null))
        assertFalse(SaraPersonalAssistant.admittedIdentity("Hello",false,null))
    }
    @Test fun localPromptUsesAcceptedIdentity() {
        val standard=LocalChatRoute.prompt("Hello",emptyList(),"",false)
        val sara=LocalChatRoute.prompt("Sara: Hello",emptyList(),"",false)
        assertFalse(standard.contains(SaraPersonalAssistant.instruction))
        assertTrue(sara.contains(SaraPersonalAssistant.instruction))
    }
}
