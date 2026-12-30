package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test

class NativeEmbeddingWorkTest {
    @Test fun timedOutQueryRetainsLeaseAndRetirementWaitsWithoutBlockingCaller()=runBlocking{
        val owner=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val cleanup=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val lease=Mutex()
        val retirement=NativeEmbeddingRetirement(lease,cleanup)
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        val closed=CountDownLatch(1)
        val count=AtomicInteger()
        try{
            val request=async{awaitOptionalLocalWork(owner,150L){
                lease.withLock{
                    entered.countDown()
                    release.await() // deliberately non-cooperative like native ONNX
                    "late"
                }
            }}
            assertTrue(withContext(Dispatchers.IO){entered.await(2,TimeUnit.SECONDS)})
            val started=System.nanoTime()
            assertNull(withTimeout(2_000){request.await()})
            val elapsed=(System.nanoTime()-started)/1_000_000
            assertTrue("Timed out caller waited ${elapsed}ms",elapsed<1_000)
            assertTrue(lease.isLocked)
            retirement.request{count.incrementAndGet();closed.countDown()}
            retirement.request{count.incrementAndGet()}
            assertTrue(retirement.pending)
            assertEquals(1L,closed.count)
            assertFalse(lease.tryLock())
            // Cancellation of the ViewModel owner cannot suppress independent cleanup.
            owner.cancel()
            release.countDown()
            assertTrue(withContext(Dispatchers.IO){closed.await(2,TimeUnit.SECONDS)})
            withTimeout(2_000){while(retirement.pending)yield()}
            assertEquals(1,count.get())
            assertTrue(lease.tryLock());lease.unlock()
        }finally{release.countDown();owner.cancel();cleanup.cancel()}
    }
    @Test fun requiredDocumentRankWaitsForLeaseAndFinishesBeyondOptionalBudget()=runBlocking{
        val owner=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val lease=Mutex()
        lease.lock()
        try{
            val requested=async{
                awaitOwnedLocalWork(owner){
                    lease.withLock{
                        // Required admitted work exceeds the optional 1.5s budget.
                        delay(1_650)
                        listOf("first","second","third")
                    }
                }
            }
            delay(100)
            assertFalse(requested.isCompleted)
            lease.unlock()
            assertEquals(listOf("first","second","third"),withTimeout(5_000){requested.await()})
        }finally{if(lease.isLocked)lease.unlock();owner.cancel()}
    }

    @Test fun documentStopReleasesWaiterButNotBlockingNativeLease()=runBlocking{
        val owner=CoroutineScope(SupervisorJob()+Dispatchers.IO)
        val lease=Mutex()
        val entered=CountDownLatch(1)
        val release=CountDownLatch(1)
        try{
            val caller=async{
                awaitOwnedLocalWork(owner){
                    lease.withLock{entered.countDown();release.await();"late"}
                }
            }
            assertTrue(withContext(Dispatchers.IO){entered.await(2,TimeUnit.SECONDS)})
            withTimeout(1_000){caller.cancelAndJoin()}
            assertTrue(lease.isLocked)
            release.countDown()
            withTimeout(2_000){lease.withLock{assertTrue(caller.isCancelled)}}
        }finally{release.countDown();owner.cancel()}
    }

}
