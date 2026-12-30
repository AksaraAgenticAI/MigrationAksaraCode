package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID
import my.aksara.nativeapp.core.network.NativeSensitiveInput

/** One process-local owner. Screen metadata, approvals, task goals and receipts never go to disk. */
internal object DiveRuntime {
    internal data class Snapshot(
        val session: DiveSession = DiveSession(),
        val revision: Long = 0,
        val packageName: String = "",
        val elements: List<DiveElement> = emptyList(),
        val goal: String = "",
        val statusText: String = "",
        val step: Int = 0,
        val pendingApproval: DivePendingApproval? = null,
        val receipts: List<DiveActionReceipt> = emptyList(),
        val voiceTaskArmed: Boolean = false,
        internal val screen: DiveScreen = DiveScreen(),
        internal val prior: DivePriorContext? = null,
        val taskId: String = "",
        val objective: DiveObjectiveAssessment? = null,
        val reviewRequired: Boolean = false,
    )

    private val controller = DiveController(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    val state = controller.state
    fun begin() = controller.begin()
    fun stop() = controller.stop()
    fun observeFromDevice(port: DiveDevicePort, generation: Long, screen: DiveScreen) =
        controller.observeFromDevice(port, generation, screen)
    fun ownsDevice(port: DiveDevicePort) = controller.ownsDevice(port)
    fun invalidateInputObservation(port: DiveDevicePort, generation: Long) =
        controller.invalidateInputObservation(port, generation)
    fun dispatchVisualOnce(port: DiveDevicePort, request: DiveVisualTaskRequest, call: () -> Boolean): Boolean =
        controller.dispatchVisualOnce(port, request, call)
    fun attachDevice(port: DiveDevicePort) = controller.attach(port)
    fun detachDevice(port: DiveDevicePort) = controller.detach(port)
    fun stopFromDevice(port: DiveDevicePort) = controller.stopFromDevice(port)
    fun startTask(goal: String, planner: DivePlanner): Boolean = controller.startTask(goal, planner) != null
    fun startFollowUp(goal: String, planner: DivePlanner): Boolean = controller.startFollowUp(goal, planner) != null
    fun pause(generation: Long): Boolean = controller.pause(generation)
    fun resume(generation: Long): Boolean = controller.resume(generation)
    fun approve(generation: Long, actionId: String, revision: Long): Boolean =
        controller.respond(generation, actionId, revision, true)
    fun decline(generation: Long, actionId: String, revision: Long): Boolean =
        controller.respond(generation, actionId, revision, false)
    fun dispatchOnce(port: DiveDevicePort, bound: DiveBoundAction, approval: DiveApproval?, call: () -> DiveDispatch): DiveDispatch =
        controller.dispatchOnce(bound, approval, port, call)
    fun manualTapOnce(port: DiveDevicePort, tap: DiveManualTap, call: () -> Boolean): Boolean =
        controller.manualTapOnce(tap, port, call)
    fun armVoiceTask(expectedGeneration: Long = state.value.session.generation): Boolean = controller.armVoiceTask(expectedGeneration)
    fun disarmVoiceTask(expectedGeneration: Long = state.value.session.generation) =
        controller.disarmVoiceTask(expectedGeneration)
    fun cancelVoiceTask(expectedGeneration: Long, voiceTurnId: String? = null) =
        controller.cancelVoiceTask(expectedGeneration, voiceTurnId)
    fun interruptVoiceTask(expectedGeneration: Long, voiceTurnId: String? = null): DiveVoiceInterruption =
        controller.interruptVoiceTask(expectedGeneration, voiceTurnId)
    fun acknowledgeReview(generation: Long): Boolean = controller.acknowledgeReview(generation)
    suspend fun runArmedVoiceTask(goal: String, planner: DivePlanner,
        expectedGeneration: Long = state.value.session.generation, followUp: Boolean = false,
        voiceTurnId: String? = null): DiveTaskResult? =
        controller.runArmedVoiceTask(goal, planner, expectedGeneration, followUp, voiceTurnId)
}

/** Platform-neutral session runner; the only production instance is DiveRuntime's controller. */
internal class DiveController(
    private val scope: CoroutineScope,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutable = MutableStateFlow(DiveRuntime.Snapshot())
    val state = mutable.asStateFlow()
    private var device: DiveDevicePort? = null
    private var task: Task? = null
    private var approvalWait: ApprovalWait? = null
    private var dispatchGrant: Pair<DiveBoundAction, DiveApproval?>? = null
    private var visualGrant: DiveVisualTaskRequest? = null
    private var visualAcceptedId: String? = null

    internal class Task(val generation: Long, val voice: Boolean, val prior: DivePriorContext?,
        val voiceTurnId: String?) {
        val id = UUID.randomUUID().toString()
        val result = CompletableDeferred<DiveTaskResult>()
        var job: Job? = null
        var plannerJob: Job? = null
        var pauseGate: CompletableDeferred<Unit>? = null
        var pauseEpoch = 0L
        var resumePhase = DivePhase.PLANNING
        var acceptedInFlight = false
    }
    private enum class Response { APPROVE, DECLINE, STALE }
    private data class ApprovalWait(val bound: DiveBoundAction, val wait: CompletableDeferred<Response>)

    @Synchronized fun attach(port: DiveDevicePort) {
        if (device != null && device !== port) stop()
        device = port
    }
    @Synchronized fun detach(port: DiveDevicePort) {
        if (device !== port) return
        stop()
        device = null
    }

    @Synchronized fun ownsDevice(port: DiveDevicePort): Boolean = device === port
    @Synchronized fun observeFromDevice(port: DiveDevicePort, generation: Long, screen: DiveScreen): DiveRuntime.Snapshot =
        if (device === port) observe(generation, screen) else mutable.value

    @Synchronized fun stopFromDevice(port: DiveDevicePort): Boolean {
        if (device !== port) return false
        stop()
        return true
    }

    @Synchronized fun begin(): DiveRuntime.Snapshot {
        val next = DiveRuntime.Snapshot(session = mutable.value.session.begin(), statusText = "Ready")
        invalidateTask(next)
        return next
    }
    @Synchronized fun stop(): DiveRuntime.Snapshot {
        val next = DiveRuntime.Snapshot(session = mutable.value.session.cancel(), statusText = "Stopped")
        invalidateTask(next)
        return next
    }
    private fun invalidateTask(next: DiveRuntime.Snapshot) {
        val previous = mutable.value
        val old = task
        val waiter = approvalWait
        task = null
        approvalWait = null
        dispatchGrant = null
        visualGrant = null
        visualAcceptedId = null
        // Main.immediate may resume awaiters synchronously. Publish invalidation before completing
        // or cancelling them, so neither a voice receipt nor a replan can revive the old state.
        mutable.value = next
        waiter?.wait?.cancel()
        old?.pauseGate?.cancel()
        old?.job?.cancel()
        old?.result?.complete(DiveTaskResult(
            "Dive stopped. An action already accepted by Android cannot be undone by Stop.", cancelled = true,
            acceptedSteps = previous.receipts.count { it.accepted },
            verifiedSteps = previous.receipts.count { it.screenChanged },
            inputChanges = previous.receipts.count { it.inputChangeObserved },
            objective = DiveObjectiveAssessment(
                if (unresolvedEffects(previous.receipts, interrupted = true) > 0) DiveObjectiveStatus.UNVERIFIED else DiveObjectiveStatus.INCOMPLETE,
                "Task interrupted; accepted effects cannot be undone.")))
    }

    @Synchronized fun observe(generation: Long, screen: DiveScreen): DiveRuntime.Snapshot {
        val old = mutable.value
        if (old.session.generation != generation || !old.session.isActive) return old
        val bounded = screen.copy(elements = screen.elements.take(80))
        if (old.screen == bounded) return old
        // A different package, window, identity or enabled/action state invalidates a pending approval.
        val waiter = approvalWait
        approvalWait = null
        dispatchGrant = null
        visualGrant = null
        val next = old.copy(revision = old.revision + 1, packageName = bounded.packageName,
            elements = bounded.elements, screen = bounded, pendingApproval = null)
        mutable.value = next
        waiter?.wait?.complete(Response.STALE)
        return next
    }

    /** A sealed editor changed without an observable label/layout change. Revoke exact pending approval. */
    @Synchronized fun invalidateInputObservation(port: DiveDevicePort, generation: Long) {
        val old = mutable.value
        if (device !== port || old.session.generation != generation || !old.session.isActive) return
        val waiter = approvalWait
        approvalWait = null
        dispatchGrant = null
        visualGrant = null
        mutable.value = old.copy(revision = old.revision + 1, pendingApproval = null)
        waiter?.wait?.complete(Response.STALE)
    }

    @Synchronized fun startTask(goal: String, planner: DivePlanner, voice: Boolean = false,
        prior: DivePriorContext? = null, voiceTurnId: String? = null): Task? {
        val old = mutable.value
        val port = device ?: return null
        if (!old.session.isActive || old.reviewRequired || old.session.taskRunning || task != null || goal.isBlank() ||
            goal.any(DiveText::unsafeControl) || NativeSensitiveInput.detected(goal)) return null
        val owner = Task(old.session.generation, voice, prior, voiceTurnId)
        task = owner
        mutable.value = old.copy(session = old.session.copy(phase = DivePhase.PLANNING),
            goal = goal.trim(), step = 0, receipts = emptyList(), pendingApproval = null, prior = prior,
            taskId = owner.id, objective = null, reviewRequired = false,
            statusText = "Planning", voiceTaskArmed = false)
        owner.job = scope.launch(start = CoroutineStart.LAZY) { execute(owner, goal.trim(), planner, port) }
        owner.job?.start()
        return owner
    }

    /** New owner instruction, same live session. Prior receipts are context, never authorization. */
    @Synchronized fun startFollowUp(goal: String, planner: DivePlanner, voice: Boolean = false,
        voiceTurnId: String? = null): Task? {
        val old = mutable.value
        if (!old.session.isActive || old.reviewRequired || old.goal.isBlank() || goal.isBlank() ||
            goal.any(DiveText::unsafeControl) || NativeSensitiveInput.detected(goal)) return null
        val prior = DivePriorContext.capture(old.goal, old.receipts, old.prior)
        val active = task
        if (active != null) {
            if (old.session.phase != DivePhase.PAUSED || active.acceptedInFlight ||
                unresolvedEffects(old.receipts, interrupted = true) > 0) return null
            invalidateTask(old.copy(session = old.session.copy(phase = DivePhase.OBSERVING),
                pendingApproval = null, statusText = "Follow-up", voiceTaskArmed = false, taskId = ""))
        }
        return startTask(goal, planner, voice = voice, prior = prior, voiceTurnId = voiceTurnId)
    }

    @Synchronized fun pause(generation: Long): Boolean {
        val owner = task ?: return false
        val old = mutable.value
        if (!current(owner) || generation != owner.generation || owner.pauseGate != null || !old.session.taskRunning)
            return false
        owner.pauseGate = CompletableDeferred()
        owner.pauseEpoch++
        owner.resumePhase = if (old.session.phase in setOf(DivePhase.EXECUTING, DivePhase.VERIFYING))
            DivePhase.VERIFYING else DivePhase.PLANNING
        val waiter = approvalWait
        approvalWait = null
        dispatchGrant = null
        visualGrant = null
        mutable.value = old.copy(session = old.session.copy(phase = DivePhase.PAUSED),
            revision = old.revision + 1, pendingApproval = null, statusText = "Paused", voiceTaskArmed = false)
        // Cancel only the read-only planner. Already accepted Android actions cannot be undone.
        owner.plannerJob?.cancel()
        waiter?.wait?.complete(Response.STALE)
        return true
    }

    @Synchronized fun resume(generation: Long): Boolean {
        val owner = task ?: return false
        val gate = owner.pauseGate ?: return false
        if (!current(owner) || generation != owner.generation || mutable.value.session.phase != DivePhase.PAUSED)
            return false
        owner.pauseGate = null
        mutable.value = mutable.value.copy(session = mutable.value.session.copy(phase = owner.resumePhase),
            statusText = "Resuming")
        gate.complete(Unit)
        return true
    }

    private suspend fun awaitUnpaused(owner: Task): Boolean {
        while (true) {
            val gate = synchronized(this) {
                if (!current(owner)) return false
                owner.pauseGate
            } ?: return true
            gate.await()
        }
    }

    /** A pause abandons the read-only proposal before any action grant; never cancel the task itself. */
    private suspend fun plan(owner: Task, planner: DivePlanner, input: DivePlannerInput): DivePlan? = supervisorScope {
        val child = async(start = CoroutineStart.LAZY) { planner.next(input) }
        val epoch = synchronized(this@DiveController) {
            if (!current(owner) || owner.pauseGate != null) {
                child.cancel()
                return@supervisorScope null
            }
            owner.plannerJob = child
            owner.pauseEpoch
        }
        child.start()
        try {
            val result = child.await()
            synchronized(this@DiveController) { if (owner.pauseEpoch == epoch && current(owner)) result else null }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            if (synchronized(this@DiveController) { current(owner) && owner.pauseEpoch != epoch }) null else throw e
        } finally {
            synchronized(this@DiveController) { if (owner.plannerJob === child) owner.plannerJob = null }
        }
    }

    @Synchronized fun armVoiceTask(expectedGeneration: Long = mutable.value.session.generation): Boolean {
        val old = mutable.value
        if (old.session.generation != expectedGeneration || !old.session.isActive || old.reviewRequired || old.session.taskRunning || task != null || device == null) return false
        mutable.value = old.copy(voiceTaskArmed = true)
        return true
    }
    @Synchronized fun disarmVoiceTask(expectedGeneration: Long = mutable.value.session.generation) {
        if (mutable.value.session.generation == expectedGeneration)
            mutable.value = mutable.value.copy(voiceTaskArmed = false)
    }
    @Synchronized fun cancelVoiceTask(expectedGeneration: Long, voiceTurnId: String? = null) {
        if (mutable.value.session.generation != expectedGeneration) return
        val owner = task
        if (voiceTurnId != null && (owner == null || !owner.voice || owner.voiceTurnId != voiceTurnId)) return
        disarmVoiceTask(expectedGeneration)
        owner?.takeIf { it.voice }?.let(::cancelOwned)
    }

    @Synchronized fun interruptVoiceTask(expectedGeneration: Long, voiceTurnId: String? = null): DiveVoiceInterruption {
        val old = mutable.value
        if (old.session.generation != expectedGeneration) return DiveVoiceInterruption()
        val owner = task?.takeIf { it.voice && (voiceTurnId == null || it.voiceTurnId == voiceTurnId) }
            ?: return DiveVoiceInterruption(unverifiedEffects = if (old.reviewRequired && task == null)
                unresolvedEffects(old.receipts, interrupted = true) else 0)
        val accepted = old.receipts.count { it.accepted }
        val unknown = unresolvedEffects(old.receipts, interrupted = true)
        cancelOwned(owner)
        return DiveVoiceInterruption(interrupted = true, acceptedActions = accepted, unverifiedEffects = unknown)
    }

    @Synchronized fun acknowledgeReview(generation: Long): Boolean {
        val old = mutable.value
        if (old.session.generation != generation || !old.session.isActive || task != null || !old.reviewRequired)
            return false
        mutable.value = old.copy(reviewRequired = false,
            statusText = "Previous effect reviewed by owner. Its outcome is not marked verified.")
        return true
    }

    private fun unresolvedEffects(receipts: List<DiveActionReceipt>, interrupted: Boolean = false): Int {
        val pendingEditor = receipts.lastOrNull { it.kind == DiveActionKind.TYPE_TEXT && it.accepted }
            ?.takeIf { editor -> receipts.none { it.step > editor.step && it.accepted && it.semanticRole == "draft_submission" } }
        return receipts.count { it.accepted && (it.observedEvidence.isEmpty() || it == pendingEditor ||
            interrupted && it.semanticRole == "draft_submission") }
    }

    /** Only a local, explicit one-shot arm can route a speech transcript into control. */
    suspend fun runArmedVoiceTask(goal: String, planner: DivePlanner,
        expectedGeneration: Long = mutable.value.session.generation, followUp: Boolean = false,
        voiceTurnId: String? = null): DiveTaskResult? {
        val owner = synchronized(this) {
            if (mutable.value.session.generation != expectedGeneration || mutable.value.reviewRequired ||
                !mutable.value.voiceTaskArmed) return null
            disarmVoiceTask(expectedGeneration)
            if (followUp && mutable.value.goal.isNotBlank()) startFollowUp(goal, planner, voice = true, voiceTurnId = voiceTurnId)
            else startTask(goal, planner, voice = true, voiceTurnId = voiceTurnId)
        } ?: return DiveTaskResult("Dive could not start this device task.")
        return try {
            owner.result.await()
        } catch (e: CancellationException) {
            // Cancellation of unrelated voice or a later session cannot cancel a different task.
            cancelOwned(owner)
            throw e
        }
    }

    @Synchronized private fun cancelOwned(owner: Task) {
        if (task !== owner) return
        val old = mutable.value
        val unknown = unresolvedEffects(old.receipts, interrupted = true)
        val summary = if (unknown > 0) "Task interrupted after Android accepted an unverified effect. Review it before another task."
            else "Task interrupted; accepted local receipts retained."
        invalidateTask(old.copy(session = old.session.copy(phase = DivePhase.FAILED),
            pendingApproval = null, statusText = summary, voiceTaskArmed = false, taskId = "",
            reviewRequired = unknown > 0, objective = DiveObjectiveAssessment(
                if (unknown > 0) DiveObjectiveStatus.UNVERIFIED else DiveObjectiveStatus.INCOMPLETE, summary)))
    }

    @Synchronized fun respond(generation: Long, actionId: String, revision: Long, allow: Boolean): Boolean {
        val pending = approvalWait ?: return false
        val current = mutable.value
        if (current.session.phase != DivePhase.AWAITING_CONFIRMATION ||
            current.session.generation != generation || current.revision != revision ||
            pending.bound.generation != generation || pending.bound.revision != revision ||
            pending.bound.actionId != actionId || current.screen != pending.bound.screen) return false
        approvalWait = null
        mutable.value = current.copy(pendingApproval = null)
        return pending.wait.complete(if (allow) Response.APPROVE else Response.DECLINE)
    }

    @Synchronized private fun current(owner: Task): Boolean =
        task === owner && mutable.value.session.generation == owner.generation && mutable.value.session.isActive

    @Synchronized private fun phase(owner: Task, phase: DivePhase, status: String, step: Int = mutable.value.step): Boolean {
        if (!current(owner)) return false
        if (owner.pauseGate != null) return phase == DivePhase.VERIFYING
        val next = mutable.value.session.accept(owner.generation, phase)
        if (next.phase != phase) return false
        mutable.value = mutable.value.copy(session = next, statusText = status, step = step)
        return true
    }

    @Synchronized private fun requestApproval(owner: Task, bound: DiveBoundAction): CompletableDeferred<Response>? {
        if (!current(owner) || owner.pauseGate != null || mutable.value.revision != bound.revision || mutable.value.screen != bound.screen) return null
        val deferred = CompletableDeferred<Response>()
        approvalWait = ApprovalWait(bound, deferred)
        mutable.value = mutable.value.copy(session = mutable.value.session.copy(phase = DivePhase.AWAITING_CONFIRMATION),
            statusText = "Confirm action", pendingApproval = DivePendingApproval(
                bound.generation, bound.revision, bound.actionId, bound.description))
        return deferred
    }

    @Synchronized private fun prepareDispatch(owner: Task, bound: DiveBoundAction, approval: DiveApproval?): Boolean {
        val snapshot = mutable.value
        if (!current(owner) || owner.pauseGate != null || snapshot.revision != bound.revision || snapshot.screen != bound.screen ||
            DiveExecutionPolicy.decide(bound.proposed, snapshot.revision, approval) != DiveDecision.ALLOW
        ) return false
        dispatchGrant = bound to approval
        return phase(owner, DivePhase.EXECUTING, "Executing step ${snapshot.step}")
    }

    /** Lock only the synchronous Android dispatch: Stop cannot race a fresh action after its grant is consumed. */
    @Synchronized fun dispatchOnce(bound: DiveBoundAction, approval: DiveApproval?,
        expectedPort: DiveDevicePort? = null, call: () -> DiveDispatch): DiveDispatch {
        val snapshot = mutable.value
        if ((expectedPort != null && device !== expectedPort) || dispatchGrant != (bound to approval) || task == null ||
            snapshot.session.generation != bound.generation || snapshot.session.phase != DivePhase.EXECUTING ||
            snapshot.revision != bound.revision || snapshot.screen != bound.screen ||
            DiveExecutionPolicy.decide(bound.proposed, snapshot.revision, approval) != DiveDecision.ALLOW)
            return DiveDispatch.BLOCKED
        dispatchGrant = null
        val result = call()
        if (result == DiveDispatch.ACCEPTED) {
            task?.acceptedInFlight = true
            val receipt = DiveActionReceipt(snapshot.step, receiptLabel(bound), "Android accepted; verification pending",
                bound.command.kind, true, false, targetLabel = receiptTarget(bound), semanticRole = receiptRole(bound))
            mutable.value = mutable.value.copy(receipts = mutable.value.receipts.filterNot { it.step == receipt.step } + receipt)
        }
        return result
    }

    @Synchronized fun manualTapOnce(tap: DiveManualTap, expectedPort: DiveDevicePort? = null, call: () -> Boolean): Boolean =
        (expectedPort == null || device === expectedPort) && !mutable.value.reviewRequired && DiveManualTapGate.matches(mutable.value, tap) && call()

    @Synchronized private fun prepareVisual(owner: Task, request: DiveVisualTaskRequest): Boolean {
        val snapshot = mutable.value
        if (!current(owner) || owner.pauseGate != null || snapshot.revision != request.revision || snapshot.screen != request.screen ||
            snapshot.screen.protectedSurface || snapshot.elements.any { it.editable }) return false
        visualGrant = request
        visualAcceptedId = null
        return phase(owner, DivePhase.AWAITING_CONFIRMATION, "Checking visual fallback")
    }

    /** The visual helper owns ephemeral capture/marked-target consent, not task execution ownership. */
    @Synchronized fun dispatchVisualOnce(port: DiveDevicePort, request: DiveVisualTaskRequest, call: () -> Boolean): Boolean {
        val snapshot = mutable.value
        val owner = task ?: return false
        if (device !== port || visualGrant != request || !current(owner) || owner.pauseGate != null ||
            snapshot.session.phase != DivePhase.AWAITING_CONFIRMATION ||
            snapshot.session.generation != request.generation || snapshot.revision != request.revision ||
            snapshot.screen != request.screen || snapshot.screen.protectedSurface || snapshot.elements.any { it.editable })
            return false
        visualGrant = null
        if (!phase(owner, DivePhase.EXECUTING, "Executing approved visual action")) return false
        val accepted = call()
        if (accepted) {
            owner.acceptedInFlight = true
            visualAcceptedId = request.actionId
            record(owner, DiveActionReceipt(snapshot.step, "Visual gesture", "Android accepted gesture; observation pending",
                DiveActionKind.TAP, true, false))
        }
        return accepted
    }

    @Synchronized private fun record(owner: Task, receipt: DiveActionReceipt) {
        if (current(owner)) mutable.value = mutable.value.copy(receipts = mutable.value.receipts.filterNot { it.step == receipt.step } + receipt)
    }
    @Synchronized private fun finish(owner: Task, result: DiveTaskResult) {
        if (!current(owner)) return
        approvalWait = null
        dispatchGrant = null
        visualGrant = null
        visualAcceptedId = null
        task = null
        val old = mutable.value
        val unknown = unresolvedEffects(old.receipts)
        val objective = if (result.objective.status != DiveObjectiveStatus.NOT_ASSESSED) result.objective
            else DiveObjectiveAssessment(if (unknown > 0) DiveObjectiveStatus.UNVERIFIED else DiveObjectiveStatus.INCOMPLETE,
                result.message)
        val unassessedSubmission = old.receipts.any { it.accepted && it.semanticRole == "draft_submission" } &&
            objective.status != DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE
        mutable.value = old.copy(session = old.session.copy(
            phase = if (result.locallyCompleted) DivePhase.COMPLETED else DivePhase.FAILED),
            statusText = result.message, pendingApproval = null, taskId = "", objective = objective,
            reviewRequired = unknown > 0 || unassessedSubmission)
        owner.result.complete(result.copy(
            acceptedSteps = old.receipts.count { it.accepted },
            verifiedSteps = old.receipts.count { it.screenChanged },
            inputChanges = old.receipts.count { it.inputChangeObserved }, objective = objective))
    }

    private fun finishAssessment(owner: Task, assessment: DiveObjectiveAssessment, localDraftComplete: Boolean = false) {
        val local = assessment.status == DiveObjectiveStatus.LOCALLY_PROVEN
        val model = assessment.status == DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE
        finish(owner, DiveTaskResult(assessment.summary, successful = local,
            locallyCompleted = local || model || localDraftComplete, spokenReceipt = assessment.summary,
            objective = assessment))
    }

    private suspend fun execute(owner: Task, goal: String, planner: DivePlanner, port: DiveDevicePort) {
        try {
            var staleAttempts = 0
            var draft: DiveDraft? = null
            var waitingAttempts = 0
            var plannerFailures = 0
            var assessmentOnly = false
            var assessmentAttempts = 0
            val rejectedActions = mutableSetOf<String>()
            val rejectedProposals = mutableSetOf<String>()
            val acceptedReactions = mutableSetOf<String>()
            var reactionSinceNavigation = false
            var visualReactionSinceNavigation = false
            // Side-effect budgets constrain only one device task, not normal chat or model reasoning.
            for (step in 1..25) {
                if (step > 24 && !assessmentOnly) break
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!awaitUnpaused(owner)) return
                    if (!phase(owner, DivePhase.PLANNING, "Planning step $step", step)) {
                        if (current(owner)) continue else return
                    }
                    var before = observe(owner.generation, port.currentScreen())
                    if (!current(owner)) return
                    if (draft != null && (!port.isInputCurrent(draft.proof) || draft.proof.screen != before.screen)) {
                        finish(owner, DiveTaskResult("The draft or active editor changed. Review it directly; nothing was posted.")); return
                    }
                    if (before.screen.protectedSurface) {
                        finish(owner, DiveTaskResult("This screen needs your direct attention.")); return
                    }
                    if (assessmentOnly && ++assessmentAttempts > 2) {
                        finishAssessment(owner, DiveObjectiveAssessment(DiveObjectiveStatus.UNVERIFIED,
                            "Objective could not be grounded in a stable current observation; no further action was sent.")); return
                    }
                    var choice = try {
                        plan(owner, planner, DivePlannerInput(goal, before.screen, before.receipts, owner.prior, assessmentOnly))
                    } catch (e: CancellationException) { throw e }
                    catch (_: java.io.IOException) {
                        // No action has been granted; reobserve once the existing route recovers.
                        if (++plannerFailures > 2) throw java.io.IOException("Planner unavailable")
                        phase(owner, DivePhase.PLANNING, "Waiting for planner connection")
                        sleep(750L * plannerFailures)
                        continue
                    } ?: continue
                    plannerFailures = 0
                    currentCoroutineContext().ensureActive()
                    if (!awaitUnpaused(owner)) return
                    if (!current(owner)) return
                    val refreshed = observe(owner.generation, port.currentScreen())
                    if (refreshed.revision != before.revision) {
                        // A stable, unique semantic target may survive unrelated feed motion. Rebind
                        // only against the refreshed revision BEFORE any local approval; never reuse approval.
                        val rebound = (choice as? DivePlan.Action)?.takeIf { draft == null && !assessmentOnly }
                            ?.let { DiveObjectiveVerification.rebind(it, before.screen, refreshed.screen) }
                        if (rebound != null) { choice = rebound; before = refreshed }
                        else {
                            if (++staleAttempts <= 3) continue
                            finish(owner, DiveTaskResult("Screen kept changing before an action could be bound.")); return
                        }
                    }
                    if (assessmentOnly && choice !is DivePlan.Finish) {
                        finishAssessment(owner, DiveObjectiveAssessment(DiveObjectiveStatus.UNVERIFIED,
                            "Planner did not return a grounded final assessment. No further action was sent.")); return
                    }
                    if (choice is DivePlan.Finish) {
                        val assessment = DiveObjectiveVerification.assess(goal, before.screen, before.receipts,
                            choice, draftPending = draft != null)
                        if (draft != null) {
                            val draftComplete = choice.completed && draft.proof.changeObserved &&
                                before.receipts.filter { it.accepted }.all { it.observedEvidence.isNotEmpty() }
                            finishAssessment(owner, assessment, localDraftComplete = draftComplete); return
                        }
                        if (choice.completed && assessment.status == DiveObjectiveStatus.UNVERIFIED &&
                            !assessmentOnly && unresolvedEffects(before.receipts) == 0) {
                            assessmentOnly = true
                            assessmentAttempts = 0
                            continue // one fresh read-only assessment, never a new mutation
                        }
                        finishAssessment(owner, assessment); return
                    }
                    if (choice is DivePlan.Wait) {
                        if (++waitingAttempts > 3) {
                            finish(owner, DiveTaskResult("The app has not become ready. Review its current screen before continuing.")); return
                        }
                        phase(owner, DivePhase.PLANNING, "Waiting for app to become ready")
                        for (attempt in 1..12) {
                            sleep(250)
                            if (!awaitUnpaused(owner)) return
                            if (observe(owner.generation, port.currentScreen()).revision != before.revision) break
                        }
                        continue
                    }
                    waitingAttempts = 0
                    if (choice is DivePlan.RequestVisual) {
                        if (draft != null || before.elements.any { it.editable }) {
                            finish(owner, DiveTaskResult("Visual fallback is unavailable while an editor is visible. Review the draft directly.")); return
                        }
                        val request = DiveVisualTaskRequest(owner.generation, before.revision,
                            UUID.randomUUID().toString(), goal, before.screen, owner.id, reactionSinceNavigation)
                        if (!prepareVisual(owner, request)) {
                            if (++staleAttempts <= 3) continue
                            finish(owner, DiveTaskResult("Visual target changed before permission.")); return
                        }
                        val visualEpoch = owner.pauseEpoch
                        val result = try { port.visualStep(request) }
                        catch (e: CancellationException) {
                            currentCoroutineContext().ensureActive()
                            if (owner.pauseEpoch != visualEpoch) DiveVisualStepResult(false, false, "Visual action paused")
                            else throw e
                        } finally { synchronized(this) { visualGrant = null } }
                        currentCoroutineContext().ensureActive()
                        if (!current(owner)) return
                        val accepted = synchronized(this) {
                            val wasAccepted = visualAcceptedId == request.actionId
                            visualAcceptedId = null
                            wasAccepted
                        }
                        synchronized(this) { owner.acceptedInFlight = false }
                        if (!accepted && owner.pauseEpoch != visualEpoch) {
                            if (!awaitUnpaused(owner)) return
                            continue
                        }
                        val evidence = if (accepted && result.accepted) result.observedEvidence else emptySet()
                        val changed = evidence.isNotEmpty()
                        if (accepted && result.reaction) {
                            reactionSinceNavigation = true
                            visualReactionSinceNavigation = true
                        }
                        if (changed && result.kind in setOf(DiveActionKind.SCROLL, DiveActionKind.SWIPE, DiveActionKind.BACK, DiveActionKind.OPEN_APP)) {
                            reactionSinceNavigation = false
                            visualReactionSinceNavigation = false
                        }
                        record(owner, DiveActionReceipt(step, "Visual gesture",
                            if (accepted && !changed) "Android accepted; visual outcome not verified" else result.detail,
                            result.kind, accepted, DiveObservationEvidence.SCREEN_CHANGED in evidence,
                            semanticRole = if (result.reaction) "reaction" else "visual",
                            observedEvidence = evidence))
                        if (!changed) {
                            finish(owner, DiveTaskResult(if (accepted)
                                "Android accepted the visual gesture, but its result is unverified. Nothing was repeated."
                                else "Visual action was not completed. No gesture was replayed.")); return
                        }
                        staleAttempts = 0
                        break
                    }
                    val bound = DiveActionBinder.bind(owner.generation, before.revision, before.screen,
                        choice as DivePlan.Action, port, UUID.randomUUID().toString(), goal, draft)
                    if (bound == null) {
                        val action = choice
                        val candidate = action.index?.let(before.screen::item)
                        // Never find an alternate route to a known protected payment, explicit transaction,
                        // unowned existing-text submission, or a stale prepared draft.
                        val ownerOnly = draft != null || action.kind in setOf(DiveActionKind.PURCHASE,
                            DiveActionKind.CHANGE_SYSTEM_SETTING, DiveActionKind.SEND_MESSAGE, DiveActionKind.SUBMIT_FORM,
                            DiveActionKind.DELETE_CONTENT) || candidate?.let {
                                action.kind in setOf(DiveActionKind.TAP, DiveActionKind.LONG_PRESS) &&
                                    (DiveObservationPolicy.ownerOnlyCommit(it.label) ||
                                        DiveObservationPolicy.externalTextCommit(it.label, before.elements.any { e -> e.editable }))
                            } == true
                        val rejectedKey = "${before.screen.hashCode()}|${action.kind}|${action.index}|" +
                            "${action.app?.hashCode()}|${action.text?.hashCode()}|${action.direction}"
                        if (!ownerOnly && rejectedProposals.add(rejectedKey) && ++staleAttempts <= 3) {
                            record(owner, DiveActionReceipt(step, "No Android action",
                                "Semantic target unavailable; re-observing for a different safe action",
                                action.kind, false, false, semanticRole = "control"))
                            continue
                        }
                        finish(owner, DiveTaskResult("That action could not be bound to a supported live control. Nothing was dispatched.")); return
                    }
                    val replayKey = "${bound.command.kind}|${bound.screen.packageName}|${bound.screen.windowId}|" +
                        (bound.element?.stableKey ?: bound.launch?.packageName.orEmpty()) +
                        "|${bound.command.direction}|${bound.command.text?.hashCode()}"
                    if (replayKey in rejectedActions) {
                        finish(owner, DiveTaskResult("Android rejected that action earlier. It was not replayed.")); return
                    }
                    val reaction = bound.element?.takeIf {
                        bound.command.kind == DiveActionKind.TAP && DiveObservationPolicy.reactionControl(it.label)
                    }?.let { "${bound.screen.packageName}|${bound.screen.windowId}|${it.stableKey.ifBlank { it.identity.ifBlank { it.index.toString() } }}" }
                    if (reaction != null && (reaction in acceptedReactions || visualReactionSinceNavigation)) {
                        finish(owner, DiveTaskResult("That reaction was already accepted by Android. It will not be toggled or repeated.")); return
                    }
                    var approval: DiveApproval? = null
                    when (DiveExecutionPolicy.decide(bound.proposed, before.revision)) {
                        DiveDecision.NEED_CONFIRMATION -> {
                            val waiter = requestApproval(owner, bound)
                            if (waiter == null) {
                                if (owner.pauseGate != null) continue
                                if (++staleAttempts <= 3) continue
                                finish(owner, DiveTaskResult("Screen changed before confirmation.")); return
                            }
                            when (waiter.await()) {
                                Response.APPROVE -> approval = DiveApproval(bound.actionId, bound.revision)
                                Response.DECLINE -> {
                                    finish(owner, DiveTaskResult("Action declined; nothing further was sent.")); return
                                }
                                Response.STALE -> {
                                    if (owner.pauseGate != null) continue
                                    if (++staleAttempts <= 3) continue
                                    finish(owner, DiveTaskResult("Confirmation expired when the screen changed.")); return
                                }
                            }
                        }
                        DiveDecision.ALLOW -> Unit
                        else -> {
                            finish(owner, DiveTaskResult("Action was not eligible for execution.")); return
                        }
                    }
                    // Refresh after approval and immediately before dispatch. No stale approval reuse.
                    currentCoroutineContext().ensureActive()
                    if (!awaitUnpaused(owner)) return
                    val dispatchSnapshot = observe(owner.generation, port.currentScreen())
                    if (!current(owner)) return
                    if (bound.draft != null && !port.isInputCurrent(bound.draft.proof)) {
                        finish(owner, DiveTaskResult("The draft changed after approval. No post was sent by Dive.")); return
                    }
                    if (dispatchSnapshot.revision != bound.revision || dispatchSnapshot.screen != bound.screen) {
                        if (++staleAttempts <= 3) continue
                        finish(owner, DiveTaskResult("Screen changed after approval; no action was dispatched.")); return
                    }
                    if (!prepareDispatch(owner, bound, approval)) {
                        if (!current(owner)) return
                        if (owner.pauseGate != null) continue
                        finish(owner, DiveTaskResult("Action grant expired before dispatch.")); return
                    }
                    val dispatched = try { port.dispatch(bound, approval) }
                    finally { synchronized(this) { dispatchGrant = null } }
                    if (dispatched != DiveDispatch.ACCEPTED) {
                        record(owner, DiveActionReceipt(step, receiptLabel(bound), dispatched.name.lowercase(),
                            bound.command.kind, false, false, targetLabel = receiptTarget(bound), semanticRole = receiptRole(bound)))
                        // A stale target was not sent. A rejected/unknown dispatch is never replayed.
                        if (dispatched == DiveDispatch.STALE && ++staleAttempts <= 3) continue
                        if (dispatched == DiveDispatch.REJECTED && bound.draft == null) {
                            rejectedActions.add(replayKey)
                            if (++staleAttempts <= 3) continue // fresh replan, never the same rejected target/action
                        }
                        finish(owner, DiveTaskResult("Android did not accept the action. Nothing was replayed.")); return
                    }
                    // Record the accepted dispatch before waiting; Stop cannot imply it was undone.
                    record(owner, DiveActionReceipt(step, receiptLabel(bound), "Android accepted; verification pending",
                        bound.command.kind, true, false, targetLabel = receiptTarget(bound), semanticRole = receiptRole(bound)))
                    reaction?.let { acceptedReactions.add(it); reactionSinceNavigation = true }
                    if (!phase(owner, DivePhase.VERIFYING, "Checking step $step")) return
                    var changed = false
                    var appVisible = false
                    var observedAfter = bound.screen
                    for (attempt in 0..10) {
                        currentCoroutineContext().ensureActive()
                        if (attempt > 0) sleep(250)
                        if (!current(owner)) return
                        val after = observe(owner.generation, port.currentScreen()).screen
                        observedAfter = after
                        changed = after != bound.screen && !after.protectedSurface
                        appVisible = bound.launch?.let { after.packageName == it.packageName } == true
                        if (bound.command.kind == DiveActionKind.TYPE_TEXT) {
                            if (port.inputChangeObserved(bound)) break
                        } else if (if (bound.launch != null) appVisible else changed) break
                    }
                    synchronized(this) { owner.acceptedInFlight = false }
                    if (changed && observedAfter != bound.screen &&
                        bound.command.kind in setOf(DiveActionKind.SCROLL, DiveActionKind.SWIPE, DiveActionKind.BACK, DiveActionKind.OPEN_APP)) {
                        reactionSinceNavigation = false
                        visualReactionSinceNavigation = false
                    }
                    if (bound.command.kind == DiveActionKind.TYPE_TEXT) {
                        val proof = port.sealInput(bound)
                        if (proof == null) {
                            record(owner, DiveActionReceipt(step, "Enter text in selected field",
                                "Android accepted input; editor identity/event could not be confirmed", bound.command.kind,
                                true, changed, targetLabel = "Editable field", semanticRole = "editor",
                                observedEvidence = if (changed) setOf(DiveObservationEvidence.SCREEN_CHANGED) else emptySet()))
                            finish(owner, DiveTaskResult("Android accepted input, but the editor changed or could not be bound. Review it directly; nothing was posted.")); return
                        }
                        draft = DiveDraft(proof, bound.command.text.orEmpty())
                        record(owner, DiveActionReceipt(step, "Enter text in selected field",
                            if (proof.changeObserved) "Android reported text change; exact contents require owner review"
                            else "Android accepted input; no text-change event; exact contents require owner review",
                            bound.command.kind, true, changed, proof.changeObserved,
                            inputAcceptedForReview = true, targetLabel = "Editable field", semanticRole = "editor",
                            observedEvidence = buildSet {
                                if (changed) add(DiveObservationEvidence.SCREEN_CHANGED)
                                if (proof.changeObserved) add(DiveObservationEvidence.EDITOR_CHANGE_EVENT)
                            }))
                        staleAttempts = 0
                        break
                    }
                    record(owner, DiveActionReceipt(step, receiptLabel(bound),
                        if (bound.draft != null) {
                            if (changed) "Android accepted approved draft action; screen changed; delivery unverified"
                            else "Android accepted approved draft action; delivery unverified"
                        } else if (appVisible) "Android accepted launch; requested app visible"
                        else if (changed) "Android accepted; live screen changed"
                        else if (reaction != null) "Android accepted reaction; status not visible; no repeat"
                        else "Android accepted; result not visible",
                        bound.command.kind, true, changed, targetLabel = receiptTarget(bound), semanticRole = receiptRole(bound),
                        observedEvidence = buildSet {
                            if (changed) add(DiveObservationEvidence.SCREEN_CHANGED)
                            if (appVisible) add(DiveObservationEvidence.APP_VISIBLE)
                        }, targetPackage = bound.launch?.packageName ?: bound.screen.packageName))
                    if (bound.draft != null) {
                        draft = null
                        // One reviewed submission. If Android observed a change, ask ILMU only to assess
                        // the current evidence; never accept a second mutation even if the model requests one.
                        if (!changed) {
                            finishAssessment(owner, DiveObjectiveAssessment(DiveObjectiveStatus.UNVERIFIED,
                                "Android accepted the approved draft action; delivery unverified and no visible change. Review it directly; nothing was repeated.")); return
                        }
                        assessmentOnly = true
                        assessmentAttempts = 0
                        staleAttempts = 0
                        break
                    }
                    if (appVisible) {
                        DiveObjectiveVerification.localLaunchProof(goal, observedAfter, state.value.receipts)?.let {
                            finishAssessment(owner, it); return
                        }
                    }
                    // Any accepted-but-unobserved effect is terminal owner review, even a reaction.
                    if (!(if (bound.launch != null) appVisible else changed)) {
                        finishAssessment(owner, DiveObjectiveAssessment(DiveObjectiveStatus.UNVERIFIED,
                            "Android accepted the action, but its outcome was not observed. Review it before another task; nothing was repeated.")); return
                    }
                    staleAttempts = 0
                    break
                }
            }
            finish(owner, DiveTaskResult("Device action budget reached. Review the receipts before continuing."))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Exceptions may contain private prompt or provider response details. Never publish them.
            finish(owner, DiveTaskResult("Dive could not complete the task safely. Nothing was retried."))
        } finally {
            synchronized(this) {
                if (current(owner)) finish(owner, DiveTaskResult("Dive task interrupted.", cancelled = true))
            }
        }
    }

    private fun receiptLabel(action: DiveBoundAction): String = when {
        action.command.kind == DiveActionKind.TYPE_TEXT -> "Enter text in selected field"
        action.draft != null -> "Approved draft action: ${action.element?.label.orEmpty()} in ${action.screen.packageName}"
        else -> action.description
    }
    private fun receiptTarget(action: DiveBoundAction): String =
        action.element?.label ?: action.launch?.label.orEmpty()
    private fun receiptRole(action: DiveBoundAction): String = when {
        action.draft != null -> "draft_submission"
        action.command.kind == DiveActionKind.TYPE_TEXT -> "editor"
        action.command.kind == DiveActionKind.OPEN_APP -> "app_launch"
        action.command.kind in setOf(DiveActionKind.SCROLL, DiveActionKind.SWIPE, DiveActionKind.BACK) -> "navigation"
        DiveObservationPolicy.reactionControl(receiptTarget(action)) -> "reaction"
        receiptTarget(action).lowercase().trim() in setOf("comment", "comments", "reply", "komen", "balas", "评论", "回复") -> "comment_entry"
        else -> "control"
    }
}

internal data class DiveVoiceInterruption(
    val interrupted: Boolean = false,
    val acceptedActions: Int = 0,
    val unverifiedEffects: Int = 0,
)

/** Safe, bounded metadata. Editable values never enter this type; identity is local-only. */
internal data class DiveElement(
    val index: Int,
    val label: String,
    val action: String,
    val identity: String = "",
    val kinds: Set<DiveActionKind> = when (action) {
        "tap" -> setOf(DiveActionKind.TAP)
        "scroll" -> setOf(DiveActionKind.SCROLL, DiveActionKind.SWIPE)
        else -> emptySet()
    },
    val directions: Set<DiveDirection> = emptySet(),
    val editable: Boolean = false,
    val uniqueEditable: Boolean = false,
    val stableKey: String = identity,
    val locationHint: String = "",
)
