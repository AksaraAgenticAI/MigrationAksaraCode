package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class AdaptiveDiagnosticIntentTest {
    @Test fun orderedCommandsReuseNativeProviderHealth(){
        listOf("uji adaptive ai aksara","UJI ADAPTIVE AI AKSARA","uji adsptive ai aksara",
            "uji adaptve ai aksra","tolong uji adaptive ai aksara!","uji   adaptive ai aksara",
            "uji adpative ai aksara").forEach{ command->
            assertTrue(command,AdaptiveDiagnosticIntent.matches(command))
            val request=NativeToolRouter.explicit(command)
            assertEquals(command,NativeToolRouter.Tool.PROVIDER_HEALTH,request?.tool)
            assertTrue(command,request?.refresh==true)
        }
    }
    @Test fun ordinaryChatNeverStartsUnifiedDiagnostics(){
        listOf("aksara adaptive ai tu apa","macam mana nak uji adaptive ai aksara?",
            "jangan uji adaptive ai aksara","uji aksara adaptive ai","uji adaptive ai aksara?",
            "\"uji adaptive ai aksara\"","uji adaptive ai aksara dan terangkan",
            "uji adaptive aksara","uji nararouter","uji adaptive ai").forEach{
            assertFalse(it,AdaptiveDiagnosticIntent.matches(it))
        }
    }
}
