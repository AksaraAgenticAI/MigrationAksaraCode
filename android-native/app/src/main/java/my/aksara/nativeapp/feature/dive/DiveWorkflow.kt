package my.aksara.nativeapp.feature.dive

import my.aksara.nativeapp.core.network.NativeSensitiveInput
import java.util.Locale

/** A snapshot contains semantic metadata only. Node identity, window and bounds stay on this device. */
internal data class DiveScreen(
    val packageName: String = "",
    val windowId: Int = -1,
    val elements: List<DiveElement> = emptyList(),
    val protectedSurface: Boolean = false,
) {
    // Adapted from Freedive AgentScreen.kt (MIT, Larry Wang; 231a5fb9155ac2b49ae3afd0502310d77be811e8):
    // one index against one snapshot, checking the item's own index as well as its position.
    fun item(index: Int): DiveElement? = elements.getOrNull(index)?.takeIf { it.index == index }
}

internal enum class DiveDirection { FORWARD, BACKWARD }

internal sealed interface DivePlan {
    data class Action(
        val kind: DiveActionKind,
        val index: Int? = null,
        val app: String? = null,
        val text: String? = null,
        val direction: DiveDirection? = null,
    ) : DivePlan
    data class RequestVisual(val reason: String) : DivePlan
    data class Wait(val reason: String) : DivePlan
    data class Finish(val completed: Boolean, val message: String,
        val evidence: List<DiveEvidenceRef> = emptyList()) : DivePlan
}

internal data class DivePlannerInput(
    val goal: String,
    val screen: DiveScreen,
    val receipts: List<DiveActionReceipt>,
    val prior: DivePriorContext? = null,
    val assessmentOnly: Boolean = false,
)

internal fun interface DivePlanner {
    suspend fun next(input: DivePlannerInput): DivePlan
}

internal data class DiveLaunchTarget(val packageName: String, val label: String, val activityName: String)

/** Immutable local binding. Neither a planner response nor a screen label can authorize dispatch. */
internal data class DiveBoundAction(
    val generation: Long,
    val revision: Long,
    val actionId: String,
    val screen: DiveScreen,
    val command: DivePlan.Action,
    val element: DiveElement?,
    val launch: DiveLaunchTarget?,
    val description: String,
    val draft: DiveDraft? = null,
) {
    val proposed: DiveProposedAction get() =
        DiveProposedAction(command.kind, description, revision, actionId)
}

internal data class DivePendingApproval(
    val generation: Long,
    val revision: Long,
    val actionId: String,
    val description: String,
)

internal enum class DiveDispatch { ACCEPTED, REJECTED, STALE, BLOCKED }

internal data class DiveActionReceipt(
    val step: Int,
    val description: String,
    val outcome: String,
    val kind: DiveActionKind,
    val accepted: Boolean,
    val screenChanged: Boolean,
    val inputChangeObserved: Boolean = false,
    val inputAcceptedForReview: Boolean = false,
    val targetLabel: String = "",
    val semanticRole: String = "",
    val observedEvidence: Set<DiveObservationEvidence> = buildSet {
        if (screenChanged) add(DiveObservationEvidence.SCREEN_CHANGED)
        if (inputChangeObserved) add(DiveObservationEvidence.EDITOR_CHANGE_EVENT)
    },
    // Local app target for deterministic launch proof; never serialized as a prior screen.
    val targetPackage: String = "",
)

internal data class DiveTaskResult(
    val message: String,
    val successful: Boolean = false,
    val cancelled: Boolean = false,
    val spokenReceipt: String = message,
    val acceptedSteps: Int = 0,
    val verifiedSteps: Int = 0,
    val inputChanges: Int = 0,
    val locallyCompleted: Boolean = successful,
    val objective: DiveObjectiveAssessment = DiveObjectiveAssessment(),
)

/** Android adapter. Methods run on the owner scope (main in production). Never keep a live node across suspension. */
internal interface DiveDevicePort {
    fun currentScreen(): DiveScreen
    fun resolveLaunch(name: String): DiveLaunchTarget?
    fun dispatch(bound: DiveBoundAction, approval: DiveApproval?): DiveDispatch
    fun inputChangeObserved(bound: DiveBoundAction): Boolean = false
    fun sealInput(bound: DiveBoundAction): DiveInputProof? = null
    fun isInputCurrent(proof: DiveInputProof): Boolean = false
    suspend fun visualStep(request: DiveVisualTaskRequest): DiveVisualStepResult =
        DiveVisualStepResult(false, false, "Visual fallback is not available.")
}

/** One child step of the same Dive task; separate visual consent/preview approval never starts another task. */
internal data class DiveVisualTaskRequest(
    val generation: Long,
    val revision: Long,
    val actionId: String,
    val goal: String,
    val screen: DiveScreen,
    val taskId: String = "",
    val reactionAlreadyAccepted: Boolean = false,
)
internal data class DiveVisualStepResult(
    val accepted: Boolean,
    val screenChanged: Boolean,
    val detail: String,
    val kind: DiveActionKind = DiveActionKind.TAP,
    val reaction: Boolean = false,
    val observedEvidence: Set<DiveObservationEvidence> =
        if (screenChanged) setOf(DiveObservationEvidence.SCREEN_CHANGED) else emptySet(),
)

/** Reversible app launch is autonomous only for an explicitly named ordinary launcher target.
 * This is a local authorization boundary, not an intent/router classifier or a model-controlled grant.
 */
internal object DiveLaunchAuthorization {
    fun namedInGoal(goal: String, target: DiveLaunchTarget): Boolean {
        val request = goal.lowercase(Locale.ROOT)
        fun named(name: String): Boolean {
            val exact = name.lowercase(Locale.ROOT).trim()
            if (exact.isBlank()) return false
            var start = request.indexOf(exact)
            while (start >= 0) {
                val end = start + exact.length
                // Latin/digit labels must be bounded words; CJK app names may be contiguous with verbs.
                val needsBoundary = exact.first().code < 128 && exact.last().code < 128
                val before = request.substring(0, start)
                val after = request.substring(end)
                val bounded = !needsBoundary ||
                    (before.lastOrNull()?.isLetterOrDigit() != true && after.firstOrNull()?.isLetterOrDigit() != true)
                // A named app in an explicitly negative clause does not constitute launch permission.
                // Conservative local check only; do not interpret text copied from a screen.
                val priorWords = before.takeLast(45).split(' ', '\n', '\t').filter { it.isNotBlank() }
                val negative = priorWords.takeLast(4).any {
                    it.trim(',', '.', ':', ';', '!', '?', '“', '”', '"') in
                        setOf("not", "don't", "don’t", "never", "avoid", "jangan", "tak", "tidak", "bukan")
                } || listOf("不要", "別", "别", "无需", "不必", "禁止").any { before.takeLast(8).contains(it) } ||
                    listOf("jangan buka", "don't open", "do not open", "不要打开", "不要開啟")
                        .any { after.trimStart().startsWith(it) }
                if (bounded && !negative) return true
                start = request.indexOf(exact, start + exact.length)
            }
            return false
        }
        return named(target.label) || named(target.packageName)
    }
}

internal object DiveActionBinder {
    fun bind(
        generation: Long,
        revision: Long,
        screen: DiveScreen,
        command: DivePlan.Action,
        device: DiveDevicePort,
        actionId: String,
        goal: String = "",
        draft: DiveDraft? = null,
    ): DiveBoundAction? {
        if (screen.protectedSurface) return null
        val kind = command.kind
        // A prepared draft may only be followed by an explicitly reviewed control tap.
        // Do not navigate, edit again, or visually guess a submit action while a draft is outstanding.
        if (draft != null && (kind != DiveActionKind.TAP || draft.proof.screen != screen ||
            !device.isInputCurrent(draft.proof))) return null
        val item = command.index?.let(screen::item)
        val launch = if (kind == DiveActionKind.OPEN_APP) command.app?.let(device::resolveLaunch) ?: return null else null
        val description = when (kind) {
            DiveActionKind.OPEN_APP -> {
                if (command.index != null || command.text != null || command.direction != null ||
                    !DiveLaunchAuthorization.namedInGoal(goal, launch!!)) return null
                "Open ${launch.label} (${launch.packageName})"
            }
            DiveActionKind.BACK -> {
                if (screen.packageName.isBlank() || command.index != null || command.app != null ||
                    command.text != null || command.direction != null) return null
                "Back in ${screen.packageName}"
            }
            DiveActionKind.TAP, DiveActionKind.LONG_PRESS,
            DiveActionKind.SCROLL, DiveActionKind.SWIPE, DiveActionKind.TYPE_TEXT -> {
                if (screen.packageName.isBlank() || item == null || command.app != null || kind !in item.kinds) return null
                if (kind in setOf(DiveActionKind.TAP, DiveActionKind.LONG_PRESS) &&
                    (DiveObservationPolicy.ownerOnlyCommit(item.label) ||
                        (draft == null && DiveObservationPolicy.externalTextCommit(item.label,
                            screen.elements.any { it.editable })))) return null
                // Feed controls often repeat "Like". Permit a duplicate only with distinct local visual
                // positions (not sent to the model), so the owner sees exactly which bound control to approve.
                val matching = screen.elements.filter { it.label == item.label && kind in it.kinds }
                val position = if (matching.size > 1 && kind in setOf(DiveActionKind.TAP, DiveActionKind.LONG_PRESS)) {
                    item.locationHint.takeIf { it.isNotBlank() && matching.count { other -> other.locationHint == it } == 1 }
                        ?: return null
                } else item.locationHint
                if (kind == DiveActionKind.TYPE_TEXT) {
                    val text = command.text?.takeIf { it.isNotBlank() && !it.any(DiveText::unsafeControl) && !NativeSensitiveInput.detected(it) } ?: return null
                    if (command.direction != null || !item.editable || !item.uniqueEditable) return null
                    // Exact text is shown locally and bound once. It is never sent back as an observation.
                    "Enter “$text” in ${screen.packageName}: ${item.label}"
                } else {
                    if (command.text != null) return null
                    val isScroll = kind == DiveActionKind.SCROLL || kind == DiveActionKind.SWIPE
                    if (isScroll != (command.direction != null)) return null
                    if (isScroll && command.direction !in item.directions) return null
                    val verb = when (kind) {
                        DiveActionKind.TAP -> "Tap"
                        DiveActionKind.LONG_PRESS -> "Long press"
                        else -> "Scroll ${command.direction!!.name.lowercase()}"
                    }
                    val target = "$verb “${item.label}” in ${screen.packageName}" +
                        position.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    if (draft != null) {
                        "$target. This may submit the draft. Intended text: “${draft.intendedText}”. " +
                            (if (draft.proof.changeObserved) "Android reported a text change; contents were not read."
                             else "Android accepted input; no text-change event was observed.") +
                            " Verify the exact visible draft and destination in the app before approving once."
                    } else if (!isScroll && screen.elements.any { it.editable }) {
                        "$target. Dive has not read the editor. If this would send existing text, reject and operate the app directly."
                    } else target
                }
            }
            // No model-declared sensitive operation can bypass the local binding/approval policy.
            // Explicit external transactions or privilege changes are user-performed, not synthetic controls.
            else -> return null
        }
        return DiveBoundAction(generation, revision, actionId, screen, command, item, launch, description, draft)
    }
}
