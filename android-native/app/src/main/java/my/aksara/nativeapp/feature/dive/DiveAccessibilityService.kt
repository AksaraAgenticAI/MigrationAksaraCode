package my.aksara.nativeapp.feature.dive

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.content.IntentFilter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Opt-in observation/action bridge. All node and window operations run on the service main thread. */
internal class DiveAccessibilityService : AccessibilityService(), DiveDevicePort {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val visual = DiveVisualObservation(this, scope)
    internal val visualTask = DiveVisualTaskObservation(this, scope)
    override suspend fun visualStep(request: DiveVisualTaskRequest): DiveVisualStepResult = visualTask.run(request)
    private val inputTracker = DiveInputTracker()
    private var inputTaskId = ""
    private var overlay: DiveOverlay? = null
    private var observerJob: Job? = null
    private var observedGeneration = -1L
    private var screenReceiverRegistered = false
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                visual.cancel()
                visualTask.cancel()
                inputTracker.clear()
                DiveRuntime.stopFromDevice(this@DiveAccessibilityService)
                overlay?.hide()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        visual.cancel()
        visualTask.cancel()
        inputTracker.clear()
        if (observerJob != null) DiveRuntime.stopFromDevice(this)
        observerJob?.cancel()
        overlay?.close()
        overlay = DiveOverlay(this)
        DiveRuntime.attachDevice(this)
        DiveIslandRuntime.connect(this)
        if (!screenReceiverRegistered) {
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            screenReceiverRegistered = true
        }
        observerJob = scope.launch {
            combine(DiveRuntime.state, DiveIslandRuntime.hostVisible) { snapshot, visible ->
                snapshot to visible
            }.collectLatest { (snapshot, visible) ->
                if (!DiveRuntime.ownsDevice(this@DiveAccessibilityService)) {
                    visual.cancel()
                    visualTask.cancel()
                    overlay?.hide()
                    return@collectLatest
                }
                if (inputTaskId != snapshot.taskId || inputTracker.generation != snapshot.session.generation ||
                    !snapshot.session.taskRunning) {
                    inputTracker.clear()
                    inputTaskId = snapshot.taskId
                }
                visual.sync(snapshot)
                visualTask.sync(snapshot)
                DiveIslandRuntime.sync(this@DiveAccessibilityService, snapshot)
                if (snapshot.session.isActive && snapshot.session.generation != observedGeneration) {
                    observedGeneration = snapshot.session.generation
                    DiveRuntime.observeFromDevice(this@DiveAccessibilityService, observedGeneration, currentScreen())
                }
                if (snapshot.session.isActive && !snapshot.screen.protectedSurface && !locked() && !visible) overlay?.show() else overlay?.hide()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val session = DiveRuntime.state.value.session
        if (!session.isActive || !DiveRuntime.ownsDevice(this)) return
        if (locked()) { visual.cancel(); visualTask.cancel(); inputTracker.clear(); DiveRuntime.stopFromDevice(this); overlay?.hide(); return }
        // Re-read the actual active window even when event source is an excluded app or our overlay.
        // Returning early on an excluded event leaves a stale external target visible.
        val snapshot = DiveRuntime.state.value
        if (inputTaskId != snapshot.taskId) {
            inputTracker.clear()
            inputTaskId = snapshot.taskId
        }
        val scan = fresh()
        if (event?.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            val signal = inputSignal(event, scan, session.generation)
            if (signal != null && inputTracker.onTextChanged(signal) == DiveInputEventResult.INVALIDATED)
                DiveRuntime.invalidateInputObservation(this, session.generation)
        }
        DiveRuntime.observeFromDevice(this, session.generation, scan.screen)
        visual.sync(DiveRuntime.state.value)
        visualTask.sync(DiveRuntime.state.value)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.refreshGeometry()
        val session = DiveRuntime.state.value.session
        if (session.isActive) DiveRuntime.observeFromDevice(this, session.generation, currentScreen())
        visual.sync(DiveRuntime.state.value)
        visualTask.sync(DiveRuntime.state.value)
    }

    override fun onInterrupt() { visual.cancel(); visualTask.cancel(); inputTracker.clear(); DiveRuntime.stopFromDevice(this) }
    override fun onDestroy() {
        visual.cancel()
        visualTask.cancel()
        inputTracker.clear()
        DiveRuntime.detachDevice(this)
        if (screenReceiverRegistered) { unregisterReceiver(screenReceiver); screenReceiverRegistered = false }
        observerJob?.cancel()
        scope.cancel()
        DiveIslandRuntime.close(this)
        overlay?.close()
        overlay = null
        super.onDestroy()
    }

    private fun locked(): Boolean =
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false ||
            getSystemService(PowerManager::class.java)?.isInteractive != true

    private data class Target(val element: DiveElement, val node: AccessibilityNodeInfo)
    private data class Scan(val screen: DiveScreen, val targets: List<Target> = emptyList())

    private fun fresh(): Scan = try { freshWindow() }
    catch (_: RuntimeException) { Scan(DiveScreen(protectedSurface = true)) }

    private fun freshWindow(): Scan {
        if (locked()) return Scan(DiveScreen(protectedSurface = true))
        val root = rootInActiveWindow ?: return Scan(DiveScreen())
        val activePackage = root.packageName?.toString().orEmpty()
        if (!DiveObservationPolicy.allowedPackage(activePackage, packageName)) {
            // Own activity is deliberately an empty screen, so explicit open-app goals still work.
            return Scan(DiveScreen(windowId = root.windowId,
                protectedSurface = activePackage != packageName))
        }
        if (!DiveObservationPolicy.agentAllowedPackage(activePackage, packageName))
            return Scan(DiveScreen(windowId = root.windowId, protectedSurface = true))
        return compact(root, activePackage)
    }

    override fun currentScreen(): DiveScreen = fresh().screen

    // TYPE_VIEW_TEXT_CHANGED is metadata only. Never call event.text/beforeText or source.text.
    private fun inputSignal(event: AccessibilityEvent, scan: Scan, generation: Long): DiveTextChangedSignal? {
        val key = inputTracker.fieldKey ?: return null
        return try {
            val expected = scan.targets.singleOrNull { it.element.editable && it.element.uniqueEditable &&
                it.element.stableKey == key }
            val source = event.source
            val same = expected != null && source != null && source == expected.node &&
                source.isEditable && !protectedNode(source) && !scan.screen.protectedSurface
            DiveTextChangedSignal(generation, event.packageName?.toString().orEmpty(), event.windowId,
                if (same) key else null, event.eventTime, same)
        } catch (_: RuntimeException) {
            DiveTextChangedSignal(generation, event.packageName?.toString().orEmpty(), event.windowId,
                null, event.eventTime, false)
        }
    }

    override fun inputChangeObserved(bound: DiveBoundAction): Boolean = inputTracker.observed(bound)
    override fun sealInput(bound: DiveBoundAction): DiveInputProof? = inputTracker.seal(bound, fresh().screen)
    override fun isInputCurrent(proof: DiveInputProof): Boolean = inputTracker.current(proof, fresh().screen)

    /** Only the overlay's explicit user button calls this, on the service main thread. */
    internal fun manualTap(tap: DiveManualTap): Boolean {
        val old = DiveRuntime.state.value
        if (!DiveManualTapGate.matches(old, tap)) return false
        val scan = fresh()
        if (scan.screen != old.screen) {
            DiveRuntime.observeFromDevice(this, tap.generation, scan.screen)
            return false
        }
        val expected = old.screen.item(tap.index) ?: return false
        if (DiveActionKind.TAP !in expected.kinds ||
            DiveObservationPolicy.externalTextCommit(expected.label, old.elements.any { it.editable })) return false
        return DiveRuntime.manualTapOnce(this, tap) {
            val confirmed = fresh()
            if (confirmed.screen != old.screen) return@manualTapOnce false
            val target = confirmed.targets.getOrNull(tap.index)?.takeIf { it.element == expected } ?: return@manualTapOnce false
            try {
                !locked() && exactLiveTarget(target, confirmed.screen) &&
                    target.node.supports(AccessibilityNodeInfo.ACTION_CLICK) &&
                    target.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } catch (_: RuntimeException) { false }
        }
    }

    /** Only launchable applications, resolved locally by unique exact package/name; never enumerate to the model. */
    override fun resolveLaunch(name: String): DiveLaunchTarget? {
        if (locked() || name.isBlank()) return null
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcher, 0).mapNotNull { resolved ->
            val activity = resolved.activityInfo ?: return@mapNotNull null
            val pkg = activity.packageName
            if (!activity.enabled || !activity.exported || !DiveObservationPolicy.agentAllowedPackage(pkg, packageName))
                return@mapNotNull null
            val label = resolved.loadLabel(packageManager).toString()
            if (!pkg.equals(name.trim(), true) && !label.equals(name.trim(), true)) return@mapNotNull null
            DiveLaunchTarget(pkg, DiveObservationPolicy.shareableLabel(label) ?: pkg, activity.name)
        }.distinct().singleOrNull()
    }

    override fun dispatch(bound: DiveBoundAction, approval: DiveApproval?): DiveDispatch {
        val scan = fresh()
        if (scan.screen != bound.screen) {
            DiveRuntime.observeFromDevice(this, bound.generation, scan.screen)
            return DiveDispatch.STALE
        }
        if (scan.screen.protectedSurface) return DiveDispatch.BLOCKED
        val command = bound.command
        if (command.kind != DiveActionKind.OPEN_APP &&
            !DiveObservationPolicy.agentAllowedPackage(scan.screen.packageName, packageName)) return DiveDispatch.BLOCKED
        if (bound.draft != null && !inputTracker.current(bound.draft.proof, scan.screen)) return DiveDispatch.STALE
        if (bound.launch != null && resolveLaunch(command.app.orEmpty()) != bound.launch) return DiveDispatch.STALE
        return DiveRuntime.dispatchOnce(this, bound, approval) {
            // Stop/approval claim and the final synchronous OS invocation share the controller lock.
            if (locked()) return@dispatchOnce DiveDispatch.BLOCKED
            // Rebuild from the live root one final time; never use a node from a changed observation.
            val confirmed = fresh()
            if (confirmed.screen != bound.screen) return@dispatchOnce DiveDispatch.STALE
            val target = bound.element?.let { element ->
                confirmed.targets.getOrNull(element.index)?.takeIf { it.element == element }
                    ?: return@dispatchOnce DiveDispatch.STALE
            }
            if (target != null && !exactLiveTarget(target, confirmed.screen)) return@dispatchOnce DiveDispatch.STALE
            if (target != null && command.kind in setOf(DiveActionKind.TAP, DiveActionKind.LONG_PRESS) &&
                (DiveObservationPolicy.ownerOnlyCommit(target.element.label) ||
                    (bound.draft == null && DiveObservationPolicy.externalTextCommit(target.element.label,
                        confirmed.screen.elements.any { it.editable })))) return@dispatchOnce DiveDispatch.BLOCKED
            if (bound.draft != null && !inputTracker.current(bound.draft.proof, confirmed.screen))
                return@dispatchOnce DiveDispatch.STALE
            val accepted = try {
                when (command.kind) {
                    DiveActionKind.OPEN_APP -> {
                        val target = bound.launch ?: return@dispatchOnce DiveDispatch.BLOCKED
                        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                            .setClassName(target.packageName, target.activityName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    }
                    DiveActionKind.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
                    else -> {
                        val live = target?.node ?: return@dispatchOnce DiveDispatch.BLOCKED
                        when (command.kind) {
                            DiveActionKind.TAP -> live.supports(AccessibilityNodeInfo.ACTION_CLICK) &&
                                live.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                            DiveActionKind.LONG_PRESS -> live.supports(AccessibilityNodeInfo.ACTION_LONG_CLICK) &&
                                live.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                            DiveActionKind.SCROLL, DiveActionKind.SWIPE -> {
                                val action = if (command.direction == DiveDirection.FORWARD) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                                    else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                                live.supports(action) && live.performAction(action)
                            }
                            DiveActionKind.TYPE_TEXT -> {
                                if (!live.isEditable || !live.supports(AccessibilityNodeInfo.ACTION_SET_TEXT) ||
                                    bound.element?.uniqueEditable != true) return@dispatchOnce DiveDispatch.STALE
                                inputTaskId = DiveRuntime.state.value.taskId
                                if (!inputTracker.arm(bound, SystemClock.uptimeMillis())) return@dispatchOnce DiveDispatch.BLOCKED
                                live.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, command.text)
                                })
                            }
                            else -> false
                        }
                    }
                }
            } catch (_: RuntimeException) { false }
            if (command.kind == DiveActionKind.TYPE_TEXT) inputTracker.markAccepted(bound, accepted)
            // Once the reviewed action has been dispatched, this draft can never be replayed.
            if (bound.draft != null) inputTracker.clear()
            if (accepted) DiveDispatch.ACCEPTED else DiveDispatch.REJECTED
        }
    }

    private fun stableNodeKey(node: AccessibilityNodeInfo, path: String): String =
        listOf(path, node.viewIdResourceName.orEmpty(), node.className?.toString().orEmpty(),
            if (Build.VERSION.SDK_INT >= 33) node.uniqueId.orEmpty() else "", node.hashCode()).joinToString("|")

    private fun nodeIdentity(node: AccessibilityNodeInfo, path: String): String {
        val bounds = Rect().also(node::getBoundsInScreen)
        return listOf(path, node.viewIdResourceName.orEmpty(), node.className?.toString().orEmpty(),
            bounds.flattenToString(), node.isSelected, node.isChecked, node.isFocused).joinToString("|")
    }
    private fun exactLiveTarget(target: Target, screen: DiveScreen): Boolean = try {
        exactLiveNode(target, screen)
    } catch (_: RuntimeException) { false }

    private fun exactLiveNode(target: Target, screen: DiveScreen): Boolean {
        val node = target.node
        if (!node.refresh() || !node.isVisibleToUser || !node.isEnabled || protectedNode(node) ||
            node.windowId != screen.windowId || node.packageName?.toString() != screen.packageName) return false
        val path = target.element.identity.substringBefore('|')
        if (nodeIdentity(node, path) != target.element.identity ||
            stableNodeKey(node, path) != target.element.stableKey) return false
        val label = if (target.element.editable) {
            if (!node.isEditable) return false
            "Editable field"
        } else {
            if (DiveObservationPolicy.privateField(false, node.isEditable, node.className?.toString())) return false
            actionableLabel(node) ?: return false
        }
        val active = rootInActiveWindow ?: return false
        return label == target.element.label && active.windowId == screen.windowId &&
            active.packageName?.toString() == screen.packageName && !locked()
    }

    private fun actionableLabel(node: AccessibilityNodeInfo): String? {
        val content = (node.contentDescription ?: node.text)?.toString()
        if (!content.isNullOrBlank()) return DiveObservationPolicy.shareableLabel(content)
        return DiveObservationPolicy.resourceLabel(node.viewIdResourceName)
            ?: if (node.isScrollable) "Scrollable region" else null
    }

    private fun localPosition(node: AccessibilityNodeInfo, rootBounds: Rect): String {
        val bounds = Rect().also(node::getBoundsInScreen)
        if (rootBounds.width() <= 0 || rootBounds.height() <= 0 || bounds.isEmpty) return ""
        val x = ((bounds.centerX() - rootBounds.left).toLong() * 100 / rootBounds.width()).coerceIn(0, 100)
        val y = ((bounds.centerY() - rootBounds.top).toLong() * 100 / rootBounds.height()).coerceIn(0, 100)
        return "$x% across, $y% down the active app"
    }

    private fun AccessibilityNodeInfo.supports(id: Int): Boolean = actionList.any { it.id == id }

    /** No text getter on editable/password/sensitive nodes. Metadata is checked before traversal. */
    private fun authenticationNode(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword || (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive)) return true
        if (DiveObservationPolicy.sensitiveLabel(node.contentDescription?.toString()) ||
            DiveObservationPolicy.sensitiveLabel(node.viewIdResourceName) ||
            DiveObservationPolicy.sensitiveLabel(node.hintText?.toString())) return true
        return !DiveObservationPolicy.privateField(false, node.isEditable, node.className?.toString()) &&
            DiveObservationPolicy.sensitiveLabel(node.text?.toString())
    }
    private fun protectedNode(node: AccessibilityNodeInfo): Boolean {
        if (authenticationNode(node)) return true
        if (DiveObservationPolicy.privateField(false, node.isEditable, node.className?.toString())) return false
        val text = node.text?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty()
        return (text.isNotBlank() && DiveObservationPolicy.shareableLabel(text) == null) ||
            (description.isNotBlank() && DiveObservationPolicy.shareableLabel(description) == null)
    }

    private data class Queued(val node: AccessibilityNodeInfo, val depth: Int, val path: String)

    private fun compact(root: AccessibilityNodeInfo, activePackage: String): Scan {
        val result = ArrayList<Target>(80)
        val rootBounds = Rect().also(root::getBoundsInScreen)
        val queue = ArrayDeque<Queued>()
        queue.add(Queued(root, 0, "0"))
        // Adapted from AndroidWorld AccessibilityTreeCreator.kt processNodesInWindow
        // (Apache-2.0, AndroidWorld Authors; 55ddaf5edc6f6c25673aed343907d5b9dca66f84): enqueue first-seen nodes only.
        val seenNodes: HashSet<AccessibilityNodeInfo> = HashSet()
        seenNodes.add(root)
        var visited = 0
        var protectedSurface = false
        var editableCount = 0
        var traversalTruncated = false
        while (queue.isNotEmpty() && visited++ < 240) {
            val (node, depth, path) = queue.removeFirst()
            if (node.windowId != root.windowId || node.packageName?.toString() != activePackage) continue
            if (protectedNode(node)) {
                // Authentication/sensitive-data surface needs direct owner attention; isolated PII is
                // removed with its subtree instead of blocking ordinary non-private controls in the same app.
                if (authenticationNode(node)) protectedSurface = true
                continue // Whole private subtree excluded, never query its children.
            }
            val privateField = DiveObservationPolicy.privateField(false, node.isEditable, node.className?.toString())
            val readOnlyStatus = !privateField && (node.isHeading || node.isSelected ||
                node.liveRegion != android.view.View.ACCESSIBILITY_LIVE_REGION_NONE)
            if (node.isVisibleToUser && (node.isEnabled || readOnlyStatus)) {
                val actions = linkedSetOf<DiveActionKind>()
                val directions = linkedSetOf<DiveDirection>()
                val label: String?
                if (privateField) {
                    // Safe write-only metadata; don't call node.text, don't publish hint/description.
                    if (node.isEditable && node.supports(AccessibilityNodeInfo.ACTION_SET_TEXT)) {
                        editableCount++
                        actions.add(DiveActionKind.TYPE_TEXT)
                    }
                    label = if (actions.isEmpty()) null else "Editable field"
                } else {
                    if (node.isEnabled && node.isClickable && node.supports(AccessibilityNodeInfo.ACTION_CLICK)) actions.add(DiveActionKind.TAP)
                    if (node.isEnabled && node.isLongClickable && node.supports(AccessibilityNodeInfo.ACTION_LONG_CLICK)) actions.add(DiveActionKind.LONG_PRESS)
                    if (node.isEnabled && node.isScrollable && node.supports(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) directions.add(DiveDirection.FORWARD)
                    if (node.isEnabled && node.isScrollable && node.supports(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) directions.add(DiveDirection.BACKWARD)
                    if (directions.isNotEmpty()) {
                        actions.add(DiveActionKind.SCROLL)
                        actions.add(DiveActionKind.SWIPE)
                    }
                    // Safe visible headings and selected labels can support a read-only objective
                    // assessment. They never become controls and use the same privacy filter.
                    label = if (actions.isEmpty() && readOnlyStatus)
                        DiveObservationPolicy.shareableLabel((node.contentDescription ?: node.text)?.toString())
                    else actionableLabel(node)
                }
                val evidenceOnly = actions.isEmpty() && readOnlyStatus
                if (label != null && (actions.isNotEmpty() || evidenceOnly) && result.size < 80) {
                    // Path, resource id, window, bounds, role and state bind the exact target locally.
                    val identity = nodeIdentity(node, path)
                    val presentation = when {
                        evidenceOnly -> "evidence"
                        DiveActionKind.TAP in actions -> "tap"
                        DiveActionKind.SCROLL in actions -> "scroll"
                        DiveActionKind.LONG_PRESS in actions -> "long_press"
                        else -> "type_text"
                    }
                    result.add(Target(DiveElement(result.size, label, presentation, identity,
                        actions.toSet(), directions.toSet(), privateField,
                        stableKey = stableNodeKey(node, path), locationHint = localPosition(node, rootBounds)), node))
                }
            }
            // No traversal inside editable fields, even if Android failed to flag them as passwords.
            if (!privateField && node.childCount > 0) {
                if (depth >= 12 || node.childCount > 40) traversalTruncated = true
                if (depth < 12) {
                    for (i in 0 until minOf(node.childCount, 40)) {
                        if (seenNodes.size >= 240) {
                            traversalTruncated = true
                            break
                        }
                        node.getChild(i)?.takeIf { seenNodes.add(it) }?.let { queue.add(Queued(it, depth + 1, "$path.$i")) }
                    }
                }
            }
        }
        if (protectedSurface) return Scan(DiveScreen(activePackage, root.windowId, protectedSurface = true))
        val uniqueEditable = editableCount == 1 && queue.isEmpty() && !traversalTruncated
        // A dense feed may exceed the bounded tree. Android's exact input-focused editor is still
        // unambiguous within this active window; no existing field value is inspected.
        val inputFocus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val targets = result.map { target ->
            if (target.element.editable) target.copy(element = target.element.copy(uniqueEditable =
                uniqueEditable || (target.node.isFocused && inputFocus == target.node))) else target
        }
        return Scan(DiveScreen(activePackage, root.windowId, targets.map { it.element }), targets)
    }
}
