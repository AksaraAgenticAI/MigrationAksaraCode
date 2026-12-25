package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.aksaraAnimationsEnabled
import java.io.File

/**
 * The real-time wallpaper: an AGSL program that lets the sea in The Art of Returning come in and go back. It draws in
 * Compose, so the shared Haze source records every frame and Liquid Glass refracts the moving scene. Owner decision:
 * it is the only live wallpaper besides an imported video.
 *
 * The artwork looks straight down on a beach, with three water lines: the breaking wave, the edge of the shallow
 * water and the last wash on the sand. [breaker], [shallows] and [wash] trace them in artwork pixels, left to right
 * at even steps, so the water moves along its real shoreline while the dry sand stays still.
 */
internal object LiveWallpaperShaders {
    const val ART_WIDTH = 662
    const val ART_HEIGHT = 1215
    val breaker = intArrayOf(317,323,321,325,328,328,332,333,339,342,336,331,332,334,334,332,334,333,336,335,335,337,333,338,334,336,339,339,336,335,334,338,339,343)
    val shallows = intArrayOf(611,610,612,619,620,618,621,626,629,630,635,642,647,653,659,665,671,673,678,680,685,685,689,694,694,694,690,690,693,695,696,695,699,700)
    val wash = intArrayOf(871,872,872,874,875,876,878,880,883,884,882,881,879,879,882,884,887,890,895,900,902,907,908,907,904,901,899,901,905,912,919,921,920,919)

    /** Artwork y at which each colour channel of the shoreline map starts, and the height that its 255 steps cover. */
    val mapStart = intArrayOf(300, 600, 860)
    val mapSpan = intArrayOf(64, 112, 64)

    /** The three lines as one row of pixels, which the shader reads with linear filtering. */
    fun shoreline(): IntArray = IntArray(wash.size) { i ->
        fun step(line: IntArray, channel: Int) = Math.round((line[i] - mapStart[channel]) * 255f / mapSpan[channel])
        (0xFF shl 24) or (step(breaker, 0) shl 16) or (step(shallows, 1) shl 8) or step(wash, 2)
    }

    /**
     * Every period divides one hour, where the clock wraps, so the motion never jumps; the periods share no short
     * common multiple, so successive waves differ. All lengths are artwork pixels.
     */
    private const val RETURNING = """
        uniform shader image;
        uniform shader shore;
        uniform float2 imageSize;
        uniform float2 size;
        uniform float shoreSteps;
        uniform float time;
        const float HOUR = 0.0017453293;
        half3 art(float2 a) { return image.eval(clamp(a, float2(0.5), imageSize-float2(0.5))).rgb; }
        // How far a wave has come in, 0 to 1: it arrives faster than it drains, and not everywhere at once.
        float surge(float t, float x) {
            float a = t*360.0*HOUR - x*0.0035;
            float b = t*223.0*HOUR + x*0.0052;
            return 0.5 + 0.31*sin(a+0.45*sin(a)) + 0.19*sin(b);
        }
        half4 main(float2 p) {
            float s = max(size.x/imageSize.x, size.y/imageSize.y);
            float2 a = (p-(size-imageSize*s)*0.5)/s;
            float3 rest = float3(300.0, 600.0, 860.0) + float3(64.0, 112.0, 64.0)*
                float3(shore.eval(float2(clamp(a.x/imageSize.x, 0.0, 1.0)*(shoreSteps-1.0)+0.5, 0.5)).rgb);

            // A wave passes the breaker first, then the shallows, then washes up the sand.
            float3 line = rest + float3(mix(-14.0, 22.0, surge(time+2.8, a.x)),
                mix(-8.0, 24.0, surge(time+1.4, a.x)), 56.0*surge(time, a.x));

            // The water between two lines moves with them; the picture is never folded or pulled past a line.
            float y = a.y < line.x ? a.y*rest.x/line.x
                : a.y < line.y ? mix(rest.x, rest.y, (a.y-line.x)/(line.y-line.x))
                : a.y < line.z ? mix(rest.y, rest.z, (a.y-line.y)/(line.z-line.y))
                : a.y-line.z+rest.z;
            float front = line.z+6.0;
            float water = 1.0-smoothstep(front-2.0, front+2.0, a.y);

            half3 c = art(a);
            // Sand the last wash reached stays slightly darker while it drains.
            float reach = max(front, rest.z+6.0+56.0*max(surge(time-1.6, a.x)-0.10, surge(time-3.2, a.x)-0.24));
            c *= mix(half3(1.0), half3(0.93, 0.945, 0.95), half(1.0-smoothstep(reach-16.0, reach, a.y)));
            if (water > 0.0) {
                // Swell rolls toward the sand and bends the light on it; it fades out at the last wash.
                float open = 1.0-smoothstep(rest.y-40.0, rest.z-30.0, y);
                float roll = y*0.055 - time*900.0*HOUR + 1.4*sin(a.x*0.011+time*97.0*HOUR) + 0.5*sin(a.x*0.031-time*151.0*HOUR);
                float cross = y*0.021 + a.x*0.012 - time*420.0*HOUR;
                float2 bend = float2(1.6*cos(cross), 2.4*cos(roll))*open;
                half3 sea = art(float2(a.x, y)+bend);
                sea *= half(1.0+open*(0.035*sin(roll)+0.02*sin(cross)));
                c = mix(c, sea, half(water));
            }
            return half4(clamp(c, half3(0.0), half3(1.0)), 1.0);
        }
    """

    fun source(id: String): String? = when (id) {
        "live:the_art_of_returning" -> RETURNING
        else -> null
    }
}

/** One clock for every live surface, so the root wallpaper and the preview stay in step. */
private val liveEpoch = System.nanoTime()

/** The live clock in seconds, wrapped each hour in whole nanoseconds so it keeps its precision. */
private fun liveSeconds(now: Long): Float = ((now - liveEpoch).coerceAtLeast(0L) % 3_600_000_000_000L) / 1e9f

/** Ambient motion is slow; 30 frames a second keeps it smooth and halves shader and glass-blur work. */
private const val LIVE_FRAME_NANOS = 30_000_000L
/** Short enough to be awake for the frame that is due on any display. */
private const val LIVE_REST_MILLIS = 20L

@Composable internal fun LiveShaderWallpaper(id: String, modifier: Modifier = Modifier) {
    val source = LiveWallpaperShaders.source(id)
    val animate = aksaraAnimationsEnabled() && !my.aksara.nativeapp.core.design.LocalAksaraMotionLocked.current
    // Without motion the original artwork is shown as it is.
    if (source == null || Build.VERSION.SDK_INT < 33 || !animate) {
        Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val context = LocalContext.current
    val art by produceState(LiveArtwork.cached(id), id) {
        if (value == null) value = withContext(Dispatchers.IO) { LiveArtwork.load(context, id) }
    }
    val shader = remember(id) { RuntimeShader(source) }
    val time = remember { mutableFloatStateOf(liveSeconds(System.nanoTime())) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(id) {
        // Frames run only while the screen is visible; the clock keeps going, so motion resumes in place.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            // Declared endless, so a test that waits for the screen to settle does not wait for the sea.
            while (true) {
                var moved = false
                withInfiniteAnimationFrameNanos { now ->
                    if (now - last >= LIVE_FRAME_NANOS) { last = now; time.floatValue = liveSeconds(now); moved = true }
                }
                // Let the main thread sleep instead of waking for every refresh of the display in between.
                if (moved) kotlinx.coroutines.delay(LIVE_REST_MILLIS)
            }
        }
    }
    val image = art
    if (image == null) {
        Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val input = remember(image) { image to linearShader(image) }
    val shore = remember {
        val line = LiveWallpaperShaders.shoreline()
        line.size to linearShader(android.graphics.Bitmap.createBitmap(line, line.size, 1, android.graphics.Bitmap.Config.ARGB_8888))
    }
    Canvas(modifier) {
        shader.setInputShader("image", input.second)
        // Positions, not colours: an input buffer is never colour-converted.
        shader.setInputBuffer("shore", shore.second)
        shader.setFloatUniform("shoreSteps", shore.first.toFloat())
        shader.setFloatUniform("imageSize", input.first.width.toFloat(), input.first.height.toFloat())
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("time", time.floatValue)
        drawRect(ShaderBrush(shader))
    }
}

@androidx.annotation.RequiresApi(33)
private fun linearShader(bitmap: android.graphics.Bitmap) =
    BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

/**
 * Decoded artwork shared by every live surface (root wallpaper and preview), so returning to a screen or
 * opening Customize does not decode the same image again. Bounded by bytes; least recently used goes first.
 */
private object LiveArtwork {
    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(40 shl 20) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.allocationByteCount
    }
    fun cached(id: String): android.graphics.Bitmap? = cache.get(id)
    fun load(context: Context, id: String): android.graphics.Bitmap? =
        cached(id) ?: decodeArtwork(context, id, 1600)?.also { cache.put(id, it) }
}

private fun decodeArtwork(context: Context, id: String, longSide: Int): android.graphics.Bitmap? = runCatching {
    val resource = wallpaperResource(id)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
    BitmapFactory.decodeResource(context.resources, resource, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longSide) sample *= 2
    BitmapFactory.decodeResource(context.resources, resource, BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false })
}.getOrNull()

/**
 * The single player for the imported video wallpaper. Every wallpaper host (Chat/Code root, previews, other
 * wallpaper-backed screens) attaches its TextureView surface here; the most recent visible host receives frames, so
 * one decoder serves the whole app and playback continues across navigation. It has no audio track to play.
 *
 * Main thread only (surface callbacks and lifecycle events). Preparation is asynchronous, so opening the decoder never
 * blocks a frame. Without a visible host the video pauses and, after a grace period, the decoder is released (its
 * position is kept); a video that cannot be decoded is not retried for that revision and the poster stays.
 */
internal object VideoWallpaperPlayer {
    private class Host(val surface: Surface, var visible: Boolean)
    private val hosts = LinkedHashMap<Any, Host>()
    private var player: MediaPlayer? = null
    private var prepared = false
    private var source: File? = null
    private var revision = -1L
    private var failedRevision = Long.MIN_VALUE
    private var resumeAt = 0
    private var current: Surface? = null
    private val main = Handler(Looper.getMainLooper())
    private val releaseIdle = Runnable {
        if (hosts.values.none { it.visible }) {
            player?.takeIf { prepared }?.let { resumeAt = runCatching { it.currentPosition }.getOrDefault(0) }
            releasePlayer()
        }
    }
    /** Navigation re-attaches within a frame or two; a hidden app keeps the decoder a little longer for a quick return. */
    private const val DETACHED_GRACE_MS = 1_500L
    private const val HIDDEN_GRACE_MS = 10_000L

    fun attach(key: Any, surface: Surface, file: File, fileRevision: Long, visible: Boolean) {
        hosts.remove(key)?.let(::dropSurface)
        hosts[key] = Host(surface, visible)
        if (source != file || revision != fileRevision) {
            releasePlayer(); source = file; revision = fileRevision; resumeAt = 0
        }
        sync()
    }

    fun visible(key: Any, visible: Boolean) { hosts[key]?.let { if (it.visible != visible) { it.visible = visible; sync() } } }

    fun detach(key: Any) {
        hosts.remove(key)?.let(::dropSurface)
        sync()
    }

    private fun dropSurface(host: Host) {
        if (current === host.surface) { runCatching { player?.setSurface(null) }; current = null }
        host.surface.release()
    }

    private fun sync() {
        main.removeCallbacks(releaseIdle)
        val target = hosts.values.lastOrNull { it.visible }
        if (target == null) {
            player?.takeIf { prepared }?.let { runCatching { if (it.isPlaying) it.pause() } }
            if (player != null) main.postDelayed(releaseIdle, if (hosts.isEmpty()) DETACHED_GRACE_MS else HIDDEN_GRACE_MS)
            return
        }
        val file = source ?: return
        if (failedRevision == revision) return
        val active = player ?: open(file) ?: return
        if (!prepared) return // onPrepared continues here
        if (current !== target.surface) { runCatching { active.setSurface(target.surface) }; current = target.surface }
        if (!active.isPlaying) runCatching { active.start() }
    }

    private fun open(file: File): MediaPlayer? = runCatching {
        MediaPlayer().apply {
            setDataSource(file.absolutePath)
            isLooping = true
            setVolume(0f, 0f)
            setOnPreparedListener { ready ->
                if (player !== ready) return@setOnPreparedListener
                prepared = true
                if (resumeAt > 0) runCatching { ready.seekTo(resumeAt.toLong(), MediaPlayer.SEEK_CLOSEST_SYNC) }
                sync()
            }
            setOnErrorListener { failed, _, _ ->
                if (player === failed) { failedRevision = revision; releasePlayer() }
                true
            }
            prepareAsync()
        }
    }.onFailure { failedRevision = revision }.getOrNull()?.also { player = it }

    private fun releasePlayer() {
        main.removeCallbacks(releaseIdle)
        val old = player
        player = null; prepared = false; current = null
        runCatching { old?.release() }
    }
}

/**
 * Imported video wallpaper. The poster frame stays underneath, so there is never a black frame before decoding or
 * while another screen holds the surface. The TextureView draws inside Compose, so the wallpaper Haze source can
 * record it and Liquid Glass samples the current video frame. A new import (another revision, file or size) builds a
 * new view, so the replacement shows at once with its own poster and crop.
 */
@Composable internal fun VideoWallpaper(file: File, poster: File, videoSize: Pair<Int, Int>, revision: Long, modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val posterImage by produceState<ImageBitmap?>(null, poster.path, revision) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(poster.absolutePath)?.asImageBitmap() }.getOrNull() }
    }
    Box(modifier.background(Color.Black)) {
        posterImage?.let { Image(BitmapPainter(it), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        key(file.path, revision, videoSize) {
            val host = remember { Any() }
            DisposableEffect(lifecycle) {
                val observer = LifecycleEventObserver { _, _ ->
                    VideoWallpaperPlayer.visible(host, lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer); VideoWallpaperPlayer.detach(host) }
            }
            AndroidView(factory = { context ->
                TextureView(context).apply {
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            cropCenter(this@apply, width, height, videoSize)
                            VideoWallpaperPlayer.attach(host, Surface(texture), file, revision,
                                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                        }
                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
                            cropCenter(this@apply, width, height, videoSize)
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            VideoWallpaperPlayer.detach(host); return true
                        }
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                    }
                }
            }, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Centre-crop the portrait video to the view, preserving its aspect ratio. */
internal fun centerCropScale(viewWidth: Float, viewHeight: Float, videoWidth: Float, videoHeight: Float): Pair<Float, Float> {
    if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0f || videoHeight <= 0f) return 1f to 1f
    val view = viewWidth / viewHeight
    val video = videoWidth / videoHeight
    return if (video > view) video / view to 1f else 1f to view / video
}

private fun cropCenter(view: TextureView, width: Int, height: Int, videoSize: Pair<Int, Int>) {
    val (sx, sy) = centerCropScale(width.toFloat(), height.toFloat(), videoSize.first.toFloat(), videoSize.second.toFloat())
    view.setTransform(Matrix().apply { setScale(sx, sy, width / 2f, height / 2f) })
}
