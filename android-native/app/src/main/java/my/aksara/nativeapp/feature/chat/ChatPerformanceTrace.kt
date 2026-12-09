package my.aksara.nativeapp.feature.chat

import android.os.Trace
import java.util.concurrent.atomic.AtomicInteger

/** Static, opt-in system tracing only. No prompts, identifiers or provider payloads. */
internal object ChatPerformanceTrace {
    private val nextCookie = AtomicInteger()

    suspend fun <T> section(name: String, block: suspend () -> T): T {
        val enabled = runCatching { Trace.isEnabled() }.getOrDefault(false)
        if (!enabled) return block()
        val cookie = nextCookie.incrementAndGet()
        val started = runCatching { Trace.beginAsyncSection(name, cookie) }.isSuccess
        return try { block() }
        finally {
            if (started) runCatching { Trace.endAsyncSection(name, cookie) }
        }
    }
}
