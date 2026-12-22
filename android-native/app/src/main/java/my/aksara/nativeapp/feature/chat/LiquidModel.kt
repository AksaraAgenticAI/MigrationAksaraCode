package my.aksara.nativeapp.feature.chat

import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Grid sizes for one quality tier. Cells are square, so the flow is the same in every direction. */
internal class LiquidGrid private constructor(val flowWidth: Int, val flowHeight: Int, val dyeWidth: Int, val dyeHeight: Int, val pressureSteps: Int) {
    companion object {
        private val flowShort = intArrayOf(128, 96, 64)
        private val dyeShort = intArrayOf(360, 256, 176)
        private val steps = intArrayOf(18, 14, 10)
        const val LOWEST = 2

        fun of(width: Int, height: Int, tier: Int): LiquidGrid {
            val t = tier.coerceIn(0, LOWEST)
            fun size(short: Int): Pair<Int, Int> {
                val w = width.coerceAtLeast(1); val h = height.coerceAtLeast(1)
                // A very long shape (split screen) is bounded, so a tier never costs more than about 3:1.
                return if (w <= h) short to (short.toFloat() * h / w).roundToInt().coerceAtMost(short * 3)
                else (short.toFloat() * w / h).roundToInt().coerceAtMost(short * 3) to short
            }
            val flow = size(flowShort[t]); val dye = size(dyeShort[t])
            return LiquidGrid(flow.first, flow.second, dye.first, dye.second, steps[t])
        }
    }
}

/**
 * How much fluid can still be visible. Transport only moves dye and never makes more of it, so the highest coverage
 * obeys the same decay as the shader and gives a certain moment to stop, without reading anything back from the GPU.
 */
internal class LiquidLife {
    var coverage = 0f; private set
    val visible: Boolean get() = coverage > INVISIBLE

    fun stir(amount: Float) { coverage += (1f - coverage) * amount.coerceIn(0f, 1f) }
    fun pass(seconds: Float) { coverage = (coverage * fade(seconds, DYE_DECAY) - loss(seconds)).coerceAtLeast(0f) }
    fun clear() { coverage = 0f }

    companion object {
        const val DYE_DECAY = .5f
        const val FLOW_DECAY = .55f
        private const val DYE_LOSS = .05f
        /** Matches the display shader's cut-off, below one 8-bit step of the finished film. */
        const val INVISIBLE = .003f
        fun fade(seconds: Float, decay: Float) = exp(-seconds * decay)
        fun loss(seconds: Float) = DYE_LOSS * seconds
    }
}

/**
 * Chooses the quality tier from what the GPU achieves: a frame is late when the previous one has not finished by the
 * time the next is due. Quality only goes down, and slowly, so it never oscillates.
 */
internal class LiquidPace(tier: Int = 0) {
    var tier = tier.coerceIn(0, LiquidGrid.LOWEST); private set
    private var frames = 0
    private var late = 0

    /** Returns true when the tier was lowered. */
    fun frame(previousFinished: Boolean): Boolean {
        frames++
        if (!previousFinished) late++
        if (frames < WINDOW) return false
        val slow = late > WINDOW * 2 / 5
        frames = 0; late = 0
        if (!slow || tier >= LiquidGrid.LOWEST) return false
        tier++
        return true
    }
    private companion object { const val WINDOW = 30 }
}

/** One finger's movement during one frame, in layer pixels and pixels per second. */
internal class LiquidStroke {
    var fromX = 0f; var fromY = 0f; var toX = 0f; var toY = 0f
    var speedX = 0f; var speedY = 0f
    var began = false
}

/**
 * Finger positions on their way from the UI thread to the render thread. Movements within one frame merge into one
 * segment, so fast swipes leave no gaps and a 240 Hz touch panel costs no more than a 60 Hz one. Nothing is allocated.
 */
internal class LiquidTouches {
    private val ids = LongArray(FINGERS) { NONE }
    private val x = FloatArray(FINGERS); private val y = FloatArray(FINGERS); private val time = LongArray(FINGERS)
    private val drawnX = FloatArray(FINGERS); private val drawnY = FloatArray(FINGERS); private val drawnTime = LongArray(FINGERS)
    private val began = BooleanArray(FINGERS); private val moved = BooleanArray(FINGERS); private val lifted = BooleanArray(FINGERS)

    @Synchronized fun down(id: Long, px: Float, py: Float, millis: Long): Boolean {
        val i = ids.indexOfFirst { it == NONE }
        if (i < 0) return false
        ids[i] = id; x[i] = px; y[i] = py; time[i] = millis
        drawnX[i] = px; drawnY[i] = py; drawnTime[i] = millis
        began[i] = true; moved[i] = false; lifted[i] = false
        return true
    }
    @Synchronized fun move(id: Long, px: Float, py: Float, millis: Long): Boolean {
        val i = find(id)
        if (i < 0 || (x[i] == px && y[i] == py)) return false
        x[i] = px; y[i] = py; time[i] = millis; moved[i] = true
        return true
    }
    /** The last movement is still drawn; the slot is free afterwards. */
    @Synchronized fun up(id: Long) { val i = find(id); if (i >= 0) { if (began[i] || moved[i]) lifted[i] = true else ids[i] = NONE } }
    @Synchronized fun clear() { ids.fill(NONE); began.fill(false); moved.fill(false); lifted.fill(false) }

    /** Fill [out] with what happened since the last call; returns the number of strokes. */
    @Synchronized fun take(out: Array<LiquidStroke>): Int {
        var n = 0
        for (i in 0 until FINGERS) {
            if (ids[i] == NONE || !(began[i] || moved[i]) || n >= out.size) continue
            val s = out[n++]
            s.fromX = drawnX[i]; s.fromY = drawnY[i]; s.toX = x[i]; s.toY = y[i]; s.began = began[i]
            val seconds = ((time[i] - drawnTime[i]) / 1000f).coerceAtLeast(.004f)
            s.speedX = (x[i] - drawnX[i]) / seconds; s.speedY = (y[i] - drawnY[i]) / seconds
            drawnX[i] = x[i]; drawnY[i] = y[i]; drawnTime[i] = time[i]
            began[i] = false; moved[i] = false
            if (lifted[i]) { ids[i] = NONE; lifted[i] = false }
        }
        return n
    }
    private fun find(id: Long): Int { for (i in 0 until FINGERS) if (ids[i] == id && !lifted[i]) return i; return -1 }

    companion object { const val FINGERS = 2; private const val NONE = Long.MIN_VALUE }
}

/** The colours of the fluid, taken from the wallpaper it moves over. */
internal object LiquidPalette {
    const val WIDTH = 24
    const val HEIGHT = 48

    /**
     * [pixels] is the wallpaper as shown, reduced to [WIDTH] x [HEIGHT] opaque colours. The fluid must be told apart
     * from the very picture its colours come from, so dark and middle tones are stirred up toward foam, and pale ones
     * are stirred with the picture's own water and sky: on The Art of Returning the sea foams and the sand takes sea
     * colour. Nothing is more saturated than muted water, so no wallpaper turns neon.
     */
    fun of(pixels: IntArray): IntArray {
        var ar = 0f; var ag = 0f; var ab = 0f; var weight = 0f; var coolSum = 0f
        for (p in pixels) {
            val r = red(p); val g = green(p); val b = blue(p)
            // Blue-green only: violet has more red than green and counts for nothing.
            val cool = (minOf(g, b) - r).coerceAtLeast(0f)
            val w = cool * cool * 4f + .002f
            ar += r * w; ag += g * w; ab += b * w; weight += w; coolSum += cool
        }
        if (weight <= 0f) return pixels
        ar /= weight; ag /= weight; ab /= weight
        val water = (coolSum / pixels.size * 12f).coerceIn(0f, 1f)
        return IntArray(pixels.size) { i ->
            val p = pixels[i]
            val r = red(p); val g = green(p); val b = blue(p)
            val t = ((grey(r, g, b) - .58f) / .24f).coerceIn(0f, 1f); val pale = t * t * (3f - 2f * t)
            val lean = .22f + (.10f + .55f * pale) * water
            tone(r + (ar - r) * lean, g + (ag - g) * lean, b + (ab - b) * lean, pale, water)
        }
    }

    /** Flat themes have no picture: a neutral film slightly apart from the background, without an accent colour. */
    fun flat(light: Boolean): IntArray = IntArray(WIDTH * HEIGHT) { if (light) 0xFFD2D2D2.toInt() else 0xFF3A3A3A.toInt() }

    private fun tone(r: Float, g: Float, b: Float, pale: Float, water: Float): Int {
        val grey = grey(r, g, b)
        val chroma = maxOf(r, g, b) - minOf(r, g, b)
        // Water over something pale is seen through a thin film; a little more colour keeps it from looking grey.
        val rich = 1f + .5f * pale * water
        val keep = if (chroma * rich > MAX_CHROMA) MAX_CHROMA / chroma else rich
        val lift = .58f * sqrt((1f - grey).coerceIn(0f, 1f)) * (1f - pale * (1f - .5f * water))
        // Pale places without any water in the picture only become a little deeper.
        val deepen = 1f - pale * (.2f - .12f * water)
        fun channel(c: Float): Int { val v = (grey + (c - grey) * keep) * deepen; return ((v + (1f - v) * lift) * 255f).roundToInt().coerceIn(0, 255) }
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }
    private fun grey(r: Float, g: Float, b: Float) = .2126f * r + .7152f * g + .0722f * b
    private const val MAX_CHROMA = .42f
    private fun red(p: Int) = (p shr 16 and 255) / 255f
    private fun green(p: Int) = (p shr 8 and 255) / 255f
    private fun blue(p: Int) = (p and 255) / 255f
}
