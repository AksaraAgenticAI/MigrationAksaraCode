package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One local generative or speech inference allocation at a time. */
internal object GlobalModelExecution {
    private val execution=Mutex()
    suspend fun <T> run(block:suspend ()->T):T=execution.withLock{block()}
}
