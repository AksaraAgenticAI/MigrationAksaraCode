package my.aksara.nativeapp.feature.dive

import my.aksara.nativeapp.core.network.NativeSensitiveInput
import java.util.Locale

/** Android admission, actual observed evidence, and objective attribution are deliberately separate. */
internal enum class DiveObservationEvidence {
    SCREEN_CHANGED, APP_VISIBLE, EDITOR_CHANGE_EVENT, VISUAL_FRAME_CHANGED
}
internal enum class DiveObjectiveStatus {
    NOT_ASSESSED, LOCALLY_PROVEN, MODEL_ASSESSED_WITH_EVIDENCE, INCOMPLETE, UNVERIFIED
}
internal sealed interface DiveEvidenceRef {
    data class Element(val index: Int) : DiveEvidenceRef
    data class Receipt(val step: Int) : DiveEvidenceRef
}
internal data class DiveGroundedEvidence(
    val ref: DiveEvidenceRef,
    val description: String,
    val basis: Set<DiveObservationEvidence> = emptySet(),
)
internal data class DiveObjectiveAssessment(
    val status: DiveObjectiveStatus = DiveObjectiveStatus.NOT_ASSESSED,
    val summary: String = "Objective not assessed.",
    val modelConclusion: String = "",
    val evidence: List<DiveGroundedEvidence> = emptyList(),
)

internal object DiveObjectiveVerification {
    /**
     * Only a deterministic, explicitly requested single launcher objective is locally proved.
     * This grammar never decides permission, model routing or a complex task; it only prevents
     * interpreting a visible app as proof of an additional natural-language objective.
     */
    fun localLaunchProof(goal: String, screen: DiveScreen, receipts: List<DiveActionReceipt>): DiveObjectiveAssessment? {
        val receipt = receipts.filter { it.accepted }.singleOrNull() ?: return null
        if (receipt.kind != DiveActionKind.OPEN_APP ||
            DiveObservationEvidence.APP_VISIBLE !in receipt.observedEvidence ||
            receipt.targetPackage.isBlank() || screen.packageName != receipt.targetPackage) return null
        fun normalize(value: String): String = value.lowercase(Locale.ROOT).trim().trimEnd('.', '!', '?')
            .split(' ', '\t', '\n').filter { it.isNotBlank() }.joinToString(" ")
        val request = normalize(goal)
        val names = listOf(receipt.targetLabel, receipt.targetPackage).map(::normalize).filter(String::isNotBlank).distinct()
        val exact = names.any { name ->
            request in setOf("open $name", "open app $name", "launch $name", "launch app $name",
                "buka $name", "buka app $name", "buka aplikasi $name", "tolong buka $name",
                "please open $name", "please launch $name", "打开$name", "開啟$name", "请打开$name",
                "启动$name", "啟動$name", "打开 $name", "開啟 $name")
        }
        if (!exact) return null
        return DiveObjectiveAssessment(DiveObjectiveStatus.LOCALLY_PROVEN,
            "Requested app is visible in the active Android window.",
            evidence = listOf(DiveGroundedEvidence(DiveEvidenceRef.Receipt(receipt.step),
                "Android observed the requested app in its active window.", receipt.observedEvidence)))
    }

    fun assess(
        goal: String,
        screen: DiveScreen,
        receipts: List<DiveActionReceipt>,
        conclusion: DivePlan.Finish,
        draftPending: Boolean = false,
    ): DiveObjectiveAssessment {
        if (conclusion.completed && !draftPending)
            localLaunchProof(goal, screen, receipts)?.let { return it }
        val refs = conclusion.evidence.distinct()
        var invalid = refs.size != conclusion.evidence.size
        val grounded = refs.mapNotNull { ref ->
            val evidence = when (ref) {
                is DiveEvidenceRef.Element -> if (screen.protectedSurface) null else screen.item(ref.index)?.let { item ->
                    DiveObservationPolicy.shareableLabel(item.label)?.let { label ->
                        DiveGroundedEvidence(ref, if (item.editable)
                            "Visible editable field (contents not read)." else "Current visible element: “$label”.")
                    }
                }
                is DiveEvidenceRef.Receipt -> receipts.singleOrNull { it.step == ref.step &&
                    it.accepted && it.observedEvidence.isNotEmpty() }?.let { receipt ->
                    val basis = receipt.observedEvidence.joinToString(", ") { it.name.lowercase(Locale.ROOT).replace('_', ' ') }
                    DiveGroundedEvidence(ref, "Step ${receipt.step}: Android accepted; observed $basis.", receipt.observedEvidence)
                }
            }
            if (evidence == null) invalid = true
            evidence
        }
        val modelText = conclusion.message.takeIf {
            it.isNotBlank() && !it.any(DiveText::unsafeControl) && !NativeSensitiveInput.detected(it)
        }.orEmpty()
        val acceptedUnobserved = receipts.any { it.accepted && it.observedEvidence.isEmpty() }
        // A changed frame only says the UI changed. For a model-assessed objective require
        // current visible evidence, or app visibility when the only admitted action was launch.
        // Generic visual/semantic change receipts remain useful action evidence, never standalone proof.
        val visibleRef = grounded.any { evidence ->
            (evidence.ref as? DiveEvidenceRef.Element)?.let { ref -> screen.item(ref.index)?.editable == false } == true
        }
        // The pure explicitly named launcher goal is evaluated above as deterministic local proof.
        // An app-visible receipt alone does not establish additional natural-language work.
        val external = receipts.any { it.accepted && it.semanticRole == "draft_submission" }
        val externalRef = grounded.any { evidence ->
            (evidence.ref as? DiveEvidenceRef.Receipt)?.let { ref ->
                receipts.singleOrNull { it.step == ref.step }?.semanticRole == "draft_submission"
            } == true
        }
        val strongerBasis = visibleRef && (!external || externalRef)
        val qualifier = if (external) " External delivery was not independently verified."
            else if (draftPending) " Exact draft contents were not read; nothing was posted."
            else ""
        val status = when {
            !conclusion.completed -> DiveObjectiveStatus.INCOMPLETE
            invalid || !strongerBasis || acceptedUnobserved || draftPending -> DiveObjectiveStatus.UNVERIFIED
            else -> DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE
        }
        val summary = when (status) {
            DiveObjectiveStatus.INCOMPLETE -> "Planner assessed the objective as incomplete."
            DiveObjectiveStatus.UNVERIFIED -> when {
                draftPending -> "Draft input reached owner review; the intended contents are unverified."
                acceptedUnobserved -> "An Android-accepted effect lacks observed evidence; objective unverified."
                invalid -> "Planner cited invalid or stale evidence; objective unverified."
                !strongerBasis && grounded.isNotEmpty() ->
                    "Android UI/frame changes were observed, but they do not establish the requested objective."
                else -> "Planner conclusion has no grounded evidence; objective unverified."
            }
            DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE ->
                "Planner assessed the objective from current observed evidence, not independent transaction proof."
            else -> error("Unexpected assessment")
        }
        return DiveObjectiveAssessment(status, summary + qualifier, modelText, grounded)
    }

    /** Exact same source, label and action in the refreshed same package/window. No old approval is reused. */
    fun rebind(action: DivePlan.Action, before: DiveScreen, current: DiveScreen): DivePlan.Action? {
        if (before.protectedSurface || current.protectedSurface || before.packageName != current.packageName ||
            before.windowId != current.windowId) return null
        val old = action.index?.let(before::item) ?: return null
        if (old.stableKey.isBlank() || before.elements.count { it.stableKey == old.stableKey } != 1 ||
            action.kind !in old.kinds) return null
        val fresh = current.elements.singleOrNull { it.stableKey == old.stableKey } ?: return null
        if (fresh.label != old.label || action.kind !in fresh.kinds ||
            (action.kind == DiveActionKind.TYPE_TEXT && (!fresh.uniqueEditable || !fresh.editable)) ||
            (action.direction != null && action.direction !in fresh.directions)) return null
        return action.copy(index = fresh.index)
    }
}
