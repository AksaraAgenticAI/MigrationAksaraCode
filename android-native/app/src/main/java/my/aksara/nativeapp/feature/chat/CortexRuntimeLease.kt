package my.aksara.nativeapp.feature.chat

/** Main-thread activity snapshot; no speculative Cortex service on Chat resume.
 * Stop suppresses old owners until they have all settled. A subsequent explicit
 * owner's non-empty snapshot can then establish a new foreground lease. */
internal class CortexRuntimeLease {
    var sessions = 0; private set
    var operations = 0; private set
    private var stopping = false
    val wanted: Boolean get() = !stopping && (sessions > 0 || operations > 0)
    fun update(sessions: Int, operations: Int): Boolean {
        this.sessions = sessions.coerceAtLeast(0)
        this.operations = operations.coerceAtLeast(0)
        if (this.sessions == 0 && this.operations == 0) stopping = false
        return wanted
    }
    fun stop() { stopping = sessions > 0 || operations > 0 }
}
