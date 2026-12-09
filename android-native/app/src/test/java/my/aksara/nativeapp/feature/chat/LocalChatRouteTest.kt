package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class LocalChatRouteTest {
    @Test fun explicitLocalPrefixFailsClosedAcrossHistoryEvenWithoutAnswer(){
        assertTrue(LocalChatRoute.requested(" /LOCAL hello"))
        assertEquals("hello",LocalChatRoute.question(" /LOCAL hello"))
        assertTrue(LocalChatRoute.requested("/local"))
        assertFalse(LocalChatRoute.requested("/localhost"))
        val user=Message("u","user","/local private question")
        val answer=Message("a","assistant","private reply",provider="aksara_local",model=LocalChatRoute.MODEL)
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user)).isEmpty())
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user,answer)).isEmpty())
        assertTrue(NativeEpisodicMemory.cloudHistory(listOf(user,answer.copy(incomplete=true,provider=null,model=null))).isEmpty())
    }

    @Test fun localContextReusesCompletedConversationAndExcludesDiagnostics(){
        val rows=listOf(
            Message("u1","user","Kotlin coroutine"),
            Message("a1","assistant","Kotlin structured scope"),
            Message("u2","user","/local Kotlin follow-up"),
            Message("a2","assistant","Local Kotlin detail",provider="aksara_local",model=LocalChatRoute.MODEL),
            Message("u3","user","status peranti"),
            Message("a3","assistant","PRIVATE DEVICE DIAGNOSTIC",provider="aksara_local",model="native-ecosystem-v1"))
        val prompt=LocalChatRoute.prompt("Kotlin question",rows,"owner note",false)
        assertTrue(prompt.contains("Local Kotlin detail"))
        assertTrue(prompt.contains("Kotlin structured scope"))
        assertFalse(prompt.contains("PRIVATE DEVICE DIAGNOSTIC"))
        assertFalse(prompt.contains("owner note"))
        assertTrue(prompt.endsWith("Kotlin question"))
        assertTrue(LocalChatRoute.prompt("Kotlin question",rows,"owner note",true).contains("owner note"))
    }
}
