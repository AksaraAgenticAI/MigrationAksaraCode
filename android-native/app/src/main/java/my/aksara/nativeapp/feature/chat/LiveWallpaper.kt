package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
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
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import my.aksara.nativeapp.core.design.aksaraMotionAllowed
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.AksaraTilt
import my.aksara.nativeapp.core.design.aksaraAnimationsWanted
import my.aksara.nativeapp.core.design.defaultWallpaperId
import my.aksara.nativeapp.core.design.liveWallpaperIds
import my.aksara.nativeapp.core.design.migratedWallpaperId
import java.io.File

/** One clock for every live surface, so the root wallpaper and the preview stay in step. */
private val liveEpoch = System.nanoTime()

/** The live clock in seconds. The scenes wrap their own cycles, so motion never jumps. */
internal fun liveSeconds(now: Long): Double = (now - liveEpoch).coerceAtLeast(0L) / 1e9

/** Where a finger is on the window, for the wallpaper only. Read when a frame is drawn, so moving it composes nothing. */
internal object LiveTouch {
    @Volatile var at: Offset? = null
        set(value) { field = value; if (value != null) { last = value; since = android.os.SystemClock.uptimeMillis() } }
    private var last: Offset? = null
    private var since = 0L
    /** The place of a tap that has just been, for a page that grows out of its button; not the place of an old one. */
    fun recent(within: Long = 900L): Offset? = last?.takeIf { android.os.SystemClock.uptimeMillis() - since <= within }
}

/** Whether Mochy is playing, as its media session says. For the wallpaper only, and read like [LiveTouch]. */
internal object LiveMusic { @Volatile var playing = false }

/** Where the face of Sara is on the window while she sings, for the wallpaper of the same screen only. Read like [LiveTouch]. */
internal object LiveSinger { @Volatile var at: Offset? = null }

/** What Voice Chat measures: whose turn it is and how loud it is, 0 to 1. For the wallpaper only, and read like [LiveTouch]. */
internal object LiveVoice { @Volatile var listening = false; @Volatile var speaking = false; @Volatile var level = 0f }

/** Lets the live wallpaper see the finger. Nothing is consumed: every gesture keeps its meaning. */
internal fun Modifier.liveWallpaperTouch(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        try {
            while (true) LiveTouch.at = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed }?.position
        } finally { LiveTouch.at = null }
    }
}

/**
 * The time of the living scenes in Aksara. It stands still while none of them moves, so a scene goes on from the pose
 * it was left in, and one that opens over another continues it.
 */
internal object LiveClock {
    var now = System.nanoTime(); private set
    private var frame = 0L
    fun resume() { frame = 0L }
    fun step(at: Long): Long {
        if (frame != 0L && at > frame) now += at - frame
        frame = at
        return now
    }
}

/** Ambient motion is slow; 30 frames a second keeps it smooth and halves shader and glass-blur work. */
private const val LIVE_FRAME_NANOS = 30_000_000L
/** For the half second of a blink: every refresh of a 60 Hz display. */
private const val LIVE_SWIFT_NANOS = 15_000_000L
/** Short enough to be awake for the frame that is due on any display. */
internal const val LIVE_REST_MILLIS = 20L
private const val DAY_MILLIS = 86_400_000L

/** One picture that a live wallpaper reads; without a [name] the scene draws from it itself. [data] holds measurements, not colours, and is never colour-converted. */
private class LiveMap(val name: String, val resource: Int, val data: Boolean = false, val tiles: Boolean = false)
private val grain = LiveMap("grain", R.drawable.live_grain, data = true, tiles = true)
private fun liveMaps(id: String): List<LiveMap> = when (id) {
    "live:when_the_rain_remembers" -> listOf(LiveMap("city", R.drawable.live_rain_city),
        LiveMap("mist", R.drawable.live_rain_fog), grain)
    "live:a_parliament_of_kittens" -> listOf(LiveMap("photo", wallpaperResource(id)), LiveMap("asleep", R.drawable.live_kittens_asleep),
        LiveMap("depth", R.drawable.live_kittens_depth, data = true), LiveMap("rig", R.drawable.live_kittens_rig, data = true), grain)
    "live:rose_in_the_mist" -> listOf(LiveMap("photo", wallpaperResource(id)),
        LiveMap("depth", R.drawable.live_mist_depth, data = true), grain, LiveMap("", R.drawable.live_mist_leaves))
    else -> emptyList()
}

@Composable internal fun LiveShaderWallpaper(id: String, modifier: Modifier = Modifier, moving: Boolean = true) {
    val source = LiveWallpaperShaders.source(id)
    val context = LocalContext.current
    val animate = aksaraAnimationsWanted(context) && !my.aksara.nativeapp.core.design.LocalAksaraMotionLocked.current
    // Without motion the artwork is shown as it is.
    if (source.isEmpty() || Build.VERSION.SDK_INT < 33 || !animate) { StillWallpaper(id, modifier); return }
    // While a launch is still behind its splash there is nothing to bridge: decoding the still picture on the main
    // thread would only hold up the first frame.
    var bridge by remember(id) { mutableStateOf(!LiveArtwork.warming) }
    // The key gives each wallpaper its own state: produceState alone keeps the pictures of the one before.
    val art by key(id) {
        produceState(LiveArtwork.cached(liveMaps(id)), id) {
            if (value == null) value = withContext(Dispatchers.IO) { LiveArtwork.load(context, liveMaps(id)) }
            if (value == null) bridge = true
        }
    }
    val images = art
    if (images == null) { if (bridge) StillWallpaper(id, modifier); return }
    val painter = remember(id, images) {
        try { LivePainter(id, images) } catch (failure: IllegalArgumentException) {
            android.util.Log.w("LiveWallpaper", "Shader rejected for $id", failure)
            null
        }
    }
    if (painter == null) { StillWallpaper(id, modifier); return }
    val time = remember { mutableLongStateOf(LiveClock.now) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(painter, moving) {
        // Nothing is drawn again behind a page that covers the chat, nor while the app is hidden.
        if (!moving) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            LiveClock.resume()
            var last = 0L
            // Declared endless, so a test that waits for the screen to settle does not wait for the wallpaper.
            while (true) {
                var moved = false
                withInfiniteAnimationFrameNanos { now ->
                    if (now - last >= painter.pace) { last = now; time.longValue = LiveClock.step(now); moved = true }
                }
                // Let the main thread sleep instead of waking for every refresh of the display in between.
                if (moved && !painter.swift) kotlinx.coroutines.delay(LIVE_REST_MILLIS)
            }
        }
    }
    val depth=moving && aksaraMotionAllowed()
    Canvas(modifier) {
        with(painter) {
            // Sensor updates are sampled at the existing scene frame cadence, not a second draw clock.
            val lean = if(depth) Snapshot.withoutReadObservation { Offset(AksaraTilt.x,AksaraTilt.y) } else Offset.Zero
            paint(time.longValue, LiveTouch.at, lean.x, lean.y, LiveSinger.at)
        }
    }
}

/** One live wallpaper with its pictures and programs. It paints any surface: a screen of Aksara, or the phone's own wallpaper. */
@androidx.annotation.RequiresApi(33)
internal class LivePainter(id: String, private val images: List<Bitmap>) {
    private val scene = liveScene(id)
    private val finger = FloatArray(2)
    private val singer = FloatArray(2)
    private val programs = LiveWallpaperShaders.source(id).map { code ->
        val shader = RuntimeShader(code)
        liveMaps(id).forEachIndexed { i, map ->
            if ("uniform shader ${map.name};" !in code) return@forEachIndexed
            val input = linearShader(images[i], if (map.tiles) Shader.TileMode.REPEAT else Shader.TileMode.CLAMP)
            if (map.data) shader.setInputBuffer(map.name, input) else shader.setInputShader(map.name, input)
        }
        shader to ShaderBrush(shader)
    }
    // The size and seed are invariant across a program's draws in one frame.
    // Rebind every program on the next paint (including a redraw of the same time).
    private val frameBound = BooleanArray(programs.size)
    val swift: Boolean get() = scene.swift
    /** The least time between two frames. */
    val pace: Long get() = if (scene.swift) LIVE_SWIFT_NANOS else LIVE_FRAME_NANOS

    fun DrawScope.paint(now: Long, at: Offset?, leanX: Float, leanY: Float, singing: Offset? = null, between: DrawScope.() -> Unit = {}) {
        val seconds = liveSeconds(now)
        // The same crop as the shader: the kittens stay at the right edge.
        val scale = maxOf(size.width / images[0].width, size.height / images[0].height)
        fun place(from: Offset, to: FloatArray) {
            if (scene is RainScene) {
                to[0] = from.x / size.width.coerceAtLeast(1f)
                to[1] = from.y / size.height.coerceAtLeast(1f)
            } else {
                to[0] = images[0].width - (size.width - from.x) / scale
                to[1] = (from.y - size.height / 2) / scale + images[0].height / 2f
            }
        }
        if (at != null) place(at, finger)
        if (singing != null) place(singing, singer)
        // A wall clock that costs one call a frame; the scenes only care about the hour.
        val wall = System.currentTimeMillis()
        scene.feel((wall + java.util.TimeZone.getDefault().getOffset(wall)) % DAY_MILLIS / 3_600_000.0, LiveMusic.playing)
        scene.hear(LiveVoice.listening, LiveVoice.speaking, LiveVoice.level)
        scene.watch(if (singing == null) null else singer)
        scene.advance(seconds, if (at == null) null else finger)
        frameBound.fill(false)
        val seed = (seconds % 1.0 * 91).toFloat()
        scene.paint(size.width, size.height, leanX, leanY) { program, left, top, right, bottom, uniforms ->
            val (shader, brush) = programs[program]
            if (!frameBound[program]) {
                shader.setFloatUniform("size", size.width, size.height)
                shader.setFloatUniform("seed", seed)
                frameBound[program] = true
            }
            uniforms(shader)
            drawRect(brush, Offset(left, top), Size(right - left, bottom - top))
        }
        between()
        // Move only foreground particles. Face, eyes and touch coordinates share one crop.
        val travel=size.minDimension*.012f
        translate(leanX.coerceIn(-1f,1f)*travel,leanY.coerceIn(-1f,1f)*travel) {
            with(scene) { details(images) }
        }
    }

    companion object {
        /** Reads the pictures; never on the main thread. Null when one of them is missing. */
        fun load(context: Context, id: String): LivePainter? = LiveArtwork.load(context, liveMaps(id))?.let { LivePainter(id, it) }
    }
}

/** The artwork of a wallpaper. The kittens peek in from the right, so that edge is never cropped. */
@Composable internal fun StillWallpaper(id: String, modifier: Modifier = Modifier) =
    Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, alignment = Alignment.CenterEnd, contentScale = ContentScale.Crop)

@androidx.annotation.RequiresApi(33)
private fun linearShader(bitmap: Bitmap, edge: Shader.TileMode) =
    BitmapShader(bitmap, edge, edge).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR }

/**
 * Decoded pictures shared by every live surface (root wallpaper and preview), so returning to a screen or
 * opening Customize does not decode the same image again. Bounded by bytes; least recently used goes first.
 */
private object LiveArtwork {
    private val cache = object : android.util.LruCache<Int, Bitmap>(40 shl 20) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }
    fun forget() = cache.evictAll()
    fun cached(maps: List<LiveMap>): List<Bitmap>? = maps.map { cache.get(it.resource) ?: return null }
    @Volatile var warming = false
    private val reading = java.util.concurrent.ConcurrentHashMap<Int, Any>()
    /** All of them or none: a missing picture leaves the still artwork on screen. */
    fun load(context: Context, maps: List<LiveMap>): List<Bitmap>? = maps.map { read(context, it) ?: return null }
    /** Two callers of one picture share one decode. */
    fun read(context: Context, map: LiveMap): Bitmap? = cache.get(map.resource) ?: synchronized(reading.computeIfAbsent(map.resource) { Any() }) {
        cache.get(map.resource) ?: runCatching {
            BitmapFactory.decodeResource(context.resources, map.resource, BitmapFactory.Options().apply { inScaled = false })
        }.getOrNull()?.also { cache.put(map.resource, it) }
    }
}

/** A wallpaper on screen holds its own pictures; this only stops them being kept for later. */
internal fun forgetLiveArtwork() = LiveArtwork.forget()

/**
 * Reads the pictures of the chosen live wallpaper side by side while Android still shows the splash, long before the
 * first composition asks for them. Returns when they are ready; the others load as before.
 */
internal suspend fun warmLiveWallpaper(context: Context) = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < 33 || !aksaraAnimationsWanted(context)) return@withContext
    val saved = context.getSharedPreferences("aksara_appearance_v1", Context.MODE_PRIVATE)
    if (saved.getString("theme", "default") in setOf("light", "dark")) return@withContext
    val id = migratedWallpaperId(saved.getString("wallpaper", defaultWallpaperId)) ?: return@withContext
    if (id !in liveWallpaperIds) return@withContext
    LiveArtwork.warming = true
    try { kotlinx.coroutines.coroutineScope { liveMaps(id).forEach { map -> launch { LiveArtwork.read(context, map) } } } }
    finally { LiveArtwork.warming = false }
}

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
@Composable internal fun VideoWallpaper(file: File, poster: File, videoSize: Pair<Int, Int>, revision: Long, modifier: Modifier = Modifier, moving: Boolean = true) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val posterImage by produceState<ImageBitmap?>(null, poster.path, revision) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(poster.absolutePath)?.asImageBitmap() }.getOrNull() }
    }
    Box(modifier.background(Color.Black)) {
        posterImage?.let { Image(BitmapPainter(it), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        key(file.path, revision, videoSize) {
            val host = remember { Any() }
            val plays by rememberUpdatedState(moving)
            fun shown() = plays && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            // A video that waits behind a page keeps its last frame.
            LaunchedEffect(moving) { VideoWallpaperPlayer.visible(host, shown()) }
            DisposableEffect(lifecycle) {
                val observer = LifecycleEventObserver { _, _ -> VideoWallpaperPlayer.visible(host, shown()) }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer); VideoWallpaperPlayer.detach(host) }
            }
            AndroidView(factory = { context ->
                TextureView(context).apply {
                    isOpaque = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            cropCenter(this@apply, width, height, videoSize)
                            VideoWallpaperPlayer.attach(host, Surface(texture), file, revision, shown())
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
