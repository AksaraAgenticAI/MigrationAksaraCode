package my.aksara.nativeapp.feature.dive

/**
 * Dive Deeper's platform-neutral execution contract.
 *
 * This does NOT grant permissions, inspect another app, or execute gestures.
 * Android adapters must authenticate the actual active session and permission
 * state before passing actions to the executor. The model never authorizes itself.
 */
internal enum class DivePhase {
    IDLE, OBSERVING, PLANNING, AWAITING_CONFIRMATION, EXECUTING, VERIFYING,
    COMPLETED, FAILED, CANCELLED, PAUSED
}

internal enum class DiveActionKind {
    OBSERVE, OPEN_APP, BACK, TAP, LONG_PRESS, SWIPE, SCROLL, TYPE_TEXT,
    SEND_MESSAGE, SUBMIT_FORM, DELETE_CONTENT, PURCHASE, CHANGE_SYSTEM_SETTING, DRAG
}

internal data class DiveProposedAction(
    val kind: DiveActionKind,
    val targetDescription: String,
    val observationRevision: Long,
    val actionId: String,
)

/**
 * A confirmation is bound to one action and one observation revision.
 * A new screen observation invalidates any previously approved target.
 */
internal data class DiveApproval(
    val actionId: String,
    val observationRevision: Long,
)

internal enum class DiveDecision { ALLOW, NEED_CONFIRMATION, STALE_OBSERVATION, INVALID_ACTION }

internal object DiveExecutionPolicy {
    private val sensitive = setOf(
        // Screen labels and model categories are untrusted: an ordinary TAP can send,
        // buy or delete. Unknown mutations always require local approval; explicit ordinary app launches are bound locally.
        DiveActionKind.TAP, DiveActionKind.LONG_PRESS, DiveActionKind.TYPE_TEXT, DiveActionKind.DRAG,
        DiveActionKind.SEND_MESSAGE,
        DiveActionKind.SUBMIT_FORM,
        DiveActionKind.DELETE_CONTENT,
        DiveActionKind.PURCHASE,
        DiveActionKind.CHANGE_SYSTEM_SETTING,
    )

    fun decide(
        action: DiveProposedAction,
        currentObservationRevision: Long,
        approval: DiveApproval? = null,
    ): DiveDecision {
        if (action.actionId.isBlank() || action.targetDescription.isBlank() ||
            action.observationRevision < 0 || currentObservationRevision < 0
        ) return DiveDecision.INVALID_ACTION
        if (action.observationRevision != currentObservationRevision) {
            return DiveDecision.STALE_OBSERVATION
        }
        if (action.kind in sensitive &&
            (approval?.actionId != action.actionId ||
                approval?.observationRevision != currentObservationRevision)
        ) return DiveDecision.NEED_CONFIRMATION
        return DiveDecision.ALLOW
    }
}

/**
 * A monotonic generation prevents late asynchronous callbacks from reviving a
 * cancelled task. It is not a replacement for coroutine/job cancellation.
 */
internal data class DiveSession(
    val generation: Long = 0,
    val phase: DivePhase = DivePhase.IDLE,
) {
    val isActive: Boolean get() = phase != DivePhase.IDLE && phase != DivePhase.CANCELLED
    val taskRunning: Boolean get() = phase in setOf(DivePhase.PLANNING,
        DivePhase.AWAITING_CONFIRMATION, DivePhase.EXECUTING, DivePhase.VERIFYING, DivePhase.PAUSED)
    fun begin() = copy(generation = generation + 1, phase = DivePhase.OBSERVING)
    fun cancel() = copy(generation = generation + 1, phase = DivePhase.CANCELLED)
    fun accept(expectedGeneration: Long, next: DivePhase): DiveSession {
        if (expectedGeneration != generation || !isActive) return this
        if (next == DivePhase.EXECUTING && phase !in setOf(
                DivePhase.PLANNING, DivePhase.AWAITING_CONFIRMATION
            )
        ) return this
        return copy(phase = next)
    }
}
