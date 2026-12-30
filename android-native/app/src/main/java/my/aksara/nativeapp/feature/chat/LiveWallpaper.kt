package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.ContentScale
import my.aksara.nativeapp.R

/** System wallpaper clock independent of Activity presentation. */
private val liveEpoch = System.nanoTime()

/** The live clock in seconds. The scenes wrap their own cycles, so motion never jumps. */
internal fun liveSeconds(now: Long): Double = (now - liveEpoch).coerceAtLeast(0L) / 1e9

/** Ambient motion is slow; 30 frames a second keeps the system wallpaper smooth. */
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
    "live:a_parliament_of_kittens" -> listOf(LiveMap("photo", wallpaperResource(id)), LiveMap("asleep", R.drawable.live_kittens_asleep),
        LiveMap("depth", R.drawable.live_kittens_depth, data = true), LiveMap("rig", R.drawable.live_kittens_rig, data = true), grain)
    "live:rose_in_the_mist" -> listOf(LiveMap("photo", wallpaperResource(id)),
        LiveMap("depth", R.drawable.live_mist_depth, data = true), grain, LiveMap("", R.drawable.live_mist_leaves))
    else -> emptyList()
}

/** One live wallpaper with its pictures and programs. Used only by the Android system wallpaper service. */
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
            to[0] = images[0].width - (size.width - from.x) / scale
            to[1] = (from.y - size.height / 2) / scale + images[0].height / 2f
        }
        if (at != null) place(at, finger)
        if (singing != null) place(singing, singer)
        // A wall clock that costs one call a frame; the scenes only care about the hour.
        val wall = System.currentTimeMillis()
        scene.feel((wall + java.util.TimeZone.getDefault().getOffset(wall)) % DAY_MILLIS / 3_600_000.0, false)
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
 * Decoded pictures owned by the Android system wallpaper process. Bounded by bytes; least recently used goes first.
 */
private object LiveArtwork {
    private val cache = object : android.util.LruCache<Int, Bitmap>(40 shl 20) {
        override fun sizeOf(key: Int, value: Bitmap) = value.allocationByteCount
    }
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
