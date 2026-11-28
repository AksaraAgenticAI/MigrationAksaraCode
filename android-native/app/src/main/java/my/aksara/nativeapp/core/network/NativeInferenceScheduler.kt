package my.aksara.nativeapp.core.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Shared Native inference lane; no task execution engine and no shared chat state. */
internal object NativeInferenceScheduler {
    private val permits=Semaphore(2)
    private val active=MutableStateFlow(0)
    val activeCount=active.asStateFlow()
    suspend fun <T> run(block:suspend ()->T):T = permits.withPermit {
        active.update{it+1}
        try{block()}finally{active.update{(it-1).coerceAtLeast(0)}}
    }
}
