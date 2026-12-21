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
 * The real-time wallpaper: an AGSL program that moves the approved The Quiet Between Tides artwork (ocean swell and
 * glints). It draws in Compose, so the shared Haze source records every frame and Liquid Glass refracts the moving
 * scene. Owner decision (post-build #754): it is the only live wallpaper besides an imported video.
 */
internal object LiveWallpaperShaders {
    private const val COMMON = """
        uniform shader image;
        uniform float2 imageSize;
        uniform float2 size;
        uniform float time;
        float2 cover(float2 p) {
            float s = max(size.x/imageSize.x, size.y/imageSize.y);
            return (p-(size-imageSize*s)*0.5)/s;
        }
        half4 art(float2 p) { return image.eval(clamp(cover(p), float2(0.5), imageSize-float2(0.5))); }
        float hash(float2 p) { return fract(sin(dot(p, float2(127.1, 311.7)))*43758.5453); }
        float noise(float2 p) {
            float2 i = floor(p); float2 f = fract(p); float2 u = f*f*(3.0-2.0*f);
            return mix(mix(hash(i), hash(i+float2(1,0)), u.x), mix(hash(i+float2(0,1)), hash(i+float2(1,1)), u.x), u.y);
        }
    """

    /** Ocean swell refracts the lower scene, light glints on wave crests, and the sky drifts very slowly. */
    private const val TIDES = COMMON + """
        half4 main(float2 p) {
            float2 uv = p/size; float k = size.x/1080.0;
            float water = smoothstep(0.42, 0.78, uv.y);
            float w1 = sin(p.x*0.017/k + time*0.85 + sin(p.y*0.010/k + time*0.35)*2.0);
            float w2 = sin(p.x*0.039/k - time*1.20 + p.y*0.021/k);
            float2 swell = float2(w1*2.4+w2*1.2, (w1+w2)*1.8)*k*water*(0.35+uv.y);
            float2 sky = float2(sin(time*0.045)*7.0*k, 0.0)*(1.0-water)*(1.0-uv.y);
            half4 c = art(p+swell+sky);
            half luminance = dot(c.rgb, half3(0.299, 0.587, 0.114));
            // Glints are small sparkles where a crest meets the light, not continuous bands along the wave product.
            float crest = smoothstep(0.35, 0.9, w1*w2);
            float sparkle = smoothstep(0.80, 0.97, noise(float2(p.x/(3.2*k)+time*0.9, p.y/(1.6*k)-time*0.4)));
            float glint = crest*sparkle*water;
            c.rgb += half3(glint*0.22)*smoothstep(half(0.35), half(0.9), luminance);
            return c;
        }
    """

    fun source(id: String): String? = when (id) {
        "live:the_quiet_between_tides" -> TIDES
        else -> null
    }
}

/** One clock for every live surface, so the root wallpaper, preview and thumbnails stay in step. */
private val liveEpoch = System.nanoTime()

/** Ambient motion is slow; 30 frames a second keeps it smooth and halves shader and glass-blur work. */
private const val LIVE_FRAME_NANOS = 30_000_000L

@Composable internal fun LiveShaderWallpaper(id: String, modifier: Modifier = Modifier, thumbnail: Boolean = false) {
    val source = LiveWallpaperShaders.source(id)
    if (source == null || Build.VERSION.SDK_INT < 33) {
        Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val context = LocalContext.current
    val art by produceState(LiveArtwork.cached(id, thumbnail), id, thumbnail) {
        if (value == null) value = withContext(Dispatchers.IO) { LiveArtwork.load(context, id, thumbnail) }
    }
    val shader = remember(id) { RuntimeShader(source) }
    // A list thumbnail is a still frame: only the full-size wallpaper and its preview animate.
    val time = remember { mutableFloatStateOf(12f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val animate = !thumbnail && aksaraAnimationsEnabled() && !my.aksara.nativeapp.core.design.LocalAksaraMotionLocked.current
    LaunchedEffect(id, animate) {
        if (!animate) return@LaunchedEffect
        // Frames run only while the screen is visible; the clock keeps going, so motion resumes in place.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = 0L
            while (true) withFrameNanos { now ->
                if (now - last >= LIVE_FRAME_NANOS) { last = now; time.floatValue = ((now - liveEpoch) / 1e9f) % 3600f }
            }
        }
    }
    val image = art
    if (image == null) {
        Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val input = remember(image) { image to BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    Canvas(modifier) {
        shader.setInputShader("image", input.second)
        shader.setFloatUniform("imageSize", input.first.width.toFloat(), input.first.height.toFloat())
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("time", time.floatValue)
        drawRect(ShaderBrush(shader))
    }
}

/**
 * Decoded artwork shared by every live surface (root wallpaper, preview, thumbnails), so returning to a screen or
 * opening Customize does not decode the same image again. Bounded by bytes; least recently used goes first.
 */
private object LiveArtwork {
    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(40 shl 20) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.allocationByteCount
    }
    private fun key(id: String, thumbnail: Boolean) = "$id:$thumbnail"
    fun cached(id: String, thumbnail: Boolean): android.graphics.Bitmap? = cache.get(key(id, thumbnail))
    fun load(context: Context, id: String, thumbnail: Boolean): android.graphics.Bitmap? =
        cached(id, thumbnail) ?: decodeArtwork(context, id, if (thumbnail) 160 else 1600)?.also { cache.put(key(id, thumbnail), it) }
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
