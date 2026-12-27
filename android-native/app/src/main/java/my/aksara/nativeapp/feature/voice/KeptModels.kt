package my.aksara.nativeapp.feature.voice

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Models that are slow to open stay open between two uses: at most [max], and none once nothing was asked for [idleMs].
 * One use at a time. A model that failed is closed and never used again.
 */
internal class KeptModels<K, V>(private val max: Int, private val idleMs: Long, private val scope: CoroutineScope, private val close: (V) -> Unit) {
    private val open = LinkedHashMap<K, V>(4, .75f, true)
    private var idle: Job? = null
    /** Counts the uses. A quiet time that ended while a use held the lock can no longer be cancelled, so it says whose it was. */
    private var uses = 0L

    @Synchronized fun <T> use(key: K, load: () -> V, work: (V) -> T): T {
        idle?.cancel()
        val mine = ++uses
        try {
            val model = open[key] ?: run {
                // Room is made first, so that no more than [max] are ever in memory.
                while (open.size >= max) drop(open.keys.first())
                load().also { open[key] = it }
            }
            return try { work(model) } catch (failure: Throwable) { drop(key); throw failure }
        } finally {
            if (open.isNotEmpty()) idle = scope.launch { delay(idleMs); releaseAfter(mine) }
        }
    }
    @Synchronized private fun releaseAfter(use: Long) { if (use == uses) release() }
    private fun drop(key: K) { open.remove(key)?.let { runCatching { close(it) } } }
    @Synchronized fun release() { open.keys.toList().forEach(::drop) }
}
