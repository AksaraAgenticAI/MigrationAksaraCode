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
 * Real-time wallpapers: AGSL programs that move the approved artwork (water, cloud, petals, rain on glass) or, for
 * Deep Into Space, render the whole scene procedurally. They draw in Compose, so the shared Haze source records every
 * frame and Liquid Glass refracts the moving scene. Display names live in Customize.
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
        float fbm(float2 p) {
            float v = 0.0; float a = 0.5;
            for (int i = 0; i < 4; i++) { v += a*noise(p); p = p*2.03+float2(17.0, 9.0); a *= 0.5; }
            return v;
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
            float glint = pow(clamp(w1*w2, 0.0, 1.0), 6.0)*water;
            c.rgb += half3(glint*0.16)*smoothstep(half(0.35), half(0.9), luminance);
            return c;
        }
    """

    /** Domain-warped drift of the cloud field with slow, soft changes of light. */
    private const val CLOUDS = COMMON + """
        half4 main(float2 p) {
            float2 q = p/size*float2(2.2, 3.0);
            float a = fbm(q+float2(time*0.016, time*0.005));
            float b = fbm(q*1.7-float2(time*0.011, 0.0)+7.0);
            half4 c = art(p+(float2(a, b)-0.5)*size.x*0.02);
            c.rgb *= half(0.97+0.06*a);
            return c;
        }
    """

    /** A few rose petals fall and turn in front of the artwork; few enough to stay calm behind reading. */
    private const val PETALS = COMMON + """
        half4 main(float2 p) {
            half4 c = art(p+float2(sin(time*0.3+p.y*0.004)*1.5, 0.0));
            float k = size.x/1080.0;
            for (int i = 0; i < 12; i++) {
                float n = float(i);
                float speed = (26.0+hash(float2(n, 1.0))*28.0)*k;
                float span = size.y+120.0*k;
                float y = mod(time*speed+hash(float2(n, 3.0))*span, span)-60.0*k;
                float x = mod(hash(float2(n, 2.0))*size.x+sin(time*0.55+n)*26.0*k+y*0.07, size.x);
                float turn = time*(0.4+hash(float2(n, 4.0)))+n;
                float2 r = p-float2(x, y);
                r = float2(cos(turn)*r.x-sin(turn)*r.y, sin(turn)*r.x+cos(turn)*r.y);
                float radius = (7.0+hash(float2(n, 5.0))*6.0)*k;
                float e = length(r/float2(radius, radius*(0.45+0.25*abs(sin(turn*1.3)))));
                float alpha = (1.0-smoothstep(0.65, 1.0, e))*0.82;
                c.rgb = mix(c.rgb, half3(0.84, 0.50, 0.54)*half(0.78+0.22*(1.0-e)), half(alpha));
            }
            return c;
        }
    """

    /** Rain on a window: misted night scene, beaded drops and drops that slide down, each refracting the view. */
    private const val RAIN = COMMON + """
        half4 main(float2 p) {
            float k = size.x/1080.0;
            half4 mist = (art(p+float2(4.0, 3.0)*k)+art(p-float2(4.0, 3.0)*k)+art(p+float2(-3.0, 4.0)*k)+art(p+float2(3.0, -4.0)*k))*0.25;
            float2 g = p/(size.x/9.0);
            float2 id = floor(g); float2 f = fract(g)-0.5;
            float h = hash(id);
            float2 o = (float2(hash(id+3.1), hash(id+7.7))-0.5)*0.6;
            float life = fract(time*0.04+h);
            float bead = (1.0-smoothstep(0.06+0.08*h, 0.10+0.10*h, length(f-o)))*step(0.3, h)*smoothstep(1.0, 0.75, life);
            float2 bend = (f-o)*bead;
            float2 g2 = float2(p.x/(size.x/6.0), p.y/(size.x/6.0));
            float column = floor(g2.x); float hc = hash(float2(column, 9.0));
            float fall = fract(time*(0.05+hc*0.07)+hc);
            float2 cell = float2(fract(g2.x)-0.5+sin(g2.y*3.0+hc*6.0)*0.05, fract(g2.y*0.25-fall*4.0)-0.5);
            float slide = (1.0-smoothstep(0.05, 0.11, length(cell*float2(1.0, 1.6))))*step(0.45, hc);
            float trail = (1.0-smoothstep(0.015, 0.035, abs(cell.x)))*smoothstep(0.0, 0.45, cell.y)*step(0.45, hc)*0.5;
            bend += cell*slide;
            float drops = clamp(bead+slide+trail, 0.0, 1.0);
            half4 through = art(p-bend*size.x*0.09);
            half4 c = mix(mist*half(0.86), through*half(1.04), half(drops));
            return c;
        }
    """

    /** Deep Into Space: procedural, three slow star layers with soft twinkle over a faint, neutral nebula. */
    private const val SPACE = COMMON + """
        half4 main(float2 p) {
            float2 uv = (p-size*0.5)/size.y;
            half3 c = half3(0.010, 0.014, 0.028)+half3(0.018, 0.026, 0.045)*half(1.0-length(uv));
            float cloud = fbm(uv*2.2+float2(time*0.004, time*0.001));
            c += half3(0.045, 0.065, 0.095)*half(smoothstep(0.45, 0.85, cloud));
            for (int layer = 0; layer < 3; layer++) {
                float l = float(layer);
                float scale = 18.0+l*24.0;
                float drift = time*(0.0025+l*0.003);
                float2 g = (uv+float2(drift, drift*0.3))*scale;
                float2 id = floor(g); float2 f = fract(g)-0.5;
                float h = hash(id+l*13.0);
                if (h > 0.86) {
                    float2 o = (float2(hash(id+1.7), hash(id+4.3))-0.5)*0.7;
                    float twinkle = 0.6+0.4*sin(time*(0.8+h*2.5)+h*40.0);
                    float s = (1.0-smoothstep(0.0, 0.09, length(f-o)))*twinkle*(0.45+l*0.25);
                    c += half3(s*0.92, s*0.96, s);
                }
            }
            return half4(c, 1.0);
        }
    """

    fun source(id: String): String? = when (id) {
        "live:the_quiet_between_tides" -> TIDES
        "live:veil_of_clouds" -> CLOUDS
        "live:behind_the_rose_wall" -> PETALS
        "live:midnight_rain" -> RAIN
        "live:deep_into_space" -> SPACE
        else -> null
    }
}

/** One clock for every live surface, so the root wallpaper, preview and thumbnails stay in step. */
private val liveEpoch = System.nanoTime()

@Composable internal fun LiveShaderWallpaper(id: String, modifier: Modifier = Modifier, thumbnail: Boolean = false) {
    val source = LiveWallpaperShaders.source(id)
    if (source == null || Build.VERSION.SDK_INT < 33) {
        Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val context = LocalContext.current
    val art by produceState<android.graphics.Bitmap?>(null, id, thumbnail) {
        value = withContext(Dispatchers.IO) { decodeArtwork(context, id, if (thumbnail) 160 else 1600) }
    }
    val shader = remember(id) { RuntimeShader(source) }
    val time = remember { mutableFloatStateOf(12f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val animate = aksaraAnimationsEnabled() && !my.aksara.nativeapp.core.design.LocalAksaraMotionLocked.current
    LaunchedEffect(id, animate) {
        if (!animate) return@LaunchedEffect
        // Frames run only while the screen is visible; the clock keeps going, so motion resumes in place.
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) withFrameNanos { now -> time.floatValue = ((now - liveEpoch) / 1e9f) % 3600f }
        }
    }
    val image = art
    if (image == null && id != "live:deep_into_space") {
        Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val input = remember(image) {
        val bitmap = image ?: android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap to BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }
    Canvas(modifier) {
        shader.setInputShader("image", input.second)
        shader.setFloatUniform("imageSize", input.first.width.toFloat(), input.first.height.toFloat())
        shader.setFloatUniform("size", size.width, size.height)
        shader.setFloatUniform("time", time.floatValue)
        drawRect(ShaderBrush(shader))
    }
}

private fun decodeArtwork(context: Context, id: String, longSide: Int): android.graphics.Bitmap? = runCatching {
    if (id == "live:deep_into_space") return@runCatching null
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
 */
internal object VideoWallpaperPlayer {
    private class Host(val surface: Surface, var visible: Boolean)
    private val hosts = LinkedHashMap<Any, Host>()
    private var player: MediaPlayer? = null
    private var source: File? = null
    private var revision = -1L
    private var current: Surface? = null
    private val main = Handler(Looper.getMainLooper())
    private val releaseLater = Runnable { if (hosts.isEmpty()) releasePlayer() }

    fun attach(key: Any, surface: Surface, file: File, fileRevision: Long, visible: Boolean) {
        main.removeCallbacks(releaseLater)
        hosts.remove(key)?.surface?.release()
        hosts[key] = Host(surface, visible)
        if (source != file || revision != fileRevision) { releasePlayer(); source = file; revision = fileRevision }
        sync()
    }

    fun visible(key: Any, visible: Boolean) { hosts[key]?.let { it.visible = visible; sync() } }

    fun detach(key: Any) {
        hosts.remove(key)?.let { host ->
            if (current === host.surface) { runCatching { player?.setSurface(null) }; current = null }
            host.surface.release()
        }
        sync()
        // Short grace: navigation re-attaches within a frame or two without restarting the video.
        if (hosts.isEmpty()) main.postDelayed(releaseLater, 1500L)
    }

    private fun sync() {
        val target = hosts.values.lastOrNull { it.visible }
        val file = source ?: return
        if (target == null) { runCatching { player?.pause() }; return }
        val active = player ?: runCatching {
            MediaPlayer().apply {
                setDataSource(file.absolutePath)
                isLooping = true
                setVolume(0f, 0f)
                setOnErrorListener { _, _, _ -> releasePlayer(); true }
                prepare()
            }
        }.getOrNull()?.also { player = it } ?: return
        if (current !== target.surface) { runCatching { active.setSurface(target.surface) }; current = target.surface }
        if (!active.isPlaying) runCatching { active.start() }
    }

    private fun releasePlayer() {
        runCatching { player?.release() }
        player = null; current = null
    }
}

/**
 * Imported video wallpaper. The poster frame stays underneath, so there is never a black frame before decoding or
 * while another screen holds the surface. The TextureView draws inside Compose, so the wallpaper Haze source can
 * record it and Liquid Glass samples the current video frame.
 */
@Composable internal fun VideoWallpaper(file: File, poster: File, videoSize: Pair<Int, Int>, revision: Long, modifier: Modifier = Modifier) {
    val key = remember { Any() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val posterImage by produceState<ImageBitmap?>(null, poster.path, revision) {
        value = withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(poster.absolutePath)?.asImageBitmap() }.getOrNull() }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            VideoWallpaperPlayer.visible(key, lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); VideoWallpaperPlayer.detach(key) }
    }
    Box(modifier.background(Color.Black)) {
        posterImage?.let { Image(BitmapPainter(it), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        AndroidView(factory = { context ->
            TextureView(context).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        cropCenter(this@apply, width, height, videoSize)
                        VideoWallpaperPlayer.attach(key, Surface(texture), file, revision,
                            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                    }
                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
                        cropCenter(this@apply, width, height, videoSize)
                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        VideoWallpaperPlayer.detach(key); return true
                    }
                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                }
            }
        }, modifier = Modifier.fillMaxSize())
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
