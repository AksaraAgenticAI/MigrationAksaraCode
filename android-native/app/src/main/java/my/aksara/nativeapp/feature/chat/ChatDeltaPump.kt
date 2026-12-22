package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs [produce], whose callback may fire on any thread, and delivers every accepted delta in order on the calling
 * chat coroutine. Text that was accepted before a cancellation or failure is still handed to [salvage], so Stop keeps
 * what the user could already have seen.
 */
internal suspend fun <T> pumpDeltas(
    deliver: (String) -> Unit,
    salvage: (String) -> Unit,
    produce: suspend (emit: (String) -> Unit) -> T,
): T {
    val deltas = Channel<String>(Channel.UNLIMITED)
    return coroutineScope {
        val consumer = launch { for (delta in deltas) deliver(delta) }
        try {
            produce { deltas.trySend(it) }
        } finally {
            deltas.close()
            withContext(NonCancellable) {
                consumer.join()
                // A cancelled consumer may leave accepted text in the channel. Drain only after it has joined.
                while (true) salvage(deltas.tryReceive().getOrNull() ?: break)
            }
        }
    }
}
