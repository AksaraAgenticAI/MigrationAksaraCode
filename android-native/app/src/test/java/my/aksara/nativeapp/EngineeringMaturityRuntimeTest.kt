package my.aksara.nativeapp

import kotlinx.coroutines.*
import my.aksara.nativeapp.core.network.ChatFailurePolicy
import my.aksara.nativeapp.core.network.NativeInferenceScheduler
import my.aksara.nativeapp.core.network.NativeCognitivePlan
import org.junit.Assert.*
import org.junit.Test

class EngineeringMaturityRuntimeTest {
    @Test fun parsesRetryAfterWithoutReplaying() {
        assertEquals(30L,ChatFailurePolicy.retrySeconds("30"))
        assertEquals(60L,ChatFailurePolicy.retrySeconds("Thu, 1 Jan 1970 00:01:00 GMT",0))
        assertNull(ChatFailurePolicy.retrySeconds("-5"))
        assertNull(ChatFailurePolicy.retrySeconds("not a date"))
        assertTrue(ChatFailurePolicy.recovery(429).contains("rate limit"))
    }
    @Test fun planningReadsNoWording() {
        // Search, URL reads and tools are never decided from phrases: the plan carries owner mode and size only.
        val plan=NativeCognitivePlan.plan("cari sumber awam: sejarah https://example.org/page","low")
        assertEquals("direct",plan.reasoning)
        assertEquals(1600,plan.budget)
    }
    @Test fun constrainedInferenceDoesNotLeakPermitOnCancellation()=runBlocking {
        NativeInferenceScheduler.configure{1}
        try {
            coroutineScope {
                val entered=CompletableDeferred<Unit>()
                val first=launch {
                    NativeInferenceScheduler.run{entered.complete(Unit);awaitCancellation()}
                }
                withTimeout(2000){entered.await()}
                val secondEntered=CompletableDeferred<Unit>()
                val second=launch{NativeInferenceScheduler.run{secondEntered.complete(Unit)}}
                yield()
                assertFalse(secondEntered.isCompleted)
                second.cancelAndJoin()
                first.cancelAndJoin()
                withTimeout(2000){NativeInferenceScheduler.run{assertEquals(1,NativeInferenceScheduler.activeCount.value)}}
                assertEquals(0,NativeInferenceScheduler.activeCount.value)
            }
        } finally { NativeInferenceScheduler.configure{2} }
    }
}
