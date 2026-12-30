package my.aksara.nativeapp.feature.sara

import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import my.aksara.nativeapp.R
import my.aksara.nativeapp.feature.chat.liveSeconds

/**
 * The picture she stands before, as she feels it: its light on her and its wind in her hair. It only reads the clock and
 * the noise of the living wallpaper and works out for her place what the picture shows there. The picture knows nothing of her.
 */
internal class SaraWorld(private val scene: Scene, private val clock: () -> Long = System::nanoTime, private val living: Boolean = false, private val grain: () -> ByteArray? = { null }) {
    enum class Scene { PLAIN, KITTENS, MIST }
    /** The colour of the light: warm by the kittens, rose in the mist, plain on a flat theme. */
    val light: FloatArray = when (scene) { Scene.PLAIN -> floatArrayOf(1f, 1f, 1f); Scene.KITTENS -> floatArrayOf(.97f, .92f, .86f); Scene.MIST -> floatArrayOf(.90f, .80f, .82f) }
    /** Where the light comes from, as the viewer sees it: right, up, towards the viewer. */
    val toLight = floatArrayOf(-.40f, .52f, .755f)
    /** Light from behind that catches the edge of hair and shoulders. */
    val rim = FloatArray(3)
    /** How much darker she is on the side that is turned away from the light; 0 for the even light of a flat theme. */
    val fall = if (scene == Scene.PLAIN) 0f else .34f
    /** The strength of the gust at her place, 0 for still air, and the time that its flutter follows. */
    var gust = 0f; private set
    var seconds = 0.0; private set
    /** Her head on the wallpaper, and the size of the wallpaper, in pixels. */
    @Volatile var x = 0f; @Volatile var y = 0f; @Volatile var width = 0f; @Volatile var height = 0f
    private val noise by lazy { grain() }

    /** Works out this moment. Without [moving] the air is still, because the picture is too. */
    fun advance(moving: Boolean) {
        val t = liveSeconds(clock()); seconds = t; gust = 0f
        if (width <= 0f || height <= 0f) return
        when (scene) {
            Scene.PLAIN -> {}
            Scene.KITTENS -> {
                // The window of the kittens is on their side, and its light wanders up and down over them.
                val scale = max(width / 1064, height / 2370)
                val at = 1185 + (y - height / 2) / scale
                aim(.52f, ((at - KittenLight.height(if(living)t else 0.0)) / 1900).toFloat().coerceIn(-.15f, .55f) + .22f)
            }
            Scene.MIST -> {
                val scale = max(width / 1152, height / 2496) * 1.045f
                val a = (x - width / 2) / scale + 576; val b = (y - height / 2) / scale + 1248
                // The low sun stands above the trees on the left and behind the mist.
                aim(((380 - a) / 1600).coerceIn(-.62f, .3f) - .20f, .52f)
                val bright = (.7 + .3 * sin((if(living)t else 0.0) * .35)).toFloat() * .8f
                rim[0] = bright; rim[1] = bright * .80f; rim[2] = bright * .74f
                if (moving && living) noise?.let { gust = MistWind.gust(it, a, b, t) }
            }
        }
    }
    private fun aim(right: Float, up: Float) { val n = sqrt(right * right + up * up + .755f * .755f); toLight[0] = right / n; toLight[1] = up / n; toLight[2] = .755f / n }

    companion object {
        /** [clock] is the time of the wallpaper behind her: the one inside Aksara, or the phone's own. */
        fun of(context: Context, wallpaper: String, flat: Boolean, clock: () -> Long = System::nanoTime, living: Boolean = false): SaraWorld {
            val app = context.applicationContext
            val scene = when { flat -> Scene.PLAIN; "rose" in wallpaper -> Scene.MIST; else -> Scene.KITTENS }
            // Below Android 13 the wallpaper is a still picture.
            return SaraWorld(scene, clock, living = living) { if (!living || Build.VERSION.SDK_INT < 33) null else MistWind.read(app) }
        }
    }
}

/** The height of the window's light on the kittens, in artwork pixels; KittenScene in LiveScenes.kt draws it there. */
internal object KittenLight { fun height(t: Double) = 1100 + 800 * sin(t * .16) }

/** The gusts that bend the trees of Rose in the Mist; MistScene and its shader in LiveScenes.kt draw them. */
internal object MistWind {
    private const val SIDE = 256
    /** The first channel of the noise that the shader reads. */
    fun read(context: Context): ByteArray? = runCatching {
        val picture = BitmapFactory.decodeResource(context.resources, R.drawable.live_grain, BitmapFactory.Options().apply { inScaled = false })
        check(picture.width == SIDE && picture.height == SIDE)
        val pixels = IntArray(SIDE * SIDE); picture.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE); picture.recycle()
        ByteArray(pixels.size) { (pixels[it] shr 16).toByte() }
    }.getOrNull()
    /** As in the shader: gusts cross from the left. From .1 for a breath of air to 1.6. */
    fun gust(noise: ByteArray, a: Float, b: Float, t: Double): Float {
        val n = at(noise, a * .0016 - t * .42, b * .0009 + t * .05)
        return n * n * 1.5f + .10f
    }
    /** One cell is eight pixels and the picture has no seam. */
    private fun at(noise: ByteArray, x: Double, y: Double): Float {
        val u = x * 8 - .5; val v = y * 8 - .5; val left = floor(u); val top = floor(v)
        val i = (left.toLong() and 255).toInt(); val j = (top.toLong() and 255).toInt()
        fun pixel(c: Int, r: Int) = (noise[(r and 255) * SIDE + (c and 255)].toInt() and 255) / 255f
        val s = (u - left).toFloat(); val r = (v - top).toFloat()
        return (pixel(i, j) * (1 - s) + pixel(i + 1, j) * s) * (1 - r) + (pixel(i, j + 1) * (1 - s) + pixel(i + 1, j + 1) * s) * r
    }
}
