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
 * Real-time wallpapers: AGSL programs that move the approved artwork (water, cloud, petals, rain on glass) or render
 * the whole scene procedurally (Deep Into Space, After the Sunset, The Last Train Home). They draw in Compose, so the shared Haze source records every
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
            // Glints are small sparkles where a crest meets the light, not continuous bands along the wave product.
            float crest = smoothstep(0.35, 0.9, w1*w2);
            float sparkle = smoothstep(0.80, 0.97, noise(float2(p.x/(3.2*k)+time*0.9, p.y/(1.6*k)-time*0.4)));
            float glint = crest*sparkle*water;
            c.rgb += half3(glint*0.22)*smoothstep(half(0.35), half(0.9), luminance);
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

    /**
     * Rain on a window: a misted night scene behind the glass. Each drop is a small lens: through it the scene is sharp,
     * inverted and slightly minified, its rim darkens where light bends away, and a soft highlight sits up-left. Beads
     * appear and evaporate in place; a few larger drops slide down and leave a short clear trail.
     */
    private const val RAIN = COMMON + """
        half4 mist(float2 p, float k) {
            return (art(p+float2(4.0, 3.0)*k)+art(p-float2(4.0, 3.0)*k)+art(p+float2(-3.0, 4.0)*k)+art(p+float2(3.0, -4.0)*k))*0.25*half(0.86);
        }
        // d: position inside the drop, -1..1 across its radius r (pixels). Returns the drop's colour and coverage.
        half4 lens(float2 p, float2 d, float r) {
            float e = length(d);
            half4 through = art(p-d*r*1.6);
            float rim = smoothstep(0.55, 1.0, e);
            float highlight = 1.0-smoothstep(0.0, 0.32, length(d-float2(-0.34, -0.42)));
            half3 c = through.rgb*half(1.06-0.38*rim)+half3(highlight*0.32);
            return half4(c, 1.0);
        }
        half4 main(float2 p) {
            float k = size.x/1080.0;
            half4 c = mist(p, k);
            // Beads: one per cell, appearing and slowly evaporating.
            float cellSize = size.x/9.0;
            float2 g = p/cellSize;
            float2 id = floor(g); float2 f = fract(g)-0.5;
            float h = hash(id);
            float2 o = (float2(hash(id+3.1), hash(id+7.7))-0.5)*0.6;
            float life = fract(time*0.04+h);
            float radius = (0.07+0.07*h)*smoothstep(1.0, 0.8, life)*step(0.3, h);
            float2 d = (f-o)/max(radius, 0.001);
            float bead = (1.0-smoothstep(0.85, 1.0, length(d)))*step(0.001, radius);
            c = mix(c, lens(p, d, radius*cellSize), half(bead));
            // Sliding drops with a clear trail behind them.
            float lane = size.x/6.0;
            float2 g2 = p/lane;
            float column = floor(g2.x); float hc = hash(float2(column, 9.0));
            float fall = fract(time*(0.05+hc*0.07)+hc);
            float2 cell = float2(fract(g2.x)-0.5+sin(g2.y*3.0+hc*6.0)*0.05, fract(g2.y*0.25-fall*4.0)-0.5);
            float active = step(0.45, hc);
            float trail = (1.0-smoothstep(0.012, 0.03, abs(cell.x)))*smoothstep(0.0, 0.45, cell.y)*active;
            c = mix(c, art(p)*half(0.95), half(trail*0.55));
            float2 sd = cell*float2(1.0, 1.6)/0.1;
            float slide = (1.0-smoothstep(0.85, 1.0, length(sd)))*active;
            c = mix(c, lens(p, sd, 0.1*lane), half(slide));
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

    /** After the Sunset: procedural dusk, afterglow, lit stratus, first stars and three hazy ridges with a tree line. */
    private const val SUNSET = COMMON + """
        // After the Sunset: the sun has just gone; a warm band holds at the horizon under a violet sky, thin clouds
        // are lit from below, the first stars come out and three ridges fade into the haze.
        half3 dusk(float y, float hz) {
            float t = clamp(y/hz, 0.0, 1.0);
            half3 c = mix(half3(0.030, 0.040, 0.105), half3(0.180, 0.135, 0.285), half(smoothstep(0.0, 0.62, t)));
            c = mix(c, half3(0.560, 0.300, 0.360), half(smoothstep(0.52, 0.93, t)));
            return mix(c, half3(0.980, 0.580, 0.330), half(smoothstep(0.86, 1.0, t)*0.9));
        }
        float ridge(float x, float seed, float freq, float amp) {
            float r = (fbm(float2(x*freq+seed, seed*1.7))-0.5)*amp;
            r += (noise(float2(x*freq*5.0+seed, 3.0))-0.5)*amp*0.22;
            return r + (noise(float2(x*freq*17.0+seed, 5.0))-0.5)*amp*0.06;
        }
        half4 main(float2 p) {
            float2 uv = p/size; float aspect = size.x/size.y; float k = size.x/1080.0;
            float hz = 0.63; float y = uv.y; float x = uv.x*aspect;
            half3 c = dusk(y, hz);
            // Afterglow where the sun went down, breathing very slowly.
            float2 s = float2((uv.x-0.66)*aspect, (y-hz)*2.4);
            c += half3(1.0, 0.56, 0.30)*half(exp(-length(s)*4.2)*(0.46+0.04*sin(time*0.11)));
            // First stars: only in the darker upper sky.
            float2 g = p/(26.0*k); float2 id = floor(g); float h = hash(id);
            if (h > 0.93) {
                float2 o = (float2(hash(id+1.3), hash(id+5.1))-0.5)*0.6;
                float tw = 0.65+0.35*sin(time*(0.7+h*2.0)+h*50.0);
                float star = (1.0-smoothstep(0.0, 0.11, length(fract(g)-0.5-o)))*tw*(1.0-smoothstep(0.08, 0.42, y));
                c += half3(star*0.85, star*0.88, star);
            }
            // Thin stratus, lit from below near the horizon.
            float n = fbm(float2(x*1.6+time*0.006, y*13.0-time*0.002));
            float band = smoothstep(0.20, 0.42, y)*(1.0-smoothstep(0.58, 0.66, y));
            float cover = smoothstep(0.52, 0.78, n)*band;
            half3 lit = mix(half3(0.230, 0.150, 0.250), half3(0.950, 0.520, 0.420), half(smoothstep(0.30, 0.64, y)));
            c = mix(c, lit, half(cover*0.78));
            // Three ridges, far to near: each darker, with haze along its crest.
            for (int i = 0; i < 3; i++) {
                float l = float(i);
                float base = hz-0.004+l*0.05+ridge(x, 11.0+l*7.0, 1.6+l*1.1, 0.12-l*0.02);
                float top = base;
                // The nearest ridge carries a fine tree line against the glow.
                if (i == 2) {
                    float u = x*80.0; float cell = floor(u); float f = fract(u)-0.5;
                    float crown = hash(float2(cell, 7.0));
                    top -= sqrt(max(0.0, 0.25-f*f))*2.0*(0.004+0.010*crown*crown)+noise(float2(x*60.0, 2.0))*0.004;
                }
                if (y > top) {
                    half3 body = mix(half3(0.300, 0.190, 0.290), half3(0.020, 0.022, 0.045), half(l/2.0));
                    // Haze follows the ground, not each tree, so crowns stay clean silhouettes.
                    float haze = exp(-max(y-base, 0.0)*(18.0+l*10.0))*(0.32-l*0.09)*step(base, y);
                    c = mix(body, half3(0.900, 0.520, 0.400), half(haze));
                }
            }
            c *= half(1.0-0.22*length((uv-0.5)*float2(0.8, 1.0)));
            c += half3((hash(p)-0.5)/255.0);
            return half4(c, 1.0);
        }
    """

    /** The Last Train Home: procedural night, a lit train crossing a viaduct, the far town and its reflection. */
    private const val TRAIN = COMMON + """
        // The Last Train Home: a late train crosses a viaduct over still water at night. Its lit windows move across
        // the dark and stretch into reflections; a crescent moon and the far town sit quietly above the hills.
        // Lit windows of three carriages on the viaduct deck; [body] is the carriage silhouette.
        float carriages(float2 uv, float aspect, float time, out float body) {
            float deck = 0.612; float height = 0.018;
            float span = 0.36; float lead = fract(time/52.0)*(aspect+span+0.3)-span-0.15;
            float x = uv.x*aspect-lead;
            body = 0.0;
            if (x < 0.0 || x > span || uv.y < deck-height || uv.y > deck) return 0.0;
            float car = fract(x/(span/3.0)); float index = floor(x/(span/3.0));
            float gap = step(0.012, car)*step(car, 0.988);
            float roof = smoothstep(deck-height, deck-height+0.002, uv.y+0.004*pow(abs(car-0.5)*2.0, 6.0));
            body = gap*roof;
            float wy = smoothstep(deck-0.0135, deck-0.0125, uv.y)*(1.0-smoothstep(deck-0.0075, deck-0.0065, uv.y));
            float pane = fract(car*11.0); float slot = floor(car*11.0);
            float wx = step(0.09, car)*step(car, 0.91)*smoothstep(0.18, 0.24, pane)*(1.0-smoothstep(0.80, 0.86, pane));
            // Not every window is lit, and lit ones differ slightly in warmth.
            float on = step(0.22, hash(float2(slot, index+3.0)));
            return body*wy*wx*on*(0.8+0.2*hash(float2(slot, index)));
        }
        half3 night(float2 p, float2 uv, float aspect, float k) {
            float y = uv.y; float hz = 0.585;
            half3 c = mix(half3(0.012, 0.018, 0.045), half3(0.075, 0.095, 0.165), half(smoothstep(0.0, hz, y)));
            float2 g = p/(22.0*k); float2 id = floor(g); float h = hash(id);
            if (h > 0.92) {
                float2 o = (float2(hash(id+1.3), hash(id+5.1))-0.5)*0.6;
                float tw = 0.6+0.4*sin(time*(0.6+h*2.0)+h*50.0);
                c += half3((1.0-smoothstep(0.0, 0.1, length(fract(g)-0.5-o)))*tw*0.75*(1.0-smoothstep(0.25, 0.55, y)));
            }
            float2 m = float2((uv.x-0.74)*aspect, y-0.17);
            float moon = (1.0-smoothstep(0.034, 0.037, length(m)))*smoothstep(0.030, 0.034, length(m-float2(0.016, -0.008)));
            c += half3(0.95, 0.92, 0.82)*half(moon) + half3(0.20, 0.22, 0.30)*half(exp(-length(m)*9.0)*0.5);
            float hill = hz-0.03+(fbm(float2(uv.x*aspect*1.3+4.0, 2.0))-0.5)*0.08;
            if (y > hill) {
                c = mix(half3(0.040, 0.050, 0.085), half3(0.070, 0.085, 0.135), half(exp(-(y-hill)*30.0)));
                // The far town: a thin band of small lights along the shore under the hills.
                float shore = 0.598;
                if (abs(y-shore) < 0.009) {
                    float2 tg = float2(p.x/(6.0*k), (y-shore)*size.y/(5.0*k));
                    float th = hash(floor(tg));
                    float town = step(0.80, th)*(1.0-smoothstep(0.0, 0.32, length(fract(tg)-0.5)))*(1.0-smoothstep(0.004, 0.009, abs(y-shore)));
                    c += mix(half3(1.0, 0.74, 0.45), half3(0.75, 0.85, 1.0), half(step(0.95, th)))*half(town*0.75);
                }
            }
            // Viaduct: deck and arches down to the water.
            float deck = 0.612; float water = 0.70;
            float ax = fract(uv.x*aspect/0.16)-0.5;
            float arch = deck+0.012+0.055*(1.0-sqrt(max(0.0, 1.0-4.0*ax*ax*1.15)));
            if (y > deck && y < water) {
                if (y < deck+0.012 || abs(ax) > 0.43 || y < arch) c = half3(0.018, 0.020, 0.032);
                else c = mix(half3(0.060, 0.072, 0.115), half3(0.030, 0.036, 0.060), half(smoothstep(deck, water, y)));
            }
            float body;
            float lit = carriages(uv, aspect, time, body);
            if (body > 0.0) c = half3(0.030, 0.032, 0.045);
            c = mix(c, half3(1.0, 0.80, 0.52), half(lit));
            return c;
        }
        half4 main(float2 p) {
            float2 uv = p/size; float aspect = size.x/size.y; float k = size.x/1080.0;
            float water = 0.70;
            half3 c;
            if (uv.y < water) c = night(p, uv, aspect, k);
            else {
                float d = uv.y-water;
                // Mirror about the waterline, broken by slow horizontal ripples and smeared vertically.
                float band = noise(float2(p.x/(60.0*k), d*size.y/(2.2*k)+time*0.5));
                float ripple = (band-0.5)*(10.0+d*160.0)*k;
                float2 r = float2(p.x+ripple, (water-d*0.85)*size.y);
                half3 m = half3(0.0);
                for (int j = 0; j < 6; j++) {
                    float2 q = r+float2(0.0, (float(j)-2.5)*(2.0+d*60.0)*k);
                    m += night(q, q/size, aspect, k);
                }
                c = m*half((0.5-d*0.8)/6.0);
                c += half3(0.10, 0.12, 0.18)*half(exp(-d*size.y/(1.5*k)));
                c += half3(0.03, 0.04, 0.07)*half(1.0-smoothstep(0.0, 0.3, d));
            }
            c *= half(1.0-0.25*length((uv-0.5)*float2(0.8, 1.0)));
            c += half3((hash(p)-0.5)/255.0);
            return half4(c, 1.0);
        }
    """

    fun source(id: String): String? = when (id) {
        "live:the_quiet_between_tides" -> TIDES
        "live:veil_of_clouds" -> CLOUDS
        "live:behind_the_rose_wall" -> PETALS
        "live:midnight_rain" -> RAIN
        "live:deep_into_space" -> SPACE
        "live:after_the_sunset" -> SUNSET
        "live:the_last_train_home" -> TRAIN
        else -> null
    }

    /** Scenes drawn entirely by their program, with no artwork input. */
    val procedural = setOf("live:deep_into_space", "live:after_the_sunset", "live:the_last_train_home")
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
    val procedural = id in LiveWallpaperShaders.procedural
    val art by produceState(if (procedural) null else LiveArtwork.cached(id, thumbnail), id, thumbnail) {
        if (!procedural && value == null) value = withContext(Dispatchers.IO) { LiveArtwork.load(context, id, thumbnail) }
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
    if (image == null && !procedural) {
        Image(androidx.compose.ui.res.painterResource(wallpaperResource(id)), null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val input = remember(image) {
        val bitmap = image ?: emptyArtwork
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

private val emptyArtwork by lazy { android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888) }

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
