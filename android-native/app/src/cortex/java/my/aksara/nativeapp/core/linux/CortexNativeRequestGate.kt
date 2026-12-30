package my.aksara.nativeapp.core.linux

import java.util.concurrent.atomic.AtomicBoolean

/** A one-shot in-memory capability for a visible guest request. The guest never receives this object. */
internal class CortexNativeRequestGate(
    val owner: Any, private val issuedAt: Long, private val timeoutMillis: Long = 45_000L,
) {
    private val consumed = AtomicBoolean(false)

    fun current(visibleOwner: Any, now: Long, foreground: Boolean, waiting: Boolean): Boolean =
        !consumed.get() && owner === visibleOwner && foreground && waiting &&
            now >= issuedAt && now - issuedAt < timeoutMillis

    /** Recheck at the actual action boundary, not just when a modal was displayed. */
    fun approve(visibleOwner: Any, now: Long, foreground: Boolean, waiting: Boolean): Boolean =
        current(visibleOwner, now, foreground, waiting) && consumed.compareAndSet(false, true)

    fun cancel(): Boolean = consumed.compareAndSet(false, true)

    companion object {
        // Read-only hardware/runtime metadata preserves the existing direct command workflow.
        fun requiresOwner(action: String): Boolean = action !in setOf("status", "battery", "storage")
    }
}
