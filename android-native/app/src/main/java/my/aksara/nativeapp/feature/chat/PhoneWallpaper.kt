package my.aksara.nativeapp.feature.chat

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.MotionEvent
import android.view.SurfaceHolder
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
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
import my.aksara.nativeapp.core.design.aksaraAnimationsWanted
import my.aksara.nativeapp.feature.sara.*

/** A live wallpaper of Aksara on the phone's own home and lock screen: the same painter, on Android's surface. */
@RequiresApi(33)
abstract class PhoneWallpaper(private val id: String, private val figure: Boolean = false) : WallpaperService() {
    override fun onCreateEngine(): Engine = Painted()

    private inner class Painted : Engine(), Choreographer.FrameCallback {
        private val scope: CoroutineScope = MainScope()
        private val scene = CanvasDrawScope()
        private var painter: LivePainter? = null
        private var finger: Offset? = null
        private var last = 0L
        private var running = false
        private var sara: SaraStage? = null
        private val world = SaraWorld.of(this@PhoneWallpaper, id, false) { System.nanoTime() }
        private var chosen: Pair<SaraChoice, Boolean>? = null
        @Volatile private var fingerX = Float.NaN
        @Volatile private var fingerY = Float.NaN

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            if (figure) stand()
            scope.launch {
                painter = withContext(Dispatchers.IO) { LivePainter.load(applicationContext, id) }
                last = 0L
                if (isVisible) wake()
            }
        }
        /** No frame is made while something covers the wallpaper or the screen is off. */
        override fun onVisibilityChanged(visible: Boolean) { if (visible) wake() else rest() }
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            place(width.toFloat(), height.toFloat())
        }
        private fun place(width: Float, height: Float) {
            val at = saraPlace(width, height); sara?.size(at.width.toInt(), at.height.toInt())
            world.x = at.center.x; world.y = at.top + at.height * SaraShot.WAIST.head; world.width = width; world.height = height
        }
        /** The character that is chosen now; the choice is made in the app, which is another process. */
        private fun stand() {
            val now = SaraCharacter.read(this@PhoneWallpaper)
            val moving = aksaraAnimationsWanted(this@PhoneWallpaper)
            if (now to moving == chosen && sara?.failed != true) return
            chosen = now to moving; sara?.close()
            val sound = getSystemService(AudioManager::class.java)
            var asked = 0L; var plays = false
            sara = SaraStage(this@PhoneWallpaper, SaraCharacter.source(this@PhoneWallpaper, now), SaraLook(SaraShot.WAIST, .14f, world, pace = 30_000_000L), moving, { her ->
                // Whether anything plays is all that Android tells here, and all that she needs.
                val t = System.nanoTime(); if (now.music && t - asked > 1_000_000_000L) { asked = t; plays = sound?.isMusicActive == true }
                her.music = plays; her.mood = if (plays) Mood.HAPPY else Mood.CALM
                her.fingerX = fingerX; her.fingerY = fingerY
            }) { if (!running) scope.launch { draw(System.nanoTime()) } }
            surfaceHolder.surfaceFrame.let { f -> if (f.width() > 0) place(f.width().toFloat(), f.height().toFloat()) }
        }
        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) { draw(System.nanoTime()) }
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { rest(); super.onSurfaceDestroyed(holder) }
        override fun onTouchEvent(event: MotionEvent) {
            finger = if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) null else Offset(event.x, event.y)
            val size = surfaceHolder.surfaceFrame
            val at = finger
            fingerX = if (at == null || size.width() == 0) Float.NaN else at.x / size.width() * 2 - 1
            fingerY = if (at == null || size.height() == 0) Float.NaN else 1 - at.y / size.height() * 2
        }
        override fun onDestroy() { rest(); sara?.close(); scope.cancel(); super.onDestroy() }
        /** Tells Android how light the picture is, so that the clock and the icons stay readable. */
        override fun onComputeColors(): WallpaperColors? = runCatching {
            BitmapFactory.decodeResource(resources, wallpaperResource(id), BitmapFactory.Options().apply { inSampleSize = 16; inScaled = false })?.let(WallpaperColors::fromBitmap)
        }.getOrNull()

        private fun wake() {
            if (running) return
            if (figure) stand()
            sara?.resume()
            // Only Remove animations, the person's own choice, keeps it still. Battery Saver does not.
            if (!aksaraAnimationsWanted(this@PhoneWallpaper)) { draw(System.nanoTime()); return }
            running = true
            Choreographer.getInstance().postFrameCallback(this)
        }
        private fun rest() { running = false; finger = null; fingerX = Float.NaN; fingerY = Float.NaN; sara?.pause(); Choreographer.getInstance().removeFrameCallback(this) }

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
                art.paint(canvas, scene, resources.displayMetrics.density, now, finger, sara?.frame)
            } finally { runCatching { holder.unlockCanvasAndPost(canvas) } }
        }
    }

    companion object {
        const val SARA = "sara_in_the_mist"
        private fun serviceFor(id: String) = when (id) {
            "live:rose_in_the_mist" -> RosePhoneWallpaper::class.java
            "live:a_parliament_of_kittens" -> KittensPhoneWallpaper::class.java
            SARA -> SaraPhoneWallpaper::class.java
            else -> null
        }
        fun canOffer(id: String) = serviceFor(id) != null
        /** Opens Android's own preview, where the person puts it on the home screen, the lock screen or both. False when the phone has none. */
        fun offer(context: Context, id: String): Boolean {
            val service = serviceFor(id) ?: return false
            val exact = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(context, service))
            return listOf(exact, Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)).any { runCatching { context.startActivity(it) }.isSuccess }
        }
    }
}
/** One frame on an Android canvas, without a Compose window. */
@RequiresApi(33)
internal fun LivePainter.paint(canvas: android.graphics.Canvas, scene: CanvasDrawScope, density: Float, now: Long, finger: Offset?, sara: Bitmap? = null) =
    scene.draw(Density(density), LayoutDirection.Ltr, Canvas(canvas), Size(canvas.width.toFloat(), canvas.height.toFloat())) {
        paint(now, finger, 0f, 0f) {
            sara?.let { val at = saraPlace(size.width, size.height); drawImage(it.asImageBitmap(), dstOffset = IntOffset(at.left.toInt(), at.top.toInt()), dstSize = IntSize(at.width.toInt(), at.height.toInt()), filterQuality = FilterQuality.Medium) }
        }
    }
/** Where she stands: under the clock and above the dock, in the middle. */
internal fun saraPlace(width: Float, height: Float): Rect { val high = height * .64f; val wide = minOf(width, high * .8f); return Rect(Offset((width - wide) / 2, height * .30f), Size(wide, high)) }

@RequiresApi(33) class KittensPhoneWallpaper : PhoneWallpaper("live:a_parliament_of_kittens")
@RequiresApi(33) class RosePhoneWallpaper : PhoneWallpaper("live:rose_in_the_mist")
/** The chosen character before Rose in the Mist. She sways while music plays. */
@RequiresApi(33) class SaraPhoneWallpaper : PhoneWallpaper("live:rose_in_the_mist", figure = true)
