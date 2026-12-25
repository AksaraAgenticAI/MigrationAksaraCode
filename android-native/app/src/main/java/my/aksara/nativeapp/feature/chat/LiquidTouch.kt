package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.AksaraThemeState
import my.aksara.nativeapp.core.design.LocalAksaraAppearance
import my.aksara.nativeapp.core.design.aksaraEffectsAllowed
import my.aksara.nativeapp.core.design.fallbackWallpaperId

internal val LocalLiquidTouch = staticCompositionLocalOf<LiquidTouchController?> { null }
/** False while anything is presented over Main Chat, including dialogs in their own window. */
internal val LocalChatExposed = compositionLocalOf { true }

/**
 * Liquid Touch: a finger on the exposed Main Chat wallpaper stirs a thin film of water above it.
 *
 * The chat reports touches here and the root wallpaper host draws [LiquidTouchLayer]; neither knows the other. The GPU
 * side is built on the first touch, kept for a short while for the next one, and then released. Main thread only.
 */
@Stable internal class LiquidTouchController {
    /** The surface exists. False costs nothing at all: no view, thread, context or texture. */
    var warm by mutableStateOf(false); private set
    /** Changes whenever the water becomes still, which starts the release timer. */
    var stillSince by mutableLongStateOf(0L); private set
    var enabled = false
        set(value) { if (field && !value) cancel(); field = value }
    var layer: LayoutCoordinates? = null
    /** The chat viewport that reports touches, and whether a point of it belongs to a bubble. */
    var source: LayoutCoordinates? = null
    var covered: (LayoutCoordinates, Offset) -> Boolean = { _, _ -> false }
    private var requests = 0
    private val touches = LiquidTouches()
    private var renderer: LiquidRenderer? = null
    private var view: TextureView? = null
    private var tier = 0
    private var unsupported = false
    private var colours: IntArray? = null
    val framesDrawn: Long get() = renderer?.framesDrawn ?: 0L

    /** [position] is in [source]'s coordinates. Returns true when this finger is now followed. */
    fun down(id: Long, position: Offset, millis: Long): Boolean {
        if (!enabled || unsupported) return false
        val area = source?.takeIf { it.isAttached } ?: return false
        if (covered(area, position)) return false
        val p = locate(position) ?: return false
        if (!touches.down(id, p.x, p.y, millis)) return false
        stir()
        return true
    }

    fun move(id: Long, position: Offset, millis: Long) {
        if (!enabled) return
        val p = locate(position) ?: return
        if (touches.move(id, p.x, p.y, millis)) stir()
    }

    private fun stir() {
        stillSince = 0L; warm = true
        view?.alpha = 1f
        renderer?.wake(++requests)
    }

    fun up(id: Long) = touches.up(id)

    private fun locate(position: Offset): Offset? {
        val target = layer?.takeIf { it.isAttached } ?: return null
        val from = source?.takeIf { it.isAttached } ?: return null
        return target.localPositionOf(from, position)
    }

    fun cancel() { touches.clear(); renderer?.cancel() }

    /** Give everything back to the system. */
    fun cool() { warm = false }

    fun colours(pixels: IntArray) { colours = pixels; renderer?.colours(pixels) }

    fun createView(context: Context): TextureView = TextureView(context).apply {
        isOpaque = false
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        view = this
        val active = LiquidRenderer(touches, tier, onQuiet = { request ->
            // An empty film still costs composition; at zero alpha the system skips it.
            if (view === this && request == requests) { alpha = 0f; stillSince = android.os.SystemClock.uptimeMillis() }
        }, onLost = { supported -> if (view === this) { if (!supported) unsupported = true; warm = false } })
        renderer = active
        colours?.let(active::colours)
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) { active.attach(texture, width, height); active.wake(++requests) }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) { touches.clear(); active.resize(width, height) }
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { active.detach(texture); return false }
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
        }
    }

    fun releaseView(released: TextureView) {
        if (view !== released) return
        renderer?.let { tier = it.tier; it.release() }
        renderer = null; view = null; touches.clear()
    }
}

/**
 * Watches the chat viewport for fingers that start on bare wallpaper. It only observes the first pass and never
 * consumes, so scrolling, long press, links, selection and keyboard dismissal behave exactly as without it. A finger
 * that starts on a bubble is left alone entirely.
 */
internal fun Modifier.liquidTouchSource(controller: LiquidTouchController): Modifier =
    this.onPlaced { controller.source = it }.pointerInput(controller) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val followed = LongArray(LiquidTouches.FINGERS) { Long.MIN_VALUE }
            fun begin(id: Long, position: Offset, millis: Long) {
                val free = followed.indexOf(Long.MIN_VALUE)
                if (free >= 0 && controller.down(id, position, millis)) followed[free] = id
            }
            try {
                begin(first.id.value, first.position, first.uptimeMillis)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    for (change in event.changes) {
                        val index = followed.indexOf(change.id.value)
                        if (index < 0) { if (change.pressed && !change.previousPressed) begin(change.id.value, change.position, change.uptimeMillis) }
                        else {
                            controller.move(change.id.value, change.position, change.uptimeMillis)
                            if (!change.pressed) { controller.up(change.id.value); followed[index] = Long.MIN_VALUE }
                        }
                    }
                    if (event.changes.none { it.pressed }) break
                }
            } finally { for (id in followed) if (id != Long.MIN_VALUE) controller.up(id) }
        }
    }

/**
 * Draws the film. The host places it directly above the wallpaper and below every destination, and it joins the
 * wallpaper's Haze source, so Liquid Glass refracts the moving water like the rest of the scene.
 *
 * [on] is the setting in Customize. Off, nothing of the effect stays composed: surface, thread and GPU context go at once.
 */
@Composable internal fun LiquidTouchLayer(controller: LiquidTouchController, on: Boolean, active: Boolean, backdrop: HazeState, modifier: Modifier = Modifier) {
    if (!on) return
    val allowed = active && aksaraEffectsAllowed()
    SideEffect { controller.enabled = allowed }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) controller.cancel()
            if (event == Lifecycle.Event.ON_STOP) controller.cool()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); controller.enabled = false; controller.cool() }
    }
    Box(modifier.onPlaced { controller.layer = it }) {
        if (allowed) WallpaperColours(controller)
        if (controller.warm) {
            AndroidView(factory = controller::createView, onRelease = controller::releaseView,
                modifier = Modifier.fillMaxSize().hazeSource(backdrop, zIndex = .5f))
            val still = controller.stillSince
            LaunchedEffect(still) { if (still != 0L) { delay(KEEP_WARM_MS); controller.cool() } }
        }
    }
}

/** Long enough for someone playing with the water, short enough that a chat session does not hold GPU memory. */
private const val KEEP_WARM_MS = 12_000L

@Composable private fun WallpaperColours(controller: LiquidTouchController) {
    val context = LocalContext.current.applicationContext
    val appearance = LocalAksaraAppearance.current
    val theme = appearance?.state?.theme ?: AksaraThemeState.theme
    val wallpaper = appearance?.state?.wallpaper ?: fallbackWallpaperId
    val revision = appearance?.state?.revision
    LaunchedEffect(controller, theme, wallpaper, revision) {
        // Prepared ahead of the first touch, which must not wait for a decoder: a few milliseconds per wallpaper.
        withFrameNanos { }
        if (theme != "default") { controller.colours(LiquidPalette.flat(theme == "light")); return@LaunchedEffect }
        val size = controller.layer?.takeIf { it.isAttached }?.size
        val aspect = if (size == null || size.height == 0) .46f else size.width.toFloat() / size.height
        val pixels = withContext(Dispatchers.IO) {
            when (wallpaper) {
                "custom" -> shownColours(aspect) { BitmapFactory.decodeFile(appearance?.photo?.path, it) }
                // The first frame stands for the video; its running decoder is not touched.
                "video" -> shownColours(aspect) { BitmapFactory.decodeFile(appearance?.videoPoster?.path, it) }
                else -> shownColours(aspect) { BitmapFactory.decodeResource(context.resources, wallpaperResource(wallpaper), it) }
            }
        }
        controller.colours(if (pixels == null) LiquidPalette.flat(false) else LiquidPalette.of(pixels))
    }
}

/** The wallpaper reduced to a few cells, cropped exactly as it is shown. */
private fun shownColours(aspect: Float, decode: (BitmapFactory.Options) -> Bitmap?): IntArray? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
    decode(bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0)
    var sample = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 64) sample *= 2
    val image = requireNotNull(decode(BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 }))
    val small = Bitmap.createBitmap(LiquidPalette.WIDTH, LiquidPalette.HEIGHT, Bitmap.Config.ARGB_8888)
    try {
        val imageAspect = image.width.toFloat() / image.height
        val w = if (imageAspect > aspect) (image.height * aspect).toInt().coerceIn(1, image.width) else image.width
        val h = if (imageAspect > aspect) image.height else (image.width / aspect).toInt().coerceIn(1, image.height)
        val left = (image.width - w) / 2; val top = (image.height - h) / 2
        Canvas(small).drawBitmap(image, Rect(left, top, left + w, top + h), Rect(0, 0, small.width, small.height), Paint(Paint.FILTER_BITMAP_FLAG))
        IntArray(small.width * small.height).also { small.getPixels(it, 0, small.width, 0, 0, small.width, small.height) }
    } finally { small.recycle(); image.recycle() }
}.getOrNull()
