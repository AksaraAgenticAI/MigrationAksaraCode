package my.aksara.nativeapp.core.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** How a page over the chat looks while [shown] goes from 0, away, to 1, here. */
internal object FluidMotion {
    /** The way in may settle; the way out never comes back by itself. */
    val enter: AnimationSpec<Float> = spring(dampingRatio = .9f, stiffness = 380f, visibilityThreshold = .002f)
    val leave: AnimationSpec<Float> = spring(dampingRatio = 1f, stiffness = 520f, visibilityThreshold = .01f)
    /** A page that was pulled down goes back to its place, in pixels. */
    val back: AnimationSpec<Float> = spring(dampingRatio = .9f, stiffness = 420f, visibilityThreshold = .5f)
    /** How far a whole back gesture takes the page before the finger lets go. */
    const val GESTURE = .14f
    /** The fastest finger that is still carried into the way out, in whole pages a second. */
    const val FASTEST = 7f
    fun dragged(progress: Float) = 1f - GESTURE * progress.coerceIn(0f, 1f)
    fun carried(gestureSpeed: Float) = if (gestureSpeed.isFinite()) -gestureSpeed.coerceIn(0f, FASTEST) else 0f
    fun scale(shown: Float, fromButton: Boolean): Float { val small = if (fromButton) .34f else .92f; return small + (1f - small) * shown }
    /** Solid for most of the way, so that a page is seen to travel and does not merely fade. */
    fun alpha(shown: Float) = (shown / .5f).coerceIn(0f, 1f)
    /** The blurred scene covers what lies under it early; from here on nothing under it has to be drawn. */
    const val COVERED = .4f
    fun cover(focus: Float) = (focus / COVERED).coerceIn(0f, 1f)
    /** A same-family route change must not restart an in-flight spring or animate an already settled layer. */
    fun needsMove(value: Float, target: Float, running: Boolean, destination: Float, motion: Boolean): Boolean =
        if (running) !motion || target != destination else value != destination
}

/** The speed of a gesture that reports how far it is, in whole gestures a second. */
internal class GestureSpeed {
    private var at = 0L
    private var value = 0f
    var speed = 0f; private set
    fun add(progress: Float, millis: Long) {
        if (at != 0L && millis > at) speed = speed * .4f + (progress - value) / (millis - at) * 1000f * .6f
        at = millis; value = progress
    }
}

/**
 * The pages over the chat, each with a motion of its own, and the blur under them, which moves with them. A page that
 * closes stays until it has gone, and opening it again meanwhile turns it round where it is.
 */
@Stable
internal class FluidPages(private val scope: CoroutineScope) {
    @Stable
    class Page(val family: String, kind: String, val flows: Boolean) {
        var kind by mutableStateOf(kind)
        var live by mutableStateOf(true)
        /** Where the button was that opened it; the page grows out of it and goes back into it. */
        var origin by mutableStateOf<Offset?>(null)
        /** The page that is on its way home lies above the one it uncovers. */
        var above by mutableStateOf(false)
        /** Opened by a page that closed over it, so it is already where it belongs. */
        var uncovered by mutableStateOf(false)
        val shown = Animatable(0f)
    }

    val pages = mutableStateListOf<Page>()
    val focus = Animatable(0f)
    private var speed = 0f
    private var releaseJob: Job? = null
    private var releaseOwner: Page? = null
    val live: Page? get() = pages.lastOrNull { it.live }

    /** Puts [kind] in front, or nothing. Only the list changes here; [move] sets it in motion. */
    fun present(kind: String?, family: String?, flows: Boolean, returning: Boolean, origin: Offset?) {
        val before = live
        if (kind != null && before?.family == family) { before?.kind = kind; return }
        if (before != null) {
            before.live = false; before.above = returning || kind == null
            if (!before.flows) pages.remove(before)
        }
        if (kind == null || family == null) return
        val again = pages.firstOrNull { it.family == family }
        if (again != null) { again.kind = kind; again.live = true; again.above = false; pages.remove(again); pages.add(again); return }
        pages.add(Page(family, kind, flows).also { it.origin = origin; it.uncovered = returning && before != null })
    }

    fun move(motion: Boolean) {
        val carried = speed; speed = 0f
        val carriedPage = releaseOwner; releaseOwner = null
        // A policy change must finish motion now; an older gesture cannot start it again.
        if (!motion) releaseJob?.cancel()
        val target = if (live == null) 0f else 1f
        scope.launch {
            if (!FluidMotion.needsMove(focus.value, focus.targetValue, focus.isRunning, target, motion)) return@launch
            if (motion) focus.animateTo(target, if (target == 1f) FluidMotion.enter else FluidMotion.leave,
                if (target == 0f && carriedPage?.live == false && carried != 0f) carried else focus.velocity) else focus.snapTo(target)
        }
        pages.toList().forEach { page ->
            scope.launch {
                val destination = if (page.live) 1f else 0f
                val shown = page.shown
                if (FluidMotion.needsMove(shown.value, shown.targetValue, shown.isRunning, destination, motion)) {
                    if (motion) {
                        if (page.live) shown.animateTo(1f, FluidMotion.enter)
                        else shown.animateTo(0f, FluidMotion.leave, if (page === carriedPage && carried != 0f) carried else shown.velocity)
                    } else shown.snapTo(destination)
                } else if (shown.isRunning) return@launch // Its existing exit owns removal when it finishes.
                // Only an exit may remove its page: live can change in the final frame of an opening spring.
                if (destination == 0f && !page.live) pages.remove(page)
            }
        }
    }

    suspend fun drag(page: Page, progress: Float) {
        if (!page.live) return
        // A second gesture owns the layer immediately, including a pending return spring.
        releaseJob?.cancel(); speed = 0f; releaseOwner = null
        val to = FluidMotion.dragged(progress)
        page.shown.snapTo(to); focus.snapTo(to)
    }
    /** The finger let go. If the page is still in front a moment later, it comes back to rest. */
    fun release(page: Page, gestureSpeed: Float) {
        if (!page.live) return
        releaseJob?.cancel()
        releaseOwner = page
        speed = FluidMotion.carried(gestureSpeed)
        releaseJob = scope.launch {
            withFrameNanos { }; withFrameNanos { }
            speed = 0f; releaseOwner = null
            if (page.live && page.shown.targetValue != 0f) {
                launch { page.shown.animateTo(1f, FluidMotion.enter) }
                focus.animateTo(1f, FluidMotion.enter)
            }
        }
    }
}

/** The page a composable belongs to, where the pages over the chat move it. */
internal val LocalFluidPages = staticCompositionLocalOf<FluidPages?> { null }
internal val LocalFluidPage = staticCompositionLocalOf<FluidPages.Page?> { null }

/**
 * A layer that is there only while something moves. Compose (1.12) keeps the inverse of the last scale of a layer that
 * comes to rest at exactly 1 and hands it out from the second question on, so glass inside the page would go on showing
 * the scene as large as when the page was small. Without the layer there is nothing old to hand out.
 */
internal fun Modifier.whileMoving(moving: () -> Boolean, layer: GraphicsLayerScope.() -> Unit) = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { if (moving()) placeable.placeWithLayer(0, 0, layerBlock = layer) else placeable.place(0, 0) }
}

/** One page in its motion. A page on its way out keeps its picture but takes no touch; its own button brings it back. */
@Composable internal fun FluidPageFrame(pages: FluidPages, page: FluidPages.Page, still: Boolean, onReopen: () -> Unit, content: @Composable () -> Unit) {
    val reopen by rememberUpdatedState(onReopen)
    val moving = remember(page) { derivedStateOf { page.shown.value != 1f } }
    Box(Modifier.fillMaxSize().whileMoving({ moving.value }) {
        val shown = page.shown.value
        alpha = FluidMotion.alpha(shown)
        if (still) return@whileMoving
        val from = page.origin
        val scale = FluidMotion.scale(shown, from != null)
        scaleX = scale; scaleY = scale
        if (from != null && size.width > 0f && size.height > 0f) transformOrigin = TransformOrigin((from.x / size.width).coerceIn(0f, 1f), (from.y / size.height).coerceIn(0f, 1f))
    }.graphicsLayer().then(if (page.live) Modifier else Modifier.clearAndSetSemantics { })) {
        CompositionLocalProvider(LocalFluidPages provides pages, LocalFluidPage provides page, content = content)
    }
    if (!page.live) Box(Modifier.fillMaxSize().pointerInput(page) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            down.consume()
            val from = page.origin
            if (from != null && (down.position - from).getDistance() < 40.dp.toPx()) reopen()
        }
    })
}
