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
        owner.resolve("wrong", ApprovalChoice.ONCE)
        runCurrent()
        assertFalse(pending.isCompleted)
        owner.resolve("a", ApprovalChoice.ONCE)
        assertEquals(ApprovalChoice.ONCE, pending.await())
        assertNull(owner.approval.value)
        val denied = async { owner.await(approval("b")) }
        runCurrent()
        owner.resolve("b", ApprovalChoice.DENY)
        assertEquals(ApprovalChoice.DENY, denied.await())
        assertNull(owner.approval.value)
    }

    @Test fun approvalTimeoutAndCancellationFailClosed() = runTest {
        val owner = ChatMcpApprovalCoordinator(timeoutMs = 100)
        val timed = async { owner.await(approval("timeout")) }
        runCurrent()
        advanceTimeBy(101)
        assertEquals(ApprovalChoice.DENY, timed.await())
        assertNull(owner.approval.value)
        val cancelled = async { owner.await(approval("cancel")) }
        runCurrent()
        cancelled.cancelAndJoin()
        assertNull(owner.approval.value)
        val next = async { owner.await(approval("next")) }
        runCurrent()
        owner.resolve("cancel", ApprovalChoice.ONCE)
        runCurrent()
        assertFalse(next.isCompleted)
        owner.resolve("next", ApprovalChoice.ONCE)
        assertEquals(ApprovalChoice.ONCE, next.await())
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

    @Test fun fingerprintRetainsExactByteFormatAndChecksCancellation() {
        val rows = listOf(Message("a","user","你好 🌹"),Message("b","assistant","Melayu",incomplete=true))
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        rows.forEach { row ->
            digest.update(row.id.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(row.role.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(row.text.toByteArray(Charsets.UTF_8))
            digest.update(if(row.incomplete) 1.toByte() else 0.toByte())
        }
        var visited=0
        assertEquals(digest.digest().joinToString("") { "%02x".format(it) },
            ChatContextFingerprint.compute(rows) { visited++ })
        assertEquals(rows.size,visited)
        try {
            ChatContextFingerprint.compute(rows) { throw kotlinx.coroutines.CancellationException("fixture") }
            fail("Cancellation must propagate")
        } catch (_: kotlinx.coroutines.CancellationException) {}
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
