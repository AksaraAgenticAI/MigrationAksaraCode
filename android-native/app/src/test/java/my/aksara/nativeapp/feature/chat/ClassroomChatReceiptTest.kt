package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Test
import org.junit.Assert.*

class ClassroomChatReceiptTest{
    @Test fun onlyCompletedAdjacentReplyMatches(){
        val prompt="classroom request token"
        val user=Message("u","user",prompt)
        val answer=Message("a","assistant","JSON response")
        val unrelated=listOf(Message("u2","user","Other"),Message("a2","assistant","Other response"))
        assertEquals(answer.text,matchingClassroomReply(listOf(user,answer)+unrelated,prompt))
        assertEquals("",matchingClassroomReply(unrelated,prompt))
        assertEquals("",matchingClassroomReply(listOf(user,answer.copy(incomplete=true)),prompt))
        assertEquals("",matchingClassroomReply(listOf(user,answer.copy(failureClass="partial")),prompt))
        assertEquals("",matchingClassroomReply(listOf(user,answer.copy(researchStatus="native_partial")),prompt))
        assertEquals("",matchingClassroomReply(listOf(user)+unrelated,prompt))
    }
}
