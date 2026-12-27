package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ChatMcpApprovalCoordinatorTest {
    private fun proposal(id:String)=McpChatTools.Approval(id,"server","endpoint","read","{}")
    @Test fun cancelledAndRepeatedDecisionsNeverAuthorizeTheNextTool()=runBlocking {
        val owner=ChatMcpApprovalCoordinator()
        val first=async(start=CoroutineStart.UNDISPATCHED){owner.await(proposal("one"))}
        assertFalse(owner.await(proposal("other")))
        first.cancelAndJoin()
        val second=async(start=CoroutineStart.UNDISPATCHED){owner.await(proposal("two"))}
        assertFalse(owner.resolve("one",true))
        assertEquals("two",owner.approval.value?.id)
        assertTrue(owner.resolve("two",false))
        assertFalse(owner.resolve("two",true))
        assertFalse(second.await())
        assertNull(owner.approval.value)
    }
    @Test fun anAgentsQuestionWaitsForItsOwnerAndForTheCardBeforeIt()=runBlocking {
        val owner=ChatMcpApprovalCoordinator(1)
        val question=proposal("agent").copy(engineering=true)
        val first=async(start=CoroutineStart.UNDISPATCHED){owner.await(question)}
        delay(50);assertEquals("agent",owner.approval.value?.id)
        val second=async(start=CoroutineStart.UNDISPATCHED){owner.await(question.copy(id="next"))}
        assertTrue(owner.resolve("agent",true));assertTrue(first.await())
        withTimeout(5_000){while(owner.approval.value?.id!="next")delay(10)}
        assertTrue(owner.resolve("next",false));assertFalse(second.await())
        val stopped=async(start=CoroutineStart.UNDISPATCHED){owner.await(question)}
        stopped.cancelAndJoin();assertNull(owner.approval.value)
    }
    @Test fun timeoutClearsThePrompt()=runBlocking {
        val owner=ChatMcpApprovalCoordinator(1)
        assertFalse(owner.await(proposal("expired")))
        assertFalse(owner.resolve("expired",true))
        assertNull(owner.approval.value)
    }
}
