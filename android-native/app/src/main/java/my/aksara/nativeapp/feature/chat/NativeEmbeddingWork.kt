package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * Optional native ONNX calls may finish after cancellation because they are blocking.
 * Run them under the existing owner scope, not the foreground turn's structured
 * child scope. The caller stops awaiting at its budget; a busy index retains its
 * lock until the actual native operation unwinds, so nothing is concurrently mutated.
 */
internal suspend fun <T> awaitOptionalLocalWork(owner:CoroutineScope,budgetMs:Long,block:suspend ()->T):T? {
    if(budgetMs<=0)return null
    val work=owner.async(Dispatchers.IO){block()}
    return try{withTimeoutOrNull(budgetMs){work.await()}}
    finally{work.cancel()}
}

/** Required native ranking has no new deadline. Cancellation releases the
 * foreground waiter immediately, while the native owner keeps its lease until
 * the blocking call returns and its coroutine finally completes. */
internal suspend fun <T> awaitOwnedLocalWork(owner:CoroutineScope,block:suspend ()->T):T {
    val work=owner.async(Dispatchers.IO){block()}
    return try{work.await()}
    finally{work.cancel()}
}

/** Retirement of a native owner cannot be synchronous on a UI thread.
 * The same lease that protects native calls protects their close; a queued
 * close withdraws new work before waiting for a blocking JNI call to finish. */
internal class NativeEmbeddingRetirement(private val lease:Mutex, private val owner:CoroutineScope) {
    private val requested=MutableStateFlow(false)
    val pending:Boolean get()=requested.value
    suspend fun awaitIdle(){requested.first{!it}}

    fun request(close:()->Unit) {
        if(!requested.compareAndSet(false,true))return
        owner.launch(Dispatchers.IO) {
            try { lease.withLock { close() } }
            finally { requested.value=false }
        }
    }
}
