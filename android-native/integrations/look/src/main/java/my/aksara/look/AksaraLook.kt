/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package my.aksara.look

import android.app.Activity
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlin.math.max

/** Canonical opaque appearance roles. Host and integrated windows consume the
 * same locked warm-cream palette; Glass uses these only for ordinary opaque
 * controls/fallback, never as a replacement for the shared optical renderer. */
object AksaraPalette {
    val lightBackground = Color(0xFFF5F1EB)
    val lightSurface = Color(0xFFFFFCF8)
    val lightSecondarySurface = Color(0xFFE9E2D9)
    val lightSelectedSurface = Color(0xFFD1C6B8)
    val lightPrimary = Color(0xFF211E1B)
    val lightSecondary = Color(0xFF514A43)
    val lightMuted = Color(0xFF554E47)
    val darkBackground = Color.Black
    val darkSecondarySurface = Color(0xFF101010)
    val darkSelectedSurface = Color(0xFF262626)
    val glassBrightFallback = Color(0xFFE8DCC4)
    val glassDarkFallback = Color(0xFF080C17)
}

/**
 * What the person chose in Aksara: its theme and its wallpaper. An integrated app runs in a process of its own, so the
 * host reads it again each time one of the app's screens comes to the front. The font is a variable one, or 0 for the system's.
 */
class AksaraLook(
    val theme: Theme,
    val wallpaperKey: String,
    val font: Int,
    val darkGlassInk: Boolean = false,
    val headingFont: Int = font,
    val wallpaperLuminanceKnown:Boolean = true,
    val textArgb: Int? = null,
    val iconArgb: Int? = null,
    val customTextInk: Boolean = false,
    val customIconInk: Boolean = false,
    val loadWallpaper: () -> Bitmap?,
) {
    enum class Theme { GLASS, LIGHT, DARK }

    companion object {
        private var read: (() -> AksaraLook)? = null
        private var decodedKey:String?=null
        private var decodedDarkInk:Boolean=false

        /** What the person chose in Aksara. */
        @JvmStatic
        var current by mutableStateOf(AksaraLook(Theme.DARK, "", 0) { null })
            private set

        /** The app's own Theme setting is on a fixed theme, so Aksara's is not followed. */
        @JvmStatic
        var fixed by mutableStateOf(false)

        @JvmStatic
        fun start(source: () -> AksaraLook) {
            read = source
            current = resolved(source())
        }

        /** True when theme or foreground palette changed; artwork-only changes still refresh the backdrop. */
        @JvmStatic
        fun refresh(): Boolean {
            val next = read?.invoke()?.let(::resolved) ?: return false
            val changed = next.theme != current.theme || next.darkGlassInk != current.darkGlassInk ||
                next.textArgb != current.textArgb || next.iconArgb != current.iconArgb ||
                next.customTextInk != current.customTextInk || next.customIconInk != current.customIconInk ||
                next.font != current.font || next.headingFont != current.headingFont
            if(changed || next.wallpaperKey!=current.wallpaperKey || next.wallpaperLuminanceKnown!=current.wallpaperLuminanceKnown) current=next
            return changed
        }

        /** The actual artwork is decoded once on the existing IO worker. If the main sampler has
         * not published yet, reconcile its automatic ink immediately; explicit swatches stay exact. */
        internal fun acceptDecodedLuminance(key:String,luminance:Float) {
            if(current.wallpaperKey!=key)return
            decodedKey=key;decodedDarkInk=luminance>=.30f
            val next=resolved(current)
            if(next!==current)current=next
        }
        private fun resolved(look:AksaraLook):AksaraLook {
            if(look.wallpaperLuminanceKnown || look.theme!=Theme.GLASS || decodedKey!=look.wallpaperKey)return look
            if(look.darkGlassInk==decodedDarkInk)return look
            val automatic=if(decodedDarkInk)Color.Black.toArgb() else Color.White.toArgb()
            return AksaraLook(look.theme,look.wallpaperKey,look.font,decodedDarkInk,look.headingFont,false,
                if(look.customTextInk)look.textArgb else automatic,if(look.customIconInk)look.iconArgb else automatic,
                look.customTextInk,look.customIconInk,look.loadWallpaper)
        }

        @JvmStatic
        val isGlass get() = !fixed && current.theme == Theme.GLASS
        @JvmStatic val usesDarkGlassInk get() = isGlass && current.darkGlassInk

        /** Opaque roles sample the same host palette. Media scenes use local
         * contrast; actual Glass surfaces still go through aksaraGlass. */
        private val brightSurface get() = current.theme==Theme.LIGHT ||
            current.theme==Theme.GLASS&&current.darkGlassInk
        val pageColor:Color get() = when(current.theme) {
            Theme.LIGHT -> AksaraPalette.lightBackground
            Theme.DARK -> AksaraPalette.darkBackground
            Theme.GLASS -> if(current.darkGlassInk) AksaraPalette.glassBrightFallback else AksaraPalette.glassDarkFallback
        }
        val surfaceColor:Color get() = if(current.theme==Theme.LIGHT) AksaraPalette.lightSurface else pageColor
        val secondarySurfaceColor:Color get() = if(brightSurface) AksaraPalette.lightSecondarySurface else AksaraPalette.darkSecondarySurface
        val selectedSurfaceColor:Color get() = if(brightSurface) AksaraPalette.lightSelectedSurface else AksaraPalette.darkSelectedSurface

        private val automaticInk get() = when(current.theme) {
            Theme.LIGHT -> AksaraPalette.lightPrimary
            Theme.DARK -> Color.White
            Theme.GLASS -> if(current.darkGlassInk) Color.Black else Color.White
        }
        val textInk: Color get() = current.textArgb?.let { Color(it) } ?: automaticInk
        val iconInk: Color get() = current.iconArgb?.let { Color(it) } ?: automaticInk
        val hasCustomTextInk: Boolean get() = current.customTextInk
        val hasCustomIconInk: Boolean get() = current.customIconInk

        // Android View callers receive these without depending on Compose color boxing.
        @JvmStatic fun textInkArgb(): Int = textInk.toArgb()
        @JvmStatic fun iconInkArgb(): Int = iconInk.toArgb()
        fun textInkFor(surface:Color):Color = contrastingInk(textInk,surface,4.5f)
        fun iconInkFor(surface:Color):Color = contrastingInk(iconInk,surface,3f)

        private fun contrastingInk(selected:Color,surface:Color,minimum:Float):Color {
            fun contrast(a:Color,b:Color):Float {
                val x=a.luminance(); val y=b.luminance()
                return (maxOf(x,y)+.05f)/(minOf(x,y)+.05f)
            }
            if(contrast(selected,surface)>=minimum)return selected
            val target=if(contrast(Color.Black,surface)>=contrast(Color.White,surface))Color.Black else Color.White
            for(step in 1..20) {
                val candidate=lerp(selected,target,step/20f)
                if(contrast(candidate,surface)>=minimum)return candidate
            }
            return target
        }
    }
}

/** Exact same low-frequency sample for the host preference owner and a missing-cache cold artwork decode. */
fun staticWallpaperLuminance(image:Bitmap):Float {
    val values=FloatArray(64)
    for(y in 0 until 8)for(x in 0 until 8) {
        val px=((x+.5f)*image.width/8).toInt().coerceIn(0,image.width-1)
        val py=((y+.5f)*image.height/8).toInt().coerceIn(0,image.height-1)
        values[y*8+x]=Color(image.getPixel(px,py)).luminance()
    }
    values.sort()
    return values[51]
}

/** The displayed picture and its bounded compatibility fallback. Modern optical
 * surfaces read the clear picture; only unsupported rendering uses the settled cache. */
object AksaraWallpaper {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var key: String? = null
    private var generation = 0L
    private var root = WeakReference<View>(null)
    private val position = IntArray(2)

    var clear by mutableStateOf<Bitmap?>(null)
        private set
    var settled by mutableStateOf<Bitmap?>(null)
        private set

    /** The window whose wallpaper glass in dialogs and menus continues. */
    fun attach(activity: Activity) {
        root = WeakReference(activity.window.decorView)
        read()
    }

    /** Reads the wallpaper in the background if another one was chosen. It needs no window yet. */
    fun read() {
        val look = AksaraLook.current
        if (look.theme != AksaraLook.Theme.GLASS) {
            // Flat themes own no wallpaper cache. Invalidate queued decodes too;
            // a later return to the same artwork must be a new request.
            if (key == null && clear == null && settled == null) return
            generation++
            key = null
            clear = null
            settled = null
            root.get()?.let(::redraw)
            return
        }
        if (key == look.wallpaperKey) return
        key = look.wallpaperKey
        val request = ++generation
        worker.execute {
            val picture = look.loadWallpaper()
            val soft = picture?.let(::settle)
            val sampled=if(!look.wallpaperLuminanceKnown)picture?.let { runCatching { staticWallpaperLuminance(it) }.getOrNull() } else null
            main.post {
                if (generation == request && key == look.wallpaperKey && AksaraLook.current.theme == AksaraLook.Theme.GLASS) {
                    clear = picture
                    settled = soft
                    sampled?.let { AksaraLook.acceptDecodedLuminance(look.wallpaperKey,it) }
                    root.get()?.let(::redraw)
                }
            }
        }
    }

    /** A speculative module warm-up can wait for already queued artwork
     * on this same executor. Its callback runs after the queued UI commits;
     * normal window attachment and redraw never wait for it. */
    fun afterPendingArtwork(onReady: () -> Unit) {
        worker.execute { main.post(onReady) }
    }

    private fun redraw(view: View) {
        view.background?.invalidateSelf()
        view.invalidate()
        WindowPicture.redrawAll()
    }

    /** An activity's own decor owns its scene, including its popups and dialogs.
     * The latest attached activity is only a fallback for wrappers with no activity. */
    internal fun windowFor(owner: View): View? {
        var context = owner.context
        while (context is ContextWrapper) {
            if (context is Activity) return context.window.decorView
            val base = context.baseContext
            if (base === context) break
            context = base
        }
        return root.get()
    }

    /** Centre-cropped to the actual owner window, moved to the caller's screen origin. */
    fun place(picture: Bitmap, owner: View, x: Int, y: Int, out: Matrix): Boolean {
        val window = windowFor(owner) ?: return false
        if (window.width == 0 || window.height == 0) return false
        window.getLocationOnScreen(position)
        val scale = max(window.width / picture.width.toFloat(), window.height / picture.height.toFloat())
        out.setScale(scale, scale)
        out.postTranslate(
            position[0] - x + (window.width - picture.width * scale) / 2f,
            position[1] - y + (window.height - picture.height * scale) / 2f
        )
        return true
    }

    /** Small and softened, so that text on glass is calm to read. Drawn at window size this is about 3 dp of blur. */
    internal fun settle(picture: Bitmap): Bitmap {
        var image = picture
        while (image.width > 720) image = Bitmap.createScaledBitmap(image, image.width / 2, max(1, image.height / 2), true)
        val width = 360.coerceAtMost(image.width)
        image = Bitmap.createScaledBitmap(image, width, max(1, width * image.height / image.width), true)
        val height = image.height
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, 0, 0, width, height)
        repeat(2) {
            smooth(pixels, width, height, 1, width)
            smooth(pixels, height, width, width, 1)
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun smooth(pixels: IntArray, length: Int, lines: Int, step: Int, lineStep: Int) {
        val line = IntArray(length)
        for (l in 0 until lines) {
            val start = l * lineStep
            for (i in 0 until length) line[i] = pixels[start + i * step]
            for (i in 0 until length) {
                val before = line[max(0, i - 1)]
                val here = line[i]
                val after = line[minOf(length - 1, i + 1)]
                fun mix(shift: Int) =
                    (((before shr shift) and 255) + 2 * ((here shr shift) and 255) + ((after shr shift) and 255)) shr 2 shl shift
                pixels[start + i * step] = (255 shl 24) or mix(16) or mix(8) or mix(0)
            }
        }
    }
}
