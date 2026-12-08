package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import my.aksara.nativeapp.core.storage.Message
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatCoreBoundaryTest {
    private fun approval(id: String) = McpChatTools.Approval(id, "server", "endpoint", "tool", "{}")

    @Test fun approvalIsBoundToRequestIdAndClearedAfterDecision() = runTest {
        val owner = ChatMcpApprovalCoordinator()
        val pending = async { owner.await(approval("a")) }
        runCurrent()
        assertEquals("a", owner.approval.value?.id)
        owner.resolve("wrong", true)
        runCurrent()
        assertFalse(pending.isCompleted)
        owner.resolve("a", true)
        assertTrue(pending.await())
        assertNull(owner.approval.value)
        val denied = async { owner.await(approval("b")) }
        runCurrent()
        owner.resolve("b", false)
        assertFalse(denied.await())
        assertNull(owner.approval.value)
    }

    @Test fun approvalTimeoutAndCancellationFailClosed() = runTest {
        val owner = ChatMcpApprovalCoordinator(timeoutMs = 100)
        val timed = async { owner.await(approval("timeout")) }
        runCurrent()
        advanceTimeBy(101)
        assertFalse(timed.await())
        assertNull(owner.approval.value)
        val cancelled = async { owner.await(approval("cancel")) }
        runCurrent()
        cancelled.cancelAndJoin()
        assertNull(owner.approval.value)
        val next = async { owner.await(approval("next")) }
        runCurrent()
        owner.resolve("cancel", true)
        runCurrent()
        assertFalse(next.isCompleted)
        owner.resolve("next", true)
        assertTrue(next.await())
    }

    @Test fun fingerprintPreservesOrderedCanonicalIdentity() {
        val a = Message("a", "user", "hello")
        val b = Message("b", "assistant", "world")
        val baseline = ChatContextFingerprint.compute(listOf(a, b))
        assertEquals(64, baseline.length)
        assertEquals(baseline, ChatContextFingerprint.compute(listOf(a, b.copy(model = "other"))))
        for (changed in listOf(a.copy(id = "z"), a.copy(role = "assistant"),
            a.copy(text = "different"), a.copy(incomplete = true))) {
            assertNotEquals(baseline, ChatContextFingerprint.compute(listOf(changed, b)))
        }
        assertNotEquals(baseline, ChatContextFingerprint.compute(listOf(b, a)))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", ChatContextFingerprint.compute(emptyList()))
    }

    @Test fun stateAndLifecycleDefaultsRemainCompatible() {
        val state = ChatState()
        assertFalse(state.loaded)
        assertFalse(state.busy)
        assertTrue(state.memoryEnabled)
        assertEquals("adaptive", state.mode)
        assertEquals("idle", state.responsePhase)
        assertEquals("Mencari ingatan sesi setempat", ChatResponseLifecycle.label("recall"))
        assertEquals("", ChatResponseLifecycle.label("unknown"))
    }
}
