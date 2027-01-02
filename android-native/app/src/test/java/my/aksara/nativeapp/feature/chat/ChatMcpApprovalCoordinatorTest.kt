package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ChatMcpApprovalCoordinatorTest {
    private fun proposal(id:String)=McpChatTools.Approval(id,"server","endpoint","read","{}")
    @Test fun cancelledAndRepeatedDecisionsNeverAuthorizeTheNextTool()=runBlocking {
        val owner=ChatMcpApprovalCoordinator()
        val first=async(start=CoroutineStart.UNDISPATCHED){owner.await(proposal("one"))}
        assertEquals(ApprovalChoice.DENY,owner.await(proposal("other")))
        first.cancelAndJoin()
        val second=async(start=CoroutineStart.UNDISPATCHED){owner.await(proposal("two"))}
        assertFalse(owner.resolve("one",ApprovalChoice.ONCE))
        assertEquals("two",owner.approval.value?.id)
        assertTrue(owner.resolve("two",ApprovalChoice.DENY))
        assertFalse(owner.resolve("two",ApprovalChoice.ONCE))
        assertEquals(ApprovalChoice.DENY,second.await())
        assertNull(owner.approval.value)
    }
    @Test fun anAgentsQuestionWaitsForItsOwnerAndForTheCardBeforeIt()=runBlocking {
        val owner=ChatMcpApprovalCoordinator(1)
        val question=proposal("agent").copy(engineering=true)
        val first=async(start=CoroutineStart.UNDISPATCHED){owner.await(question)}
        delay(50);assertEquals("agent",owner.approval.value?.id)
        val second=async(start=CoroutineStart.UNDISPATCHED){owner.await(question.copy(id="next"))}
        assertTrue(owner.resolve("agent",ApprovalChoice.ONCE));assertEquals(ApprovalChoice.ONCE,first.await())
        withTimeout(5_000){while(owner.approval.value?.id!="next")delay(10)}
        assertTrue(owner.resolve("next",ApprovalChoice.DENY));assertEquals(ApprovalChoice.DENY,second.await())
        val stopped=async(start=CoroutineStart.UNDISPATCHED){owner.await(question)}
        stopped.cancelAndJoin();assertNull(owner.approval.value)
    }
    @Test fun timeoutClearsThePrompt()=runBlocking {
        val owner=ChatMcpApprovalCoordinator(1)
        assertEquals(ApprovalChoice.DENY,owner.await(proposal("expired")))
        assertFalse(owner.resolve("expired",ApprovalChoice.ONCE))
        assertNull(owner.approval.value)
    }
    @Test fun alwaysIsTakenOnlyWhereItWasOffered()=runBlocking {
        val owner=ChatMcpApprovalCoordinator()
        val plain=async(start=CoroutineStart.UNDISPATCHED){owner.await(proposal("connector"))}
        assertFalse(owner.resolve("connector",ApprovalChoice.ALWAYS))
        assertEquals("connector",owner.approval.value?.id)
        owner.resolve("connector",ApprovalChoice.DENY);plain.await()
        val agent=async(start=CoroutineStart.UNDISPATCHED){owner.await(proposal("agent").copy(engineering=true,always=true))}
        assertTrue(owner.resolve("agent",ApprovalChoice.ALWAYS))
        assertEquals("always",agent.await().wire)
    }
}
