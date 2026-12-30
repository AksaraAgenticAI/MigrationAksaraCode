package my.aksara.nativeapp.feature.dive

/**
 * Write-only input receipt. Android event metadata can show that the exact editor changed, never
 * that its current contents equal the requested string. The actual draft is owner-reviewed before send.
 */
internal data class DiveInputProof(
    val generation: Long,
    val actionId: String,
    val fieldKey: String,
    val screen: DiveScreen,
    val changeObserved: Boolean,
)

internal data class DiveDraft(val proof: DiveInputProof, val intendedText: String)

internal data class DiveTextChangedSignal(
    val generation: Long,
    val packageName: String,
    val windowId: Int,
    val fieldKey: String?,
    val eventUptimeMs: Long,
    val exactSource: Boolean,
)

internal enum class DiveInputEventResult { IGNORED, OBSERVED, INVALIDATED }

/** Service-local transient metadata for one device dispatch, never a second task/session controller. */
internal class DiveInputTracker {
    private data class Ticket(
        val generation: Long,
        val actionId: String,
        val packageName: String,
        val windowId: Int,
        val fieldKey: String,
        val startedAt: Long,
    )
    private var ticket: Ticket? = null
    private var accepted = false
    private var changed = false
    private var invalidated = false
    private var sealed: DiveInputProof? = null

    val generation: Long? get() = ticket?.generation
    val fieldKey: String? get() = ticket?.fieldKey

    fun arm(bound: DiveBoundAction, uptimeMs: Long): Boolean {
        val element = bound.element ?: return false
        val key = element.stableKey.takeIf { it.isNotBlank() } ?: return false
        if (bound.command.kind != DiveActionKind.TYPE_TEXT || !element.uniqueEditable) return false
        clear()
        ticket = Ticket(bound.generation, bound.actionId, bound.screen.packageName,
            bound.screen.windowId, key, uptimeMs)
        return true
    }

    fun markAccepted(bound: DiveBoundAction, value: Boolean) {
        if (matches(bound)) {
            if (!value) clear() else accepted = true
        }
    }

    fun onTextChanged(signal: DiveTextChangedSignal): DiveInputEventResult {
        val current = ticket ?: return DiveInputEventResult.IGNORED
        if (signal.generation != current.generation || signal.packageName != current.packageName ||
            signal.windowId != current.windowId || signal.eventUptimeMs < current.startedAt || invalidated)
            return DiveInputEventResult.IGNORED
        if (!signal.exactSource || signal.fieldKey != current.fieldKey || sealed != null) {
            invalidated = true
            return DiveInputEventResult.INVALIDATED
        }
        // Multiple updates before the owner-review snapshot may be one Android edit operation.
        // They prove only that the field changed, not its resulting value.
        changed = true
        return DiveInputEventResult.OBSERVED
    }

    fun observed(bound: DiveBoundAction): Boolean = matches(bound) && accepted && changed && !invalidated

    fun seal(bound: DiveBoundAction, screen: DiveScreen): DiveInputProof? {
        if (!matches(bound) || !accepted || invalidated || sealed != null) return null
        val current = ticket ?: return null
        if (!sameEditor(current, screen)) return null
        return DiveInputProof(current.generation, current.actionId, current.fieldKey, screen, changed)
            .also { sealed = it }
    }

    fun current(proof: DiveInputProof, screen: DiveScreen): Boolean {
        val current = ticket ?: return false
        return accepted && !invalidated && sealed == proof && screen == proof.screen && sameEditor(current, screen)
    }

    fun clear() {
        ticket = null
        accepted = false
        changed = false
        invalidated = false
        sealed = null
    }

    private fun matches(bound: DiveBoundAction): Boolean =
        ticket?.let { it.generation == bound.generation && it.actionId == bound.actionId &&
            it.packageName == bound.screen.packageName && it.windowId == bound.screen.windowId &&
            it.fieldKey == bound.element?.stableKey } == true

    private fun sameEditor(current: Ticket, screen: DiveScreen): Boolean =
        !screen.protectedSurface && current.packageName == screen.packageName && current.windowId == screen.windowId &&
            screen.elements.count { it.editable && it.uniqueEditable && it.stableKey == current.fieldKey } == 1
}
