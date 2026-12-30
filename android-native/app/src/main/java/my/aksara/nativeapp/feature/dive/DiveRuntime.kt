package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
    )

    private val controller = DiveController(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    val state = controller.state
    fun begin() = controller.begin()
    fun stop() = controller.stop()
    fun observeFromDevice(port: DiveDevicePort, generation: Long, screen: DiveScreen) =
        controller.observeFromDevice(port, generation, screen)
    fun ownsDevice(port: DiveDevicePort) = controller.ownsDevice(port)
    fun attachDevice(port: DiveDevicePort) = controller.attach(port)
    fun detachDevice(port: DiveDevicePort) = controller.detach(port)
    fun stopFromDevice(port: DiveDevicePort) = controller.stopFromDevice(port)
    fun startTask(goal: String, planner: DivePlanner): Boolean = controller.startTask(goal, planner) != null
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
    fun cancelVoiceTask(expectedGeneration: Long) = controller.cancelVoiceTask(expectedGeneration)
    suspend fun runArmedVoiceTask(goal: String, planner: DivePlanner,
        expectedGeneration: Long = state.value.session.generation): DiveTaskResult? =
        controller.runArmedVoiceTask(goal, planner, expectedGeneration)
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

    internal class Task(val generation: Long, val voice: Boolean) {
        val result = CompletableDeferred<DiveTaskResult>()
        var job: Job? = null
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
        // Main.immediate may resume awaiters synchronously. Publish invalidation before completing
        // or cancelling them, so neither a voice receipt nor a replan can revive the old state.
        mutable.value = next
        waiter?.wait?.cancel()
        old?.job?.cancel()
        old?.result?.complete(DiveTaskResult(
            "Dive stopped. An action already accepted by Android cannot be undone by Stop.", cancelled = true,
            acceptedSteps = previous.receipts.count { it.accepted },
            verifiedSteps = previous.receipts.count { it.screenChanged }))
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
        val next = old.copy(revision = old.revision + 1, packageName = bounded.packageName,
            elements = bounded.elements, screen = bounded, pendingApproval = null)
        mutable.value = next
        waiter?.wait?.complete(Response.STALE)
        return next
    }

    @Synchronized fun startTask(goal: String, planner: DivePlanner, voice: Boolean = false): Task? {
        val old = mutable.value
        val port = device ?: return null
        if (!old.session.isActive || old.session.taskRunning || task != null || goal.isBlank() ||
            goal.any(DiveText::unsafeControl) || NativeSensitiveInput.detected(goal)) return null
        val owner = Task(old.session.generation, voice)
        task = owner
        mutable.value = old.copy(session = old.session.copy(phase = DivePhase.PLANNING),
            goal = goal.trim(), step = 0, receipts = emptyList(), pendingApproval = null,
            statusText = "Planning", voiceTaskArmed = false)
        owner.job = scope.launch(start = CoroutineStart.LAZY) { execute(owner, goal.trim(), planner, port) }
        owner.job?.start()
        return owner
    }

    @Synchronized fun armVoiceTask(expectedGeneration: Long = mutable.value.session.generation): Boolean {
        val old = mutable.value
        if (old.session.generation != expectedGeneration || !old.session.isActive || old.session.taskRunning || task != null || device == null) return false
        mutable.value = old.copy(voiceTaskArmed = true)
        return true
    }
    @Synchronized fun disarmVoiceTask(expectedGeneration: Long = mutable.value.session.generation) {
        if (mutable.value.session.generation == expectedGeneration)
            mutable.value = mutable.value.copy(voiceTaskArmed = false)
    }
    @Synchronized fun cancelVoiceTask(expectedGeneration: Long) {
        if (mutable.value.session.generation != expectedGeneration) return
        disarmVoiceTask(expectedGeneration)
        task?.takeIf { it.voice }?.let(::cancelOwned)
    }

    /** Only a local, explicit one-shot arm can route a speech transcript into control. */
    suspend fun runArmedVoiceTask(goal: String, planner: DivePlanner,
        expectedGeneration: Long = mutable.value.session.generation): DiveTaskResult? {
        val owner = synchronized(this) {
            if (mutable.value.session.generation != expectedGeneration || !mutable.value.voiceTaskArmed) return null
            disarmVoiceTask(expectedGeneration)
            startTask(goal, planner, voice = true)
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
        invalidateTask(mutable.value.copy(session = mutable.value.session.copy(phase = DivePhase.FAILED),
            pendingApproval = null, statusText = "Task cancelled", voiceTaskArmed = false))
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
        val next = mutable.value.session.accept(owner.generation, phase)
        if (next.phase != phase) return false
        mutable.value = mutable.value.copy(session = next, statusText = status, step = step)
        return true
    }

    @Synchronized private fun requestApproval(owner: Task, bound: DiveBoundAction): CompletableDeferred<Response>? {
        if (!current(owner) || mutable.value.revision != bound.revision || mutable.value.screen != bound.screen) return null
        val deferred = CompletableDeferred<Response>()
        approvalWait = ApprovalWait(bound, deferred)
        mutable.value = mutable.value.copy(session = mutable.value.session.copy(phase = DivePhase.AWAITING_CONFIRMATION),
            statusText = "Confirm action", pendingApproval = DivePendingApproval(
                bound.generation, bound.revision, bound.actionId, bound.description))
        return deferred
    }

    @Synchronized private fun prepareDispatch(owner: Task, bound: DiveBoundAction, approval: DiveApproval?): Boolean {
        val snapshot = mutable.value
        if (!current(owner) || snapshot.revision != bound.revision || snapshot.screen != bound.screen ||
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
            val receipt = DiveActionReceipt(snapshot.step, receiptLabel(bound), "Android accepted; verification pending",
                bound.command.kind, true, false)
            mutable.value = mutable.value.copy(receipts = mutable.value.receipts.filterNot { it.step == receipt.step } + receipt)
        }
        return result
    }

    @Synchronized fun manualTapOnce(tap: DiveManualTap, expectedPort: DiveDevicePort? = null, call: () -> Boolean): Boolean =
        (expectedPort == null || device === expectedPort) && DiveManualTapGate.matches(mutable.value, tap) && call()

    @Synchronized private fun record(owner: Task, receipt: DiveActionReceipt) {
        if (current(owner)) mutable.value = mutable.value.copy(receipts = mutable.value.receipts.filterNot { it.step == receipt.step } + receipt)
    }
    @Synchronized private fun finish(owner: Task, result: DiveTaskResult) {
        if (!current(owner)) return
        approvalWait = null
        dispatchGrant = null
        task = null
        mutable.value = mutable.value.copy(session = mutable.value.session.copy(
            phase = if (result.successful) DivePhase.COMPLETED else DivePhase.FAILED),
            statusText = result.message, pendingApproval = null)
        owner.result.complete(result.copy(
            acceptedSteps = mutable.value.receipts.count { it.accepted },
            verifiedSteps = mutable.value.receipts.count { it.screenChanged }))
    }

    private suspend fun execute(owner: Task, goal: String, planner: DivePlanner, port: DiveDevicePort) {
        try {
            var staleAttempts = 0
            // Side-effect budgets constrain only one device task, not normal chat or model reasoning.
            for (step in 1..24) {
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (!phase(owner, DivePhase.PLANNING, "Planning step $step", step)) return
                    val before = observe(owner.generation, port.currentScreen())
                    if (!current(owner)) return
                    if (before.screen.protectedSurface) {
                        finish(owner, DiveTaskResult("This screen needs your direct attention.")); return
                    }
                    val choice = planner.next(DivePlannerInput(goal, before.screen, before.receipts))
                    currentCoroutineContext().ensureActive()
                    if (!current(owner)) return
                    val refreshed = observe(owner.generation, port.currentScreen())
                    if (refreshed.revision != before.revision) {
                        if (++staleAttempts <= 3) continue
                        finish(owner, DiveTaskResult("Screen kept changing before an action could be bound.")); return
                    }
                    if (choice is DivePlan.Finish) {
                        val accepted = before.receipts.count { it.accepted }
                        val verified = before.receipts.count { it.screenChanged }
                        // The planner's conclusion and OS receipts are different claims.
                        val result = "Planner ${if (choice.completed) "finished" else "stopped"}: ${choice.message}. " +
                            "$accepted action(s) accepted by Android; $verified visible screen change(s)."
                        finish(owner, DiveTaskResult(result, successful = choice.completed && accepted > 0 && accepted == verified,
                            spokenReceipt = "Dive ${if (choice.completed) "finished" else "stopped"}. " +
                                 "$accepted action(s) accepted by Android; $verified visible screen change(s).",
                            acceptedSteps = accepted, verifiedSteps = verified)); return
                    }
                    val bound = DiveActionBinder.bind(owner.generation, before.revision, before.screen,
                        choice as DivePlan.Action, port, UUID.randomUUID().toString(), goal)
                    if (bound == null) {
                        finish(owner, DiveTaskResult("That action could not be bound to a supported live control.")); return
                    }
                    var approval: DiveApproval? = null
                    when (DiveExecutionPolicy.decide(bound.proposed, before.revision)) {
                        DiveDecision.NEED_CONFIRMATION -> {
                            val waiter = requestApproval(owner, bound)
                            if (waiter == null) {
                                if (++staleAttempts <= 3) continue
                                finish(owner, DiveTaskResult("Screen changed before confirmation.")); return
                            }
                            when (waiter.await()) {
                                Response.APPROVE -> approval = DiveApproval(bound.actionId, bound.revision)
                                Response.DECLINE -> {
                                    finish(owner, DiveTaskResult("Action declined; nothing further was sent.")); return
                                }
                                Response.STALE -> {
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
                    val dispatchSnapshot = observe(owner.generation, port.currentScreen())
                    if (!current(owner)) return
                    if (dispatchSnapshot.revision != bound.revision || dispatchSnapshot.screen != bound.screen) {
                        if (++staleAttempts <= 3) continue
                        finish(owner, DiveTaskResult("Screen changed after approval; no action was dispatched.")); return
                    }
                    if (!prepareDispatch(owner, bound, approval)) {
                        if (!current(owner)) return
                        finish(owner, DiveTaskResult("Action grant expired before dispatch.")); return
                    }
                    val dispatched = try { port.dispatch(bound, approval) }
                    finally { synchronized(this) { dispatchGrant = null } }
                    if (dispatched != DiveDispatch.ACCEPTED) {
                        record(owner, DiveActionReceipt(step, receiptLabel(bound), dispatched.name.lowercase(),
                            bound.command.kind, false, false))
                        // A stale target was not sent. A rejected/unknown dispatch is never replayed.
                        if (dispatched == DiveDispatch.STALE && ++staleAttempts <= 3) continue
                        finish(owner, DiveTaskResult("Android did not accept the action. Nothing was replayed.")); return
                    }
                    // Record the accepted dispatch before waiting; Stop cannot imply it was undone.
                    record(owner, DiveActionReceipt(step, receiptLabel(bound), "Android accepted; verification pending",
                        bound.command.kind, true, false))
                    if (!phase(owner, DivePhase.VERIFYING, "Checking step $step")) return
                    var changed = false
                    for (attempt in 0..10) {
                        currentCoroutineContext().ensureActive()
                        if (attempt > 0) sleep(250)
                        if (!current(owner)) return
                        val after = observe(owner.generation, port.currentScreen()).screen
                        changed = if (bound.launch != null) after.packageName == bound.launch.packageName
                            else after != bound.screen && !after.protectedSurface
                        if (changed) break
                    }
                    record(owner, DiveActionReceipt(step, receiptLabel(bound),
                        if (changed) "Android accepted; live screen changed" else "Android accepted; result not visible",
                        bound.command.kind, true, changed))
                    // Never auto-repeat an accepted action when its outcome is unknown.
                    if (!changed) {
                        finish(owner, DiveTaskResult("Android accepted the action, but its outcome was not visible. Review it before continuing.")); return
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

    private fun receiptLabel(action: DiveBoundAction): String =
        if (action.command.kind == DiveActionKind.TYPE_TEXT) "Enter text in selected field"
        else action.description
}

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
)
