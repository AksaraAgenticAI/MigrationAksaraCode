package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

class HumanExperiencePolicyTest {
    private val user=Message("u","user","Question")
    private val assistant=Message("a","assistant","",incomplete=true)
    @Test fun undoOnlyOwnsEarlyExactUnfinishedTurn(){
        val offer=SentTurnUndo("r","u","a",6000L)
        val state=ChatState(messages=listOf(user,assistant),busy=true,responsePhase="connecting")
        assertTrue(offer.available(state,5999L))
        assertFalse(offer.available(state,6000L))
        assertFalse(offer.available(state.copy(messages=listOf(user,assistant.copy(text="Partial"))),100L))
        assertFalse(offer.available(state.copy(executionTools=mapOf("tool" to "running")),100L))
        assertFalse(offer.available(state.copy(responsePhase="native_tool"),100L))
        assertFalse(offer.available(state.copy(messages=listOf(user,assistant.copy(id="other"))),100L))
    }
    @Test fun pairRemovalPreservesOtherSessionsAndRejectsCompletedOrForeignTail(){
        val earlier=Message("prior","user","Earlier")
        val other=Message("other","user","Other")
        val archive=listOf(earlier,user,assistant,other)
        val plan=planSentTurnRemoval(archive,listOf("prior","other"),"u","a")!!
        assertEquals(listOf(earlier,other),plan.archive)
        assertEquals(listOf("prior","other"),plan.starts)
        assertNull(planSentTurnRemoval(listOf(user,assistant.copy(incomplete=false)),listOf("u"),"u","a"))
        assertNull(planSentTurnRemoval(archive,listOf("prior","other"),"u","other"))
        assertEquals(emptyList<Message>(),planSentTurnRemoval(listOf(user,assistant),listOf("u"),"u","a")!!.archive)
    }
    @Test fun noticeDeadlineIsMonotonic(){
        val notice=WorkspaceNotice(WorkspaceNoticeKind.SESSION_RESTORED,6000L)
        assertEquals(5000L,notice.remaining(1000L))
        assertEquals(0L,notice.remaining(6001L))
    }
}
