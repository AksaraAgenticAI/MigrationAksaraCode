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
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * What the person chose in Aksara: its theme and its wallpaper. An integrated app runs in a process of its own, so the
 * host reads it again each time one of the app's screens comes to the front. The font is a variable one, or 0 for the system's.
 */
class AksaraLook(
    val theme: Theme,
    val wallpaperKey: String,
    val font: Int,
    val darkGlassInk: Boolean = false,
    val loadWallpaper: () -> Bitmap?,
) {
    enum class Theme { GLASS, LIGHT, DARK }

    companion object {
        private var read: (() -> AksaraLook)? = null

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
            current = source()
        }

        /** True when theme or foreground palette changed; artwork-only changes still refresh the backdrop. */
        @JvmStatic
        fun refresh(): Boolean {
            val next = read?.invoke() ?: return false
            val changed = next.theme != current.theme || next.darkGlassInk != current.darkGlassInk
            if (changed || next.wallpaperKey != current.wallpaperKey) current = next
            return changed
        }

        @JvmStatic
        val isGlass get() = !fixed && current.theme == Theme.GLASS
        @JvmStatic val usesDarkGlassInk get() = isGlass && current.darkGlassInk
    }
}

/** The displayed picture and its bounded compatibility fallback. Modern optical
 * surfaces read the clear picture; only unsupported rendering uses the settled cache. */
object AksaraWallpaper {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var key: String? = null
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
        if (look.theme != AksaraLook.Theme.GLASS || key == look.wallpaperKey) return
        key = look.wallpaperKey
        worker.execute {
            val picture = look.loadWallpaper()
            val soft = picture?.let(::settle)
            main.post {
                if (key == look.wallpaperKey) {
                    clear = picture
                    settled = soft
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
