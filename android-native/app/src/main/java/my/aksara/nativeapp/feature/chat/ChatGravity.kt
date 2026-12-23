package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import my.aksara.nativeapp.core.design.aksaraEffectsAllowed

/**
 * Reverse Gravity: a shake loosens the visible Main Chat bubbles, which fall and collide on their own. When the reader
 * leaves them alone for two seconds, or taps, they are drawn back up to exactly where they belong.
 *
 * Only presentation moves. Every bubble keeps its place in the list and its real content; while Gravity is engaged its
 * own graphics layer is translated, rotated and scaled by the simulation, so text, media, streaming and Liquid Glass
 * are the live ones, not copies. Bodies are created from the bubbles on screen at that moment and dropped on return.
 * Main thread only.
 */
@Stable internal class ChatGravityController {
    private enum class Phase { IDLE, FALLING, RETURNING }
    private var phase by mutableStateOf(Phase.IDLE)
    /** Bubbles are away from home: they draw through a layer and the chat surface waits for the tap. */
    val engaged: Boolean get() = phase != Phase.IDLE
    val falling: Boolean get() = phase == Phase.FALLING
    /** The surface owns touches while bubbles are displaced, but not while the chat itself has called them back. */
    val holdsTouch: Boolean get() = engaged && !recalled
    private var recalled = false
    /** True only while something moves. The frame loop exists exactly as long as this is true. */
    var running by mutableStateOf(false); private set
    /** Advances once per simulated frame; read only inside layer blocks, so a frame never recomposes a bubble. */
    private var frame by mutableIntStateOf(0)

    private val world = GravityWorld()
    private val home = GravityReturn()
    private val nodes = ArrayList<GravityBubbleNode>()
    private val bodies = arrayOfNulls<GravityBubbleNode>(GravityWorld.MAX_BODIES)
    private val homeX = FloatArray(GravityWorld.MAX_BODIES)
    private val homeY = FloatArray(GravityWorld.MAX_BODIES)
    private var density = 1f
    private var lastFrame = 0L
    private var pending = 0f
    private var blend = 1f
    private var seed = 0
    val gravity = ScreenGravity()
    val idle = GravityIdle()
    var viewport: LayoutCoordinates? = null
    var fingerDown = false

    fun attach(node: GravityBubbleNode) { nodes.add(node) }
    fun detach(node: GravityBubbleNode) {
        nodes.remove(node)
        // A bubble left the list while it was falling: the layout is changing, so put everything back at once.
        if (node.slot >= 0) { node.slot = -1; snapHome() }
    }

    /** Let the bubbles on screen fall. [pushX]/[pushY] is the screen direction of the shake (unit length). */
    fun release(density: Float, pushX: Float, pushY: Float, now: Long = android.os.SystemClock.elapsedRealtimeNanos()): Boolean {
        if (engaged) return false
        val area = viewport?.takeIf { it.isAttached } ?: return false
        this.density = density
        val width = area.size.width / density - 2 * SIDE_INSET
        val height = area.size.height / density - 2 * END_INSET
        if (width < 80f || height < 80f) return false
        world.reset(width, height)
        for (index in nodes.indices) {
            val node = nodes[index]
            val place = node.coordinates?.takeIf { it.isAttached && it.size.width > 0 && it.size.height > 0 } ?: continue
            val top = area.localPositionOf(place, Offset.Zero)
            // Only what the reader can see takes part; the list also keeps a few items just outside the viewport.
            if (top.y >= area.size.height || top.y + place.size.height <= 0f) continue
            val w = place.size.width / density; val h = place.size.height / density
            val x = top.x / density - SIDE_INSET + w / 2f; val y = top.y / density - END_INSET + h / 2f
            val slot = world.add(x, y, w, h)
            if (slot < 0) continue
            bodies[slot] = node; node.slot = slot; homeX[slot] = x; homeY[slot] = y
        }
        if (world.count == 0) return false
        // No two shakes play out alike.
        seed = seed * 31 + now.toInt()
        world.launch(pushX, pushY, gravity.x, gravity.y, seed)
        idle.begin(now)
        recalled = false
        pending = 0f; blend = 1f; lastFrame = 0L
        phase = Phase.FALLING; running = true
        return true
    }

    /** Draw every bubble back up to its place, one after another. Safe to call at any time. */
    fun restore() {
        if (phase != Phase.FALLING) return
        displace()
        for (i in 0 until world.count) home.depth[i] = world.renderX(i, blend) * gravity.x + world.renderY(i, blend) * gravity.y
        home.begin(world.count, gravity.x, gravity.y, seed)
        lastFrame = 0L
        phase = Phase.RETURNING; running = true
    }

    /** The chat needs its bubbles back now (a new message, a reply, the keyboard, another layout): all at once. */
    fun recall() {
        if (!engaged || recalled) return
        if (phase == Phase.FALLING) displace()
        recalled = true
        home.recall(world.count)
        lastFrame = 0L
        phase = Phase.RETURNING; running = true
    }

    private fun displace() {
        for (i in 0 until world.count) {
            home.dx[i] = world.renderX(i, blend) - homeX[i]; home.dy[i] = world.renderY(i, blend) - homeY[i]
            home.angle[i] = world.renderAngle(i, blend); home.scale[i] = world.renderScale(i, blend)
            home.vx[i] = world.vx[i]; home.vy[i] = world.vy[i]; home.spin[i] = world.spin[i]
        }
    }

    /** Put every bubble home now, for a screen that is going away. */
    fun snapHome() {
        if (!engaged) return
        for (i in 0 until world.count) { bodies[i]?.slot = -1; bodies[i] = null }
        world.reset(0f, 0f)
        phase = Phase.IDLE; running = false; recalled = false
    }

    /** New gravity from the sensor; a resting pile only starts again when the phone really turned. */
    fun gravityChanged() {
        if (!falling || running) return
        world.wakeIfGravityChanged(gravity.x, gravity.y)
        if (!world.sleeping) { lastFrame = 0L; running = true }
    }

    /** The chat area changed size. Small changes move the walls; a different layout ends the experience. */
    fun viewportChanged() {
        val area = viewport?.takeIf { it.isAttached } ?: return
        if (!falling) return
        val width = area.size.width / density - 2 * SIDE_INSET
        val height = area.size.height / density - 2 * END_INSET
        if (kotlin.math.abs(width - world.width) > 1f || kotlin.math.abs(height - world.height) > world.height * .3f) { recall(); return }
        if (kotlin.math.abs(height - world.height) < .1f) return
        world.resize(world.width, height)
        lastFrame = 0L; running = true
    }

    fun onFrame(now: Long) {
        val elapsed = if (lastFrame == 0L) 1f / 60f else ((now - lastFrame) / 1e9f).coerceIn(0f, MAX_FRAME)
        lastFrame = now
        when (phase) {
            Phase.IDLE -> running = false
            Phase.FALLING -> {
                followLayout()
                pending += elapsed
                while (pending >= GravityWorld.STEP) { world.step(gravity.x, gravity.y); pending -= GravityWorld.STEP }
                blend = pending / GravityWorld.STEP
                if (!world.finite()) { snapHome(); return }
                if (world.sleeping) running = false
                frame++
            }
            Phase.RETURNING -> {
                val moving = home.advance(elapsed)
                frame++
                if (!moving) snapHome()
            }
        }
    }

    /** Bodies live in the viewport; if the list itself moved a bubble's place, keep the body where it is on screen. */
    private fun followLayout() {
        val area = viewport?.takeIf { it.isAttached } ?: return
        for (i in 0 until world.count) {
            val place = bodies[i]?.coordinates?.takeIf { it.isAttached } ?: continue
            val top = area.localPositionOf(place, Offset.Zero)
            homeX[i] = top.x / density - SIDE_INSET + world.homeHalfWidth[i]
            homeY[i] = top.y / density - END_INSET + world.homeHalfHeight[i]
        }
    }

    /** Whether a point of [area] lies on a bubble, wherever the bubble is drawn now. */
    fun covers(area: LayoutCoordinates, point: Offset): Boolean {
        for (index in nodes.indices) {
            val node = nodes[index]
            val place = node.coordinates?.takeIf { it.isAttached } ?: continue
            var at = place.localPositionOf(area, point)
            val slot = node.slot
            if (falling && slot >= 0) {
                // The point as the bubble sees it: undo its shift, then its turn and its smaller size about the centre.
                val cx = place.size.width / 2f; val cy = place.size.height / 2f
                val px = at.x - (world.renderX(slot, blend) - homeX[slot]) * density - cx
                val py = at.y - (world.renderY(slot, blend) - homeY[slot]) * density - cy
                val turn = world.renderAngle(slot, blend); val c = kotlin.math.cos(turn); val s = kotlin.math.sin(turn)
                val scale = world.renderScale(slot, blend)
                at = Offset(cx + (c * px + s * py) / scale, cy + (c * py - s * px) / scale)
            }
            if (at.x >= 0f && at.y >= 0f && at.x < place.size.width && at.y < place.size.height) return true
        }
        return false
    }

    fun transform(slot: Int, scope: GraphicsLayerScope) {
        @Suppress("UNUSED_EXPRESSION") frame
        if (slot < 0 || slot >= world.count) return
        val returning = phase == Phase.RETURNING
        val dx = if (returning) home.dx[slot] else world.renderX(slot, blend) - homeX[slot]
        val dy = if (returning) home.dy[slot] else world.renderY(slot, blend) - homeY[slot]
        val angle = if (returning) home.angle[slot] else world.renderAngle(slot, blend)
        scope.translationX = dx * density; scope.translationY = dy * density
        scope.rotationZ = angle * DEGREES
        val scale = if (returning) home.scale[slot] else world.renderScale(slot, blend)
        scope.scaleX = scale; scope.scaleY = scale
    }

    private companion object {
        /** Clearance from the viewport edge; its corners are rounded like the bubbles, so nothing is cut off. */
        const val SIDE_INSET = 4f
        const val END_INSET = 4f
        const val MAX_FRAME = 1f / 24f
        const val DEGREES = 57.29578f
    }
}

/** Marks one bubble surface as a possible body. Costs nothing but a reference while Gravity is idle. */
internal fun Modifier.gravityBubble(controller: ChatGravityController): Modifier =
    this then GravityBubbleElement(controller)

private data class GravityBubbleElement(val controller: ChatGravityController) : ModifierNodeElement<GravityBubbleNode>() {
    override fun create() = GravityBubbleNode(controller)
    override fun update(node: GravityBubbleNode) { node.use(controller) }
    override fun InspectorInfo.inspectableProperties() { name = "gravityBubble" }
}

internal class GravityBubbleNode(private var controller: ChatGravityController) : Modifier.Node(), LayoutModifierNode, LayoutAwareModifierNode {
    var slot = -1
    var coordinates: LayoutCoordinates? = null; private set
    private val layer: GraphicsLayerScope.() -> Unit = { controller.transform(slot, this) }

    fun use(next: ChatGravityController) {
        if (next === controller) return
        controller.detach(this); controller = next; controller.attach(this)
    }
    override fun onAttach() { controller.attach(this) }
    override fun onDetach() { controller.detach(this); coordinates = null }
    override fun onPlaced(coordinates: LayoutCoordinates) { this.coordinates = coordinates }
    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val bubble = measurable.measure(constraints)
        return layout(bubble.width, bubble.height) {
            if (controller.engaged) bubble.placeWithLayer(0, 0, layerBlock = layer) else bubble.place(0, 0)
        }
    }
}

/**
 * The chat viewport. Idle, it only notes that a finger is down (a shake is not accepted then) and never consumes.
 * Engaged, it owns the touch: the list must not scroll under displaced bubbles, and one short tap returns them early.
 */
internal fun Modifier.gravitySurface(controller: ChatGravityController): Modifier = this
    .onPlaced { controller.viewport = it; controller.viewportChanged() }
    .pointerInput(controller) {
        awaitEachGesture {
            try {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                controller.fingerDown = true
                val owned = controller.holdsTouch
                if (owned) down.consume()
                var tap = owned
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (owned) for (change in event.changes) change.consume()
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    if (event.changes.size > 1 || finger == null ||
                        (finger.position - down.position).getDistance() > viewConfiguration.touchSlop ||
                        finger.uptimeMillis - down.uptimeMillis > viewConfiguration.longPressTimeoutMillis) tap = false
                    if (event.changes.none { it.pressed }) break
                }
                if (tap) controller.restore()
            } finally {
                controller.fingerDown = false
                controller.idle.touched(android.os.SystemClock.elapsedRealtimeNanos())
            }
        }
    }

/** Accelerometer for the shake and the gravity direction. The caller bounds its lifetime. */
private class GravitySensor(private val context: Context, private val controller: ChatGravityController, private val density: Float,
                            private val scrolling: () -> Boolean) : SensorEventListener {
    private val shake = ShakeDetector()
    private var manager: SensorManager? = null
    private var rotation = 0

    fun start(engaged: Boolean) {
        val sensors = context.getSystemService(SensorManager::class.java) ?: return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        rotation = context.getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: 0
        shake.reset()
        // After bubbles come home, the same movement must not release them again.
        if (!engaged) shake.mute(android.os.SystemClock.elapsedRealtimeNanos() + REARM_NANOS)
        manager = sensors
        // 25 samples a second recognise a shake; the finer rate is only for steering visible bubbles.
        sensors.registerListener(this, sensor, if (engaged) STEER_MICROS else WATCH_MICROS)
    }

    fun stop() { manager?.unregisterListener(this); manager = null }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        controller.gravity.update(event.timestamp, v[0], v[1], rotation)
        if (controller.engaged) {
            if (controller.idle.update(event.timestamp, v[0], v[1], v[2])) controller.idle.touched(android.os.SystemClock.elapsedRealtimeNanos())
            controller.gravityChanged()
            return
        }
        if (controller.fingerDown || scrolling()) shake.mute(event.timestamp + AFTER_TOUCH_NANOS)
        if (shake.update(event.timestamp, v[0], v[1], v[2])) {
            // The bubbles are left behind by the phone, so they move against its last push.
            controller.release(density, -ScreenGravity.screenX(shake.directionX, shake.directionY, rotation),
                ScreenGravity.screenY(shake.directionX, shake.directionY, rotation))
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private companion object {
        const val WATCH_MICROS = 40_000
        const val STEER_MICROS = 20_000
        const val REARM_NANOS = 700_000_000L
        const val AFTER_TOUCH_NANOS = 500_000_000L
    }
}

/**
 * Hosts Gravity for the Main Chat screen. [on] is the setting in Customize; off, no sensor or frame loop runs.
 * [available] is false whenever the chat is not in plain reading state (another surface is open, the keyboard is up, a
 * reply is being generated, or there are no messages); becoming unavailable recalls the bubbles. [content] identifies the conversation as shown, so new content also recalls them.
 */
@Composable internal fun rememberChatGravity(on: Boolean, available: Boolean, content: Any?, scrolling: () -> Boolean): ChatGravityController {
    val controller = remember { ChatGravityController() }
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Reduced motion, memory and thermal limits already have one owner; a screen reader needs bubbles in place.
    val allowed = on && available && aksaraEffectsAllowed() && !screenReaderActive(context)
    LaunchedEffect(allowed) { if (!allowed) controller.recall() }
    val shown = remember { arrayOf(content) }
    LaunchedEffect(content) { if (shown[0] != content) { shown[0] = content; controller.recall() } }
    // Observed outside composition: the host is the whole chat screen, and it must not recompose as the bubbles let go.
    LaunchedEffect(allowed, density) {
        if (!allowed) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { controller.engaged }.collectLatest { engaged ->
                val sensor = GravitySensor(context, controller, density, scrolling)
                sensor.start(engaged)
                try { awaitCancellation() } finally { sensor.stop() }
            }
        }
    }
    LaunchedEffect(controller) {
        val frame = controller::onFrame
        while (true) {
            snapshotFlow { controller.running }.first { it }
            while (controller.running) withFrameNanos(frame)
        }
    }
    LaunchedEffect(controller) {
        // Sleeps until the earliest moment the bubbles could be due home; each movement of the hand moves that moment.
        snapshotFlow { controller.falling }.collectLatest { falling ->
            while (falling) {
                val left = controller.idle.leftNanos(android.os.SystemClock.elapsedRealtimeNanos())
                if (left <= 0L && !controller.fingerDown) { controller.restore(); break }
                delay((left / 1_000_000L).coerceAtLeast(200L))
            }
        }
    }
    DisposableEffect(lifecycle) {
        // Off screen there is no one to tap, and no simulation may continue there.
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) controller.snapHome() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); controller.snapHome() }
    }
    return controller
}

/** Touch exploration (TalkBack) reads bubbles by position, so they stay in place while it is on. */
@Composable private fun screenReaderActive(context: Context): Boolean {
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) }
    var active by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { active = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return active
}
