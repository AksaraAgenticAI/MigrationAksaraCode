package my.aksara.nativeapp.core.design

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** How far a finger has pulled a page that is already at its top, in one gesture. */
internal class PullGesture(private val threshold: Float) {
    var pulled = 0f; private set
    private var scrolled = false
    val armed get() = pulled >= threshold
    /** The page takes back the pull before it scrolls. Returns what was used of [delta]. */
    fun before(delta: Float): Float {
        if (delta >= 0f || pulled <= 0f) return 0f
        val used = delta.coerceAtLeast(-pulled)
        pulled += used
        return used
    }
    /** What the page [consumed] and what was left. A gesture that has scrolled the page does not refresh it at the end. */
    fun after(consumed: Float, left: Float): Float {
        if (consumed != 0f) scrolled = true
        if (left <= 0f || scrolled) return 0f
        pulled += left
        return left
    }
    /** The finger let go; true when the page is to be refreshed. */
    fun release(): Boolean { val refresh = armed; pulled = 0f; scrolled = false; return refresh }
}

/** Pull down at the very top to refresh. The Dynamic Island says that it runs; the page itself shows nothing. */
@Stable
internal class PullRefresh(private val scope: CoroutineScope, private val gesture: PullGesture, private val furthest: Float,
    private val moves: () -> Boolean, private val crossed: (Boolean) -> Unit, private val allowed: () -> Boolean, private val refresh: () -> Unit) {
    private val shift = Animatable(0f)
    private fun follow(change: () -> Float): Offset {
        val before = gesture.armed
        val used = change()
        if (gesture.armed != before) crossed(gesture.armed)
        // The page gives way less and less.
        if (used != 0f && moves()) { val to = furthest * (1f - 1f / (1f + gesture.pulled / furthest * .5f)); scope.launch { shift.snapTo(to) } }
        return Offset(0f, used)
    }
    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource) =
            if (source == NestedScrollSource.UserInput) follow { gesture.before(available.y) } else Offset.Zero
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
            if (source == NestedScrollSource.UserInput && allowed()) follow { gesture.after(consumed.y, available.y) } else Offset.Zero
        override suspend fun onPreFling(available: Velocity): Velocity {
            val pulling = gesture.pulled > 0f
            if (gesture.release() && allowed()) refresh()
            if (shift.value != 0f) scope.launch { if (moves()) shift.animateTo(0f, FluidMotion.back) else shift.snapTo(0f) }
            return if (pulling) available else Velocity.Zero
        }
    }
    /** For the scrolling content itself, inside its scroll. */
    val moved = Modifier.graphicsLayer { translationY = shift.value }
}

@Composable internal fun rememberPullRefresh(enabled: Boolean, onRefresh: () -> Unit): PullRefresh {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val view = LocalView.current
    val motion by rememberUpdatedState(aksaraMotionAllowed())
    val allowed by rememberUpdatedState(enabled)
    val latest by rememberUpdatedState(onRefresh)
    return remember(density) {
        with(density) {
            PullRefresh(scope, PullGesture(84.dp.toPx()), 72.dp.toPx(), { motion },
                { AksaraHaptics.play(view, if (it) AksaraHapticEvent.THRESHOLD else AksaraHapticEvent.THRESHOLD_CANCEL) }, { allowed }, { latest() })
        }
    }
}

/** Goes outside the scroll. Whoever cannot pull finds the same as an action of the page. */
@Composable internal fun Modifier.pullToRefresh(pull: PullRefresh, enabled: Boolean, onRefresh: () -> Unit): Modifier {
    val label = uiLabel("Refresh", "Muat semula")
    return nestedScroll(pull.connection).then(if (enabled) Modifier.semantics { customActions = listOf(CustomAccessibilityAction(label) { onRefresh(); true }) } else Modifier)
}
