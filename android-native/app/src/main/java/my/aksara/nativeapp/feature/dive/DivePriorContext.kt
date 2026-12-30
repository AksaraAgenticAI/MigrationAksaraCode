package my.aksara.nativeapp.feature.dive

import my.aksara.nativeapp.core.network.NativeSensitiveInput
import org.json.JSONArray
import org.json.JSONObject

/** Session-local follow-up evidence only. No previous screen, node, draft, model message,
 * recipient, approval, or bound action can become a new instruction. */
internal data class DivePriorReceipt(
    val step: Int,
    val kind: DiveActionKind,
    val accepted: Boolean,
    val screenChanged: Boolean,
    val inputChangeObserved: Boolean,
    val inputAcceptedForReview: Boolean,
    val role: String,
    val observedEvidence: Set<DiveObservationEvidence>,
) {
    fun json(): JSONObject = JSONObject().put("step", step).put("kind", kind.name.lowercase())
        .put("accepted", accepted).put("visible_change", screenChanged)
        .put("input_change_event", inputChangeObserved)
        .put("draft_needs_owner_review", inputAcceptedForReview)
        .put("role", role)
        .put("observed_evidence", JSONArray(observedEvidence.map { it.name.lowercase() }))
}

internal class DivePriorContext private constructor(
    val priorGoal: String?,
    val receipts: List<DivePriorReceipt>,
    private val earlier: List<Turn>,
) {
    private data class Turn(val objective: String?, val evidence: List<DivePriorReceipt>) {
        fun json(): JSONObject = JSONObject().put("owner_objective", objective ?: JSONObject.NULL)
            .put("action_evidence", JSONArray(evidence.map(DivePriorReceipt::json)))
    }

    fun json(): JSONObject = JSONObject().put("prior_owner_objective", priorGoal ?: JSONObject.NULL)
        .put("prior_action_evidence", JSONArray(receipts.map(DivePriorReceipt::json)))
        .put("earlier_followups", JSONArray(earlier.map(Turn::json)))
        .put("permission", "context_only")

    companion object {
        fun safeRole(value: String): String = value.takeIf {
            it in setOf("reaction", "comment_entry", "editor", "draft_submission", "app_launch", "navigation", "visual", "control")
        }.orEmpty()

        fun capture(priorGoal: String, receipts: List<DiveActionReceipt>,
                    continuation: DivePriorContext? = null): DivePriorContext {
            // A goal may include verbatim text to be drafted; do not repeat it after
            // a text action, even where that action was not accepted.
            val objective = priorGoal.trim().takeIf {
                it.length in 1..1000 && !it.any(DiveText::unsafeControl) && !NativeSensitiveInput.detected(it) &&
                    receipts.none { receipt -> receipt.kind == DiveActionKind.TYPE_TEXT }
            }
            val earlier = continuation?.let { (it.earlier + Turn(it.priorGoal, it.receipts.takeLast(8))).takeLast(2) }.orEmpty()
            return DivePriorContext(objective, receipts.takeLast(24).map { receipt ->
                DivePriorReceipt(receipt.step, receipt.kind, receipt.accepted, receipt.screenChanged,
                    receipt.inputChangeObserved, receipt.inputAcceptedForReview, safeRole(receipt.semanticRole),
                    receipt.observedEvidence.toSet())
            }, earlier)
        }
    }
}
