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
        assertTrue(ChatFailurePolicy.recovery(429).contains("had kadar"))
    }
    @Test fun planningReadsNoWordingOnlyProtocolFacts() {
        assertTrue(NativeCognitivePlan.requestsUrlRead("https://example.org/page"))
        assertFalse(NativeCognitivePlan.requestsUrlRead("tolong baca https://example.org/page"))
        assertEquals("sejarah",NativeCognitivePlan.explicitPublicQuery("cari sumber awam: sejarah"))
        assertNull(NativeCognitivePlan.explicitPublicQuery("cari sumber awam: https://example.org"))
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
    @Test fun queuedForegroundWinsBeforeMaintenance()=runBlocking {
        NativeInferenceScheduler.configure{1}
        try{
            val entered=kotlinx.coroutines.CompletableDeferred<Unit>()
            val release=kotlinx.coroutines.CompletableDeferred<Unit>()
            val order=mutableListOf<String>()
            val first=launch(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED){
                NativeInferenceScheduler.run{entered.complete(Unit);release.await()}
            }
            entered.await()
            val maintenance=launch(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED){NativeInferenceScheduler.runMaintenance{order.add("maintenance")}}
            val chat=launch(start=kotlinx.coroutines.CoroutineStart.UNDISPATCHED){NativeInferenceScheduler.run{order.add("chat")}}
            release.complete(Unit)
            withTimeout(2000){first.join();chat.join();maintenance.join()}
            assertEquals(listOf("chat","maintenance"),order)
        }finally{NativeInferenceScheduler.configure{2}}
    }
}
