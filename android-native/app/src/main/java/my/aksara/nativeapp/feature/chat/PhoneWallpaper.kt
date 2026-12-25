package my.aksara.nativeapp.feature.chat

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.aksaraAnimationsEnabled

/** A live wallpaper of Aksara on the phone's own home and lock screen: the same painter, on Android's surface. */
@RequiresApi(33)
abstract class PhoneWallpaper(private val id: String) : WallpaperService() {
    override fun onCreateEngine(): Engine = Painted()

    private inner class Painted : Engine(), Choreographer.FrameCallback {
        private val scope: CoroutineScope = MainScope()
        private val scene = CanvasDrawScope()
        private var painter: LivePainter? = null
        private var finger: Offset? = null
        private var last = 0L
        private var running = false

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            scope.launch {
                painter = withContext(Dispatchers.IO) { LivePainter.load(applicationContext, id) }
                last = 0L
                if (isVisible) wake()
            }
        }
        /** No frame is made while something covers the wallpaper or the screen is off. */
        override fun onVisibilityChanged(visible: Boolean) { if (visible) wake() else rest() }
        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) { draw(System.nanoTime()) }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { rest(); super.onSurfaceDestroyed(holder) }
        override fun onTouchEvent(event: MotionEvent) {
            finger = if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) null else Offset(event.x, event.y)
        }
        override fun onDestroy() { rest(); scope.cancel(); super.onDestroy() }
        /** Tells Android how light the picture is, so that the clock and the icons stay readable. */
        override fun onComputeColors(): WallpaperColors? = runCatching {
            BitmapFactory.decodeResource(resources, wallpaperResource(id), BitmapFactory.Options().apply { inSampleSize = 16; inScaled = false })?.let(WallpaperColors::fromBitmap)
        }.getOrNull()

        private fun wake() {
            if (running) return
            // Battery Saver, or a phone without animations: one picture, and nothing after it.
            if (getSystemService(PowerManager::class.java)?.isPowerSaveMode == true || !aksaraAnimationsEnabled()) { draw(System.nanoTime()); return }
            running = true
            Choreographer.getInstance().postFrameCallback(this)
        }
        private fun rest() { running = false; finger = null; Choreographer.getInstance().removeFrameCallback(this) }

        override fun doFrame(now: Long) {
            if (!running) return
            val art = painter
            val due = art != null && now - last >= art.pace
            if (due) { last = now; draw(now) }
            if (due && !art!!.swift) Choreographer.getInstance().postFrameCallbackDelayed(this, LIVE_REST_MILLIS)
            else if (art != null) Choreographer.getInstance().postFrameCallback(this)
            else running = false // Loading; it wakes when the pictures are there.
        }

        private fun draw(now: Long) {
            val art = painter ?: return
            val holder = surfaceHolder
            if (!holder.surface.isValid) return
            // The shaders need the graphics processor. A surface that goes away in between only loses this frame.
            val canvas = runCatching { holder.lockHardwareCanvas() }.getOrNull() ?: return
            try {
                art.paint(canvas, scene, resources.displayMetrics.density, now, finger)
            } finally { runCatching { holder.unlockCanvasAndPost(canvas) } }
        }
    }

    companion object {
        /** Opens Android's own preview, where the person puts it on the home screen, the lock screen or both. False when the phone has none. */
        fun offer(context: Context, id: String): Boolean {
            val service = if (id == "live:rose_in_the_mist") RosePhoneWallpaper::class.java else KittensPhoneWallpaper::class.java
            val exact = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, service))
            return listOf(exact, Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)).any { runCatching { context.startActivity(it) }.isSuccess }
        }
    }
}
/** One frame on an Android canvas, without a Compose window. */
@RequiresApi(33)
internal fun LivePainter.paint(canvas: android.graphics.Canvas, scene: CanvasDrawScope, density: Float, now: Long, finger: Offset?) =
    scene.draw(Density(density), LayoutDirection.Ltr, Canvas(canvas), Size(canvas.width.toFloat(), canvas.height.toFloat())) { paint(now, finger, 0f, 0f) }

@RequiresApi(33) class KittensPhoneWallpaper : PhoneWallpaper("live:a_parliament_of_kittens")
@RequiresApi(33) class RosePhoneWallpaper : PhoneWallpaper("live:rose_in_the_mist")
