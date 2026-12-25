package my.aksara.nativeapp.feature.sara

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import my.aksara.nativeapp.core.design.LocalAksaraMotionLocked
import my.aksara.nativeapp.core.design.aksaraAnimationsWanted
import my.aksara.nativeapp.feature.chat.LiveTouch

/** The light on her, by what she stands before: warm by the kittens, rose in the mist, plain on a flat theme. */
internal fun saraLight(wallpaper: String, flat: Boolean): FloatArray = when {
    flat -> floatArrayOf(1f, 1f, 1f)
    "rose" in wallpaper -> floatArrayOf(.90f, .80f, .82f)
    else -> floatArrayOf(.97f, .92f, .86f)
}

/** The light a cover throws: the colour its vivid parts share, soft enough for skin to stay skin. Null for a grey cover. */
internal fun coverLight(pixels: IntArray): FloatArray? {
    val sum = DoubleArray(3); var weight = 0.0
    for (p in pixels) {
        val c = intArrayOf(p shr 16 and 255, p shr 8 and 255, p and 255); val top = c.max(); val vivid = (top - c.min()) / 255.0
        val w = vivid * vivid; weight += w; for (i in 0..2) sum[i] += w * c[i]
    }
    val top = sum.max(); if (weight < pixels.size * .01 || top <= 0.0) return null
    return FloatArray(3) { (.74 + .26 * sum[it] / top).toFloat() }
}

/**
 * The chosen character, alive. [cue] tells her what happens and runs on her own thread. She stands still only when the
 * person removed animations; Battery Saver does not stop her. Where a phone cannot draw her, [instead] is shown.
 */
@Composable internal fun SaraFigure(source: SaraSource, shot: SaraShot, fade: Float, light: FloatArray, name: String, modifier: Modifier = Modifier, instead: @Composable () -> Unit = {}, cue: (SaraActor) -> Unit = {}) {
    val context = LocalContext.current
    val moving = aksaraAnimationsWanted(context) && !LocalAksaraMotionLocked.current
    val tell by rememberUpdatedState(cue)
    var failed by remember(source) { mutableStateOf(false) }
    if (failed || LocalInspectionMode.current) { instead(); return }
    val drawn = remember(source, shot) { mutableLongStateOf(0L) }
    val place = remember { object { @Volatile var left = 0f; @Volatile var top = 0f; @Volatile var wide = 1f; @Volatile var high = 1f } }
    val stage = remember(source, shot, fade, moving, light.toList()) {
        lateinit var made: SaraStage
        made = SaraStage(context, source, SaraLook(shot, fade, light), moving, { actor ->
            // She looks at a finger, wherever on the screen it is.
            val at = LiveTouch.at
            actor.fingerX = if (at == null) Float.NaN else ((at.x - place.left) / place.wide * 2 - 1).coerceIn(-1f, 1f)
            actor.fingerY = if (at == null) Float.NaN else (shot.head - (at.y - place.top) / place.high).times(2).coerceIn(-1f, 1f)
            tell(actor)
        }) { if (made.failed) failed = true else drawn.longValue++ }
        made
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(stage, lifecycle) {
        fun follow() { if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) stage.resume() else stage.pause() }
        val observer = LifecycleEventObserver { _, _ -> follow() }
        lifecycle.addObserver(observer); follow()
        onDispose { lifecycle.removeObserver(observer); stage.close() }
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(stage, size) { if (size != IntSize.Zero) stage.size(size.width, size.height) }
    Box(modifier.semantics { contentDescription = name; testTag = "sara" }.onSizeChanged { size = it }
        .onGloballyPositioned { val b = it.boundsInWindow(); place.left = b.left; place.top = b.top; place.wide = b.width.coerceAtLeast(1f); place.high = b.height.coerceAtLeast(1f) }) {
        Canvas(Modifier.fillMaxSize()) {
            if (drawn.longValue < 0) return@Canvas
            stage.frame?.let { drawImage(it.asImageBitmap(), dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()), filterQuality = FilterQuality.Medium) }
        }
    }
}
