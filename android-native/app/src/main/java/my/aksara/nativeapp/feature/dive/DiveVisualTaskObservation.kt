package my.aksara.nativeapp.feature.dive

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.NativeCognitivePlan
import my.aksara.nativeapp.core.platform.NativeLocalOcr
import my.aksara.nativeapp.feature.chat.OneQuestion
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Ephemeral visual sub-step of DiveRuntime's current task, not a second action controller. All ownership is local. */
internal class DiveVisualTaskObservation(private val service: DiveAccessibilityService, private val scope: CoroutineScope) {
    data class State(val request: DiveVisualTaskRequest? = null, val phase: String = "", val message: String = "",
        val preview: Bitmap? = null, val target: DiveVisualTarget? = null)
    private data class Frame(val bitmap: Bitmap, val bounds: DiveVisualGeometry.Bounds, val capturedAt: Long)
    private class Pending(val request: DiveVisualTaskRequest) {
        val result = CompletableDeferred<DiveVisualStepResult>()
        val proof = DiveVisualCommandGate(request.actionId)
        var original: Frame? = null
        var target: DiveVisualTarget? = null
        var dispatching = false
        var accepted = false
        var sessionConsent: DiveVisualSessionGrant? = null
        var localWords: String = ""
    }
    private val mutable = MutableStateFlow(State())
    val state = mutable.asStateFlow()
    private val grantState = MutableStateFlow<DiveVisualSessionGrant?>(null)
    val sharing = grantState.asStateFlow()
    private var pending: Pending? = null
    private var job: Job? = null
    // A visual reaction has no stable semantic node ID. Never toggle another reaction on the
    // same feed/window/task until a verified navigation/scroll establishes a new target context.
    private data class ReactionPin(val taskId:String,val packageName:String,val windowId:Int,val step:Int)
    private var reactionPin:ReactionPin? = null

    suspend fun run(request: DiveVisualTaskRequest): DiveVisualStepResult {
        if (Build.VERSION.SDK_INT < 34 || pending != null || request.taskId.isBlank() || request.screen.protectedSurface ||
            request.screen.elements.any { it.editable } || request.screen.packageName.isBlank())
            return DiveVisualStepResult(false,false,"Window visual grounding is unavailable or protected.")
        val old=reactionPin
        if(old!=null && (old.taskId!=request.taskId || old.packageName!=request.screen.packageName || old.windowId!=request.screen.windowId ||
            DiveRuntime.state.value.receipts.any { it.step>old.step && it.accepted && it.screenChanged &&
                it.kind in setOf(DiveActionKind.SCROLL,DiveActionKind.SWIPE,DiveActionKind.BACK,DiveActionKind.OPEN_APP) })) reactionPin=null
        val owner = Pending(request)
        pending = owner
        if (!before(owner)) { pending = null; return DiveVisualStepResult(false,false,"Visual request is stale.") }
        val existing = grantState.value
        val current = DiveRuntime.state.value
        if (existing != null && (!existing.admits(request) ||
                !existing.active(current.session,current.screen,DiveRuntime.ownsDevice(service),current.taskId))) grantState.value = null
        owner.sessionConsent = grantState.value?.takeIf { it.admits(request) }
        mutable.value = State(request,"capture","Semantic controls were insufficient. Choose a one-time app sharing grant or manual capture.")
        if (owner.sessionConsent != null) capture(request.actionId)
        return try { owner.result.await() }
        finally { if (pending === owner) clear(owner) }
    }

    private fun alive(owner: Pending): Boolean = pending === owner && DiveRuntime.ownsDevice(service) &&
        DiveRuntime.state.value.session.let { it.isActive && it.generation == owner.request.generation }

    private fun before(owner: Pending): Boolean {
        if (!alive(owner)) return false
        val snapshot = DiveRuntime.state.value
        return snapshot.session.phase == DivePhase.AWAITING_CONFIRMATION && snapshot.revision == owner.request.revision &&
            snapshot.screen == owner.request.screen && service.currentScreen() == owner.request.screen
    }

    private fun sessionAllowed(owner: Pending): Boolean {
        val grant = owner.sessionConsent ?: return false
        val snapshot = DiveRuntime.state.value
        return grantState.value === grant && grant.admits(owner.request) &&
            grant.active(snapshot.session,snapshot.screen,DiveRuntime.ownsDevice(service),snapshot.taskId)
    }

    /** Only the visible owner button may grant this app/task scope. */
    fun grantForTask(id:String):Boolean {
        val owner = request(id,"capture") ?: return false
        val grant = DiveVisualSessionGrant.issue(owner.request) ?: return false
        val current = DiveRuntime.state.value
        if (!grant.active(current.session,current.screen,DiveRuntime.ownsDevice(service),current.taskId)) return false
        grantState.value = grant
        owner.sessionConsent = grant
        capture(id)
        return true
    }

    /** Revoke cancels any outstanding automatic capture/share/gesture. No accepted OS gesture is replayed. */
    fun revoke() {
        grantState.value = null
        val owner = pending ?: return
        if (owner.sessionConsent != null) cancel()
    }

    fun sync(snapshot: DiveRuntime.Snapshot) {
        val grant = grantState.value
        if (grant != null && !grant.active(snapshot.session,snapshot.screen,DiveRuntime.ownsDevice(service),snapshot.taskId)) revoke()
        val owner = pending ?: return
        if (!alive(owner)) { cancel(); return }
        if (!owner.dispatching && (snapshot.session.phase != DivePhase.AWAITING_CONFIRMATION ||
            snapshot.revision != owner.request.revision || snapshot.screen != owner.request.screen))
            finish(owner,false,false,"Screen changed before visual approval; no gesture was sent.")
    }

    fun cancel() {
        grantState.value = null
        val owner = pending ?: return
        val accepted = owner.accepted
        val kind = owner.target?.kind ?: DiveActionKind.TAP
        val reaction = owner.target?.let { it.kind == DiveActionKind.TAP && DiveObservationPolicy.reactionControl(it.label) } == true
        clear(owner)
        owner.result.complete(DiveVisualStepResult(accepted,false,
            if (accepted) "Stopped after Android accepted a gesture; outcome unknown." else "Visual action cancelled before dispatch.",kind,reaction))
    }
    private fun clear(owner: Pending) {
        if (pending !== owner) return
        pending = null
        job?.cancel(); job = null
        owner.original = null; owner.target = null; owner.localWords = ""
        mutable.value = State()
        // Preview may still be drawing in Compose; drop references, never persist the pixels.
    }
    private fun finish(owner: Pending, accepted: Boolean, changed: Boolean, detail: String,
        evidence:Set<DiveObservationEvidence> = emptySet()) {
        if (pending !== owner) return
        val kind = owner.target?.kind ?: DiveActionKind.TAP
        val reaction = owner.target?.let { it.kind == DiveActionKind.TAP && DiveObservationPolicy.reactionControl(it.label) } == true
        pending = null
        val work = job; job = null
        work?.cancel()
        owner.original = null; owner.target = null; owner.localWords = ""
        mutable.value = State()
        owner.result.complete(DiveVisualStepResult(accepted,changed,detail,kind,reaction,evidence))
    }

    private fun request(id: String, phase: String): Pending? = pending?.takeIf {
        it.request.actionId == id && mutable.value.phase == phase && before(it) &&
            (it.sessionConsent == null || sessionAllowed(it))
    }

    /** First explicit request: one screenshot stays in RAM, then the existing local OCR privacy check. */
    fun capture(id: String) {
        val owner = request(id,"capture") ?: return
        mutable.value = State(owner.request,"capturing","Capturing and reading the current window locally…")
        job = scope.launch {
            var frame: Frame? = null
            try {
                frame = captureFrame(owner) { before(owner) }
                val words = NativeLocalOcr.readBitmap(service, requireNotNull(frame.bitmap.copy(Bitmap.Config.ARGB_8888,false)))
                currentCoroutineContext().ensureActive()
                if (DiveVisualPolicy.protectsImage(words)) {
                    if (owner.sessionConsent != null) grantState.value = null
                    throw IOException("Protected window")
                }
                if (!before(owner) || (owner.sessionConsent != null && !sessionAllowed(owner)))
                    throw IOException("Changed window or permission")
                owner.localWords = words
                check(owner.proof.observe(frame.capturedAt))
                owner.original = frame
                mutable.value = State(owner.request,"preview","Review this frozen image. Nothing has left your device.",frame.bitmap)
                frame = null // held by the preview, then exact target approval
                if (owner.sessionConsent != null && sessionAllowed(owner)) ground(id)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { finish(owner,false,false,"Visual capture or local privacy check failed; no image was sent.") }
            catch (_: OutOfMemoryError) { finish(owner,false,false,"Insufficient device memory; no image was sent.") }
            finally { frame?.bitmap?.recycle() }
        }
    }

    /** Second choice authorizes this single image + original task goal for grounded Vision inference. */
    fun ground(id: String) {
        val owner = request(id,"preview") ?: return
        val frame = owner.original ?: return
        mutable.value = State(owner.request,"grounding","Finding one missing visible target with Adaptive Vision…")
        job = scope.launch {
            try {
                val encoded = withContext(Dispatchers.IO) {
                    val bytes = ByteArrayOutputStream().use { out -> check(frame.bitmap.compress(Bitmap.CompressFormat.JPEG,85,out)); out.toByteArray() }
                    try { check(bytes.size in 1..3_000_000); android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP) }
                    finally { bytes.fill(0) }
                }
                if (!before(owner) || (owner.sessionConsent != null && !sessionAllowed(owner))) throw IOException("Stale window or permission")
                val body = DiveVisualGrounding.payload(encoded,owner.request.goal,owner.request.screen,NativeCognitivePlan.savedMode(service))
                    ?: throw IOException("Protected task")
                var terminal: ChatEvent.Done? = null
                OneQuestion.api(service.applicationContext).chat(body).collect { if (it is ChatEvent.Done) { if (terminal != null) throw IOException("Multiple grounding receipts"); terminal=it } }
                currentCoroutineContext().ensureActive()
                val done = terminal ?: throw IOException("Missing reply")
                if (!before(owner) || (owner.sessionConsent != null && !sessionAllowed(owner)) || done.partial || done.nativeAction != null || done.actionTurn?.calls?.isNotEmpty() == true || done.toolsUsed.isNotEmpty() || done.sources.isNotEmpty())
                    throw IOException("Stale or non-grounding reply")
                val target = DiveVisualGrounding.parse(done.reply) ?: throw IOException("No safe visual target")
                if (!DiveVisualGrounding.missingSemanticTarget(owner.request.screen,target)) throw IOException("Use the semantic target")
                if(target.kind==DiveActionKind.TAP && DiveObservationPolicy.reactionControl(target.label) && (reactionPin!=null || owner.request.reactionAlreadyAccepted))
                    throw IOException("A reaction was already admitted in this task context")
                owner.target = target
                val grant = owner.sessionConsent
                val routine = if (grant != null && sessionAllowed(owner)) {
                    val targetWords = if (target.kind == DiveActionKind.TAP) {
                        try { readTarget(frame.bitmap,target) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { "" } // insufficient local proof, retain exact marked approval
                    } else ""
                    currentCoroutineContext().ensureActive()
                    sessionAllowed(owner) && grant.admitsRoutine(owner.request,target,targetWords,owner.localWords)
                } else false
                if (routine) {
                    mutable.value = State(owner.request,"routine","Checking routine navigation under your active visual permission.")
                    if (!approveOnce(id,automatic = true))
                        finish(owner,false,false,"Visual permission or screen changed; no gesture was sent.")
                    return@launch
                }
                val marked = mark(frame.bitmap,target)
                mutable.value = State(owner.request,"approval","${target.description()} in ${owner.request.screen.packageName}. Check the marked target. Approval permits a fresh local verification image and one gesture only.",marked,target)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { finish(owner,false,false,"No certain missing visual target was admitted. No gesture was sent.") }
        }
    }

    /** A user-approved marker is not enough: capture a strictly newer frame and prove the live gesture corridor. */
    fun approve(id: String): Boolean = approveOnce(id,automatic = false)

    private fun approveOnce(id: String, automatic:Boolean): Boolean {
        val owner = request(id,if (automatic) "routine" else "approval") ?: return false
        if (automatic && !sessionAllowed(owner)) return false
        val target = owner.target ?: return false
        val original = owner.original ?: return false
        mutable.value = State(owner.request,"checking","Checking the exact target again before the one approved gesture.")
        job = scope.launch {
            var fresh: Frame? = null
            try {
                // The overlay collapses to its Stop bar; re-check actual higher windows after layout settles.
                delay(120)
                if (!before(owner) || (automatic && !sessionAllowed(owner))) throw IOException("Stale approval")
                fresh = captureFrame(owner) { before(owner) }
                val checked = fresh
                if (!owner.proof.freshProof(checked.capturedAt) || checked.bounds != original.bounds ||
                    checked.bitmap.width != original.bitmap.width || checked.bitmap.height != original.bitmap.height ||
                    !DiveVisualGrounding.missingSemanticTarget(owner.request.screen,target)) throw IOException("Changed geometry")
                // Adapted Freedive AgentVision.kt sameTargetPixels: compare the exact visual-only target and its surroundings,
                // never encoded byte lengths or entire dynamic video; a stale/changed tap region fails closed.
                if (target.kind !in setOf(DiveActionKind.SCROLL,DiveActionKind.SWIPE) && !sameTargetPixels(original.bitmap,checked.bitmap,target))
                    throw IOException("Changed target pixels")
                val route = route(checked.bounds,target,owner.request.screen) ?: throw IOException("No safe gesture corridor")
                if (!before(owner) || (automatic && !sessionAllowed(owner)) || !DiveVisualGeometry.isFresh(checked.capturedAt,SystemClock.uptimeMillis(),850L) ||
                    !unobscured(owner.request,checked.bounds,route.corridor)) throw IOException("Stale/obscured gesture")
                val completed = CompletableDeferred<Boolean>()
                val path = Path().apply {
                    moveTo(route.start.x.toFloat(),route.start.y.toFloat())
                    if (route.end != route.start) lineTo(route.end.x.toFloat(),route.end.y.toFloat())
                }
                val gesture = GestureDescription.Builder().setDisplayId(Display.DEFAULT_DISPLAY)
                    .addStroke(GestureDescription.StrokeDescription(path,0,when(target.kind) { DiveActionKind.TAP -> 65L; DiveActionKind.LONG_PRESS -> 650L; DiveActionKind.DRAG -> 500L; else -> 300L })).build()
                // One controller-owned authorization at the actual Android invocation. Android acceptance != completed gesture.
                // Adapted Freedive AgentGesture.kt agentPress/agentSwipe (MIT Larry Wang, 231a5fb9155ac2b49ae3afd0502310d77be811e8).
                owner.dispatching = true
                owner.accepted = DiveRuntime.dispatchVisualOnce(service,owner.request) {
                    if (!alive(owner) || (automatic && !sessionAllowed(owner)) || service.currentScreen() != owner.request.screen || !DiveVisualGeometry.isFresh(checked.capturedAt,SystemClock.uptimeMillis(),850L) ||
                        !unobscured(owner.request,checked.bounds,route.corridor) || !owner.proof.claim(owner.request.actionId)) false
                    else service.dispatchGesture(gesture,object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription) { if(owner.proof.acknowledge(owner.request.actionId,true,SystemClock.uptimeMillis())) completed.complete(true) }
                        override fun onCancelled(gestureDescription: GestureDescription) { if(owner.proof.acknowledge(owner.request.actionId,false,SystemClock.uptimeMillis())) completed.complete(false) }
                    },Handler(Looper.getMainLooper()))
                }
                if (!owner.accepted) { finish(owner,false,false,"Android refused the approved gesture; no replay."); return@launch }
                if(target.kind==DiveActionKind.TAP && DiveObservationPolicy.reactionControl(target.label))
                    reactionPin=ReactionPin(owner.request.taskId,owner.request.screen.packageName,owner.request.screen.windowId,DiveRuntime.state.value.step)
                mutable.value = State(owner.request,"dispatched","Android admitted one gesture. Checking its actual callback and visible result…")
                val callback = withTimeoutOrNull(2500L) { completed.await() }
                if (callback != true) { finish(owner,true,false,"Android admitted the gesture but completion was cancelled or unknown; no replay."); return@launch }
                delay(300)
                if (!alive(owner)) return@launch
                val live = service.currentScreen()
                DiveRuntime.observeFromDevice(service,owner.request.generation,live)
                val evidence = mutableSetOf<DiveObservationEvidence>()
                var changed = live != owner.request.screen && !live.protectedSurface
                if (changed) evidence += DiveObservationEvidence.SCREEN_CHANGED
                if (!changed && live == owner.request.screen) {
                    // Local post-action verification only, not another cloud image. A changed visual region is evidence, not proof of a transaction.
                    try {
                        val after = captureFrame(owner) { alive(owner) && service.currentScreen() == live }
                        try {
                            if (owner.proof.postProof(owner.request.actionId,after.capturedAt) && after.bounds == checked.bounds && after.bitmap.width == checked.bitmap.width && after.bitmap.height == checked.bitmap.height)
                                changed = if (target.kind !in setOf(DiveActionKind.SCROLL,DiveActionKind.SWIPE)) !sameTargetPixels(checked.bitmap,after.bitmap,target)
                                    else !checked.bitmap.sameAs(after.bitmap)
                            if (changed) evidence += DiveObservationEvidence.VISUAL_FRAME_CHANGED
                        } finally { after.bitmap.recycle() }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* No visible verification; never retry an accepted gesture. */ }
                }
                finish(owner,true,changed,if (changed) "Android gesture completed; semantic or local visual change observed, not external outcome proof."
                    else "Android gesture completed, but visible outcome was not verified; no replay.",evidence)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { finish(owner,owner.accepted,false,if (owner.accepted) "Gesture admitted; outcome unknown, no replay." else "Visual target became stale or obscured; no gesture was sent.") }
            finally { fresh?.bitmap?.recycle() }
        }
        return true
    }

    fun decline(id:String) { request(id,"approval")?.let { finish(it,false,false,"Visual action declined; no gesture was sent.") } }

    /** Only the same focused app window, never display capture/protected-window fallback. */
    private suspend fun captureFrame(owner: Pending, valid: () -> Boolean): Frame = suspendCancellableCoroutine { continuation ->
        if (Build.VERSION.SDK_INT < 34 || !valid()) { continuation.resumeWith(Result.failure(IOException("Unavailable window"))); return@suspendCancellableCoroutine }
        val bounds = windowBounds(owner.request) ?: run { continuation.resumeWith(Result.failure(IOException("No focused app window"))); return@suspendCancellableCoroutine }
        // Adapted Freedive AgentVision.kt agentImage, MIT Larry Wang at 231a5fb9155ac2b49ae3afd0502310d77be811e8.
        try {
            val started = SystemClock.uptimeMillis()
            service.takeScreenshotOfWindow(owner.request.screen.windowId,service.mainExecutor,object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    try {
                        if (!continuation.isActive) return
                        if (!valid() || windowBounds(owner.request) != bounds || result.timestamp !in started..SystemClock.uptimeMillis() || buffer.width.toLong() != bounds.width || buffer.height.toLong() != bounds.height) throw IOException("Window changed")
                        val hardware = Bitmap.wrapHardwareBuffer(buffer,result.colorSpace) ?: throw IOException("Image unavailable")
                        val image = try { software(hardware) } finally { hardware.recycle() }
                        if (!valid() || !continuation.isActive) {
                            image.recycle(); if (continuation.isActive) continuation.resumeWith(Result.failure(IOException("Window geometry changed"))); return
                        }
                        continuation.resumeWith(Result.success(Frame(image,bounds,result.timestamp)))
                    } catch (e: Exception) { if (continuation.isActive) continuation.resumeWith(Result.failure(e)) }
                    catch (_: OutOfMemoryError) { if (continuation.isActive) continuation.resumeWith(Result.failure(IOException("Image memory unavailable"))) }
                    finally { buffer.close() }
                }
                override fun onFailure(errorCode:Int) { if (continuation.isActive) continuation.resumeWith(Result.failure(IOException("Android denied the window image"))) }
            })
        } catch (e: Exception) { if (continuation.isActive) continuation.resumeWith(Result.failure(e)) }
    }

    private fun software(source:Bitmap):Bitmap {
        require(source.width > 0 && source.height > 0 && source.width.toLong()*source.height <= 16_000_000L)
        val copy = requireNotNull(source.copy(Bitmap.Config.ARGB_8888,false))
        val longest=maxOf(copy.width,copy.height)
        if (longest<=1600) return copy
        val scale=1600f/longest
        return try { Bitmap.createScaledBitmap(copy,(copy.width*scale).toInt().coerceAtLeast(1),(copy.height*scale).toInt().coerceAtLeast(1),true) }
        finally { copy.recycle() }
    }

    private fun windowBounds(request:DiveVisualTaskRequest):DiveVisualGeometry.Bounds? = runCatching {
        if (Build.VERSION.SDK_INT < 34 || service.magnificationController.magnificationConfig?.isActivated != false) return null
        val window = service.windows.singleOrNull { it.id == request.screen.windowId && it.displayId == Display.DEFAULT_DISPLAY } ?: return null
        if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION || !window.isActive || !window.isFocused || window.isInPictureInPictureMode) return null
        Rect().also(window::getBoundsInScreen).let { DiveVisualGeometry.Bounds(it.left,it.top,it.right,it.bottom).takeIf { b->b.valid } }
    }.getOrNull()

    /** Freedive AgentGesture.surface adaptation: actual app region minus all higher touchable windows and IME. */
    private fun unobscured(request:DiveVisualTaskRequest, bounds:DiveVisualGeometry.Bounds, corridor:DiveVisualGeometry.Bounds):Boolean = runCatching {
        if (windowBounds(request)!=bounds || !bounds.contains(corridor)) return false
        val windows=service.windows
        val app=windows.singleOrNull { it.id == request.screen.windowId && it.displayId == Display.DEFAULT_DISPLAY } ?: return false
        if (windows.any { it.displayId==app.displayId && it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD }) return false
        val region=Region().also(app::getRegionInScreen)
        val blockers=windows.filter { it.id!=app.id && it.displayId==app.displayId && it.layer>=app.layer }.map { other ->
            val cut=Region().also(other::getRegionInScreen); region.op(cut,Region.Op.DIFFERENCE)
            Rect().also(other::getBoundsInScreen).let { DiveVisualGeometry.Bounds(it.left,it.top,it.right,it.bottom) }
        }
        DiveVisualGeometry.isUnobscured(bounds,corridor,blockers) && !Region(Rect(corridor.left,corridor.top,corridor.right,corridor.bottom)).op(region,Region.Op.DIFFERENCE)
    }.getOrDefault(false)

    private data class Route(val start:DiveVisualGeometry.Point,val end:DiveVisualGeometry.Point,val corridor:DiveVisualGeometry.Bounds)
    private fun mapped(bounds:DiveVisualGeometry.Bounds,box:DiveVisualBox) =
        DiveVisualGeometry.mapBox(bounds,box.left,box.top,box.right,box.bottom)
    private fun route(bounds:DiveVisualGeometry.Bounds,target:DiveVisualTarget,screen:DiveScreen):Route? {
        val box=mapped(bounds,target.box()) ?: return null
        val center=DiveVisualGeometry.center(box) ?: return null
        val radius=(service.resources.displayMetrics.density*6f).toInt().coerceAtLeast(3)
        if (target.kind in setOf(DiveActionKind.TAP,DiveActionKind.LONG_PRESS)) {
            val contact=DiveVisualGeometry.corridor(bounds,center,radiusPx=radius) ?: return null
            if (!box.contains(contact) || intersectsBlockedControl(screen,contact)) return null
            return Route(center,center,contact)
        }
        val start:DiveVisualGeometry.Point; val end:DiveVisualGeometry.Point
        if(target.kind==DiveActionKind.DRAG) {
            val destination=target.destination ?: return null
            val toBox=mapped(bounds,destination) ?: return null
            val toCenter=DiveVisualGeometry.center(toBox) ?: return null
            if(!box.contains(DiveVisualGeometry.corridor(bounds,center,radiusPx=radius) ?: return null) ||
                !toBox.contains(DiveVisualGeometry.corridor(bounds,toCenter,radiusPx=radius) ?: return null))return null
            start=center;end=toCenter
        } else {
            val low=if(target.horizontal) DiveVisualGeometry.Point((box.left.toLong()+box.width/4).toInt(),center.y)
                else DiveVisualGeometry.Point(center.x,(box.top.toLong()+box.height/4).toInt())
            val high=if(target.horizontal) DiveVisualGeometry.Point((box.right.toLong()-1-box.width/4).toInt(),center.y)
                else DiveVisualGeometry.Point(center.x,(box.bottom.toLong()-1-box.height/4).toInt())
            if(target.direction==DiveDirection.FORWARD){start=high;end=low}else{start=low;end=high}
        }
        if(maxOf(kotlin.math.abs(start.y-end.y),kotlin.math.abs(start.x-end.x))<radius*6) return null
        val corridor=DiveVisualGeometry.corridor(bounds,start,end,radius*2) ?: return null
        if(target.kind in setOf(DiveActionKind.SCROLL,DiveActionKind.SWIPE) && !box.contains(corridor)) return null
        // A moving gesture may cross ordinary content (e.g. a clickable video player). Its explicit
        // path and meaningful travel are already verified. Never cross sensitive/editable controls.
        if (intersectsBlockedControl(screen,corridor)) return null
        return Route(start,end,corridor)
    }

    private fun intersectsBlockedControl(screen:DiveScreen,corridor:DiveVisualGeometry.Bounds):Boolean {
        for(element in screen.elements.filter { DiveVisualGrounding.blocksGesture(it) }) {
            val rect=Rect.unflattenFromString(element.identity.split('|').getOrNull(3) ?: return true) ?: return true
            val item=DiveVisualGeometry.Bounds(rect.left,rect.top,rect.right,rect.bottom)
            if(corridor.intersects(item)) return true
        }
        return false
    }

    private suspend fun readTarget(image:Bitmap,target:DiveVisualTarget):String {
        val box = mapped(DiveVisualGeometry.Bounds(0,0,image.width,image.height),target.box()) ?: return ""
        if (box.width < 12 || box.height < 12) return ""
        val crop = Bitmap.createBitmap(image,box.left,box.top,box.width.toInt(),box.height.toInt())
        val owned = if (crop === image) requireNotNull(image.copy(Bitmap.Config.ARGB_8888,false)) else crop
        return NativeLocalOcr.readBitmap(service,owned)
    }

    private fun mark(image:Bitmap,target:DiveVisualTarget):Bitmap {
        val marked=requireNotNull(image.copy(Bitmap.Config.ARGB_8888,true))
        val bounds=DiveVisualGeometry.Bounds(0,0,marked.width,marked.height)
        val box=requireNotNull(mapped(bounds,target.box()))
        val canvas=Canvas(marked)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.WHITE; style=Paint.Style.STROKE; strokeWidth=4f; setShadowLayer(2f,0f,0f,Color.BLACK) }
        fun rectangle(b:DiveVisualGeometry.Bounds) { canvas.drawRect(b.left.toFloat(),b.top.toFloat(),(b.right-1).toFloat(),(b.bottom-1).toFloat(),paint) }
        rectangle(box)
        val center=requireNotNull(DiveVisualGeometry.center(box))
        val destination=target.destination
        when {
            destination!=null -> {
                val endBox=requireNotNull(mapped(bounds,destination)); rectangle(endBox)
                val end=requireNotNull(DiveVisualGeometry.center(endBox))
                canvas.drawLine(center.x.toFloat(),center.y.toFloat(),end.x.toFloat(),end.y.toFloat(),paint)
                canvas.drawCircle(end.x.toFloat(),end.y.toFloat(),7f,paint)
            }
            target.kind !in setOf(DiveActionKind.SCROLL,DiveActionKind.SWIPE) -> canvas.drawCircle(center.x.toFloat(),center.y.toFloat(),7f,paint)
            else -> {
                val low=if(target.horizontal) box.left+box.width/4 else box.top+box.height/4
                val high=if(target.horizontal) box.right-1-box.width/4 else box.bottom-1-box.height/4
                val (from,to)=if(target.direction==DiveDirection.FORWARD)high to low else low to high
                val sign=if(to>from) -1 else 1
                if(target.horizontal) {
                    canvas.drawLine(from.toFloat(),center.y.toFloat(),to.toFloat(),center.y.toFloat(),paint)
                    canvas.drawLine(to.toFloat(),center.y.toFloat(),to+12f*sign,center.y-12f,paint)
                    canvas.drawLine(to.toFloat(),center.y.toFloat(),to+12f*sign,center.y+12f,paint)
                } else {
                    canvas.drawLine(center.x.toFloat(),from.toFloat(),center.x.toFloat(),to.toFloat(),paint)
                    canvas.drawLine(center.x.toFloat(),to.toFloat(),center.x-12f,to+12f*sign,paint)
                    canvas.drawLine(center.x.toFloat(),to.toFloat(),center.x+12f,to+12f*sign,paint)
                }
            }
        }
        return marked
    }

    private fun sameTargetPixels(before:Bitmap,after:Bitmap,target:DiveVisualTarget):Boolean =
        sameBoxPixels(before,after,target.box()) && (target.destination?.let { sameBoxPixels(before,after,it) } ?: true)

    private fun sameBoxPixels(before:Bitmap,after:Bitmap,target:DiveVisualBox):Boolean {
        if(before.width!=after.width || before.height!=after.height) return false
        val bounds=DiveVisualGeometry.Bounds(0,0,before.width,before.height)
        val box=mapped(bounds,target) ?: return false
        if(box.width<12 || box.height<12) return false
        val margin=maxOf(12,(minOf(box.width,box.height)/2).toInt())
        val area=Rect(box.left,box.top,box.right,box.bottom).apply { inset(-margin,-margin) }
        if(!area.intersect(0,0,before.width,before.height)) return false
        val first=Bitmap.createBitmap(before,area.left,area.top,area.width(),area.height())
        try {
            val second=Bitmap.createBitmap(after,area.left,area.top,area.width(),area.height())
            return try { first.sameAs(second) } finally { if(second!==after)second.recycle() }
        } finally { if(first!==before)first.recycle() }
    }
}
