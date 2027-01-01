package my.aksara.nativeapp.feature.sara

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.opengl.EGL14
import android.opengl.EGL15
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import java.util.ArrayDeque

/** How she is shown in one place. [world] is what is behind her; [fade] is the part at the bottom where she dissolves. */
internal class SaraLook(val shot: SaraShot, val fade: Float, val world: SaraWorld, val pace: Long = 15_000_000L)

/**
 * Draws a character on a thread of its own and hands over each frame as a [Bitmap] that never leaves the graphics
 * processor. So the same figure can stand in a Compose screen, behind Liquid Glass, and on the phone's own wallpaper.
 * [cue] is asked on that thread before each frame what happens around her; [onFrame] is called there after it.
 */
internal class SaraStage(context: Context, private val source: SaraSource, private val look: SaraLook, private val moving: Boolean, private val cue: (SaraActor) -> Unit, private val onFrame: () -> Unit) {
    private val app = context.applicationContext
    private val thread = HandlerThread("sara").apply { start() }
    private val handler = Handler(thread.looper)
    /** The newest frame; null until she has been read and drawn. */
    @Volatile var frame: Bitmap? = null; private set
    /** Where she stands in the picture, as parts of it: across, down, how wide the shadow under her is, and how dark (0 to 1). */
    @Volatile var floor = FloatArray(4); private set
    /** She cannot be shown on this phone, or her file cannot be read. */
    @Volatile var failed = false; private set

    // Only the thread of the stage touches what follows.
    private var running = false; private var closed = false; private var last = 0L; private var losses = 0
    private var width = 0; private var height = 0
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var context: EGLContext = EGL14.EGL_NO_CONTEXT; private var config: EGLConfig? = null
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE; private var reader: ImageReader? = null
    private val shown = ArrayDeque<Image>()
    private var rig: VrmRig? = null; private var renderer: VrmRenderer? = null
    private val actor = SaraActor((System.nanoTime() ushr 10).toInt())
    private val tick = Choreographer.FrameCallback(::frame)

    fun size(w: Int, h: Int) = post { val s = minOf(1f, 1800f / maxOf(w, h, 1)); val a = (w * s).toInt(); val b = (h * s).toInt()
        if (a > 0 && b > 0 && (a != width || b != height)) { width = a; height = b; closeSurface(); if (running) wake() } }
    fun resume() = post { if (!running) { running = true; last = 0L; wake() } }
    fun pause() = post { running = false; Choreographer.getInstance().removeFrameCallback(tick) }
    fun close() { handler.post { closed = true; running = false; Choreographer.getInstance().removeFrameCallback(tick); closeAll(); frame = null; thread.quitSafely() } }
    private fun post(work: () -> Unit) { handler.post { if (!closed && !failed) guard(work) } }
    private fun guard(work: () -> Unit) = try { work() } catch (e: Exception) { fail() } catch (e: OutOfMemoryError) { fail() }
    private fun fail() { failed = true; running = false; frame = null; runCatching { closeAll() }; onFrame() }

    private fun wake() { Choreographer.getInstance().removeFrameCallback(tick); Choreographer.getInstance().postFrameCallback(tick) }
    private fun frame(now: Long) {
        if (closed || failed || !running || width == 0) return
        guard {
            if (last == 0L || now - last >= look.pace) draw(now)
            // A person who removed animations sees her standing, as a picture.
            if (moving || frame == null) Choreographer.getInstance().postFrameCallback(tick)
        }
    }
    private fun draw(now: Long) {
        open()
        val seconds = if (last == 0L) 1 / 60f else ((now - last) / 1e9f).coerceIn(.001f, .1f); last = now
        val body = rig!!
        if (moving) cue(actor)
        val world = look.world; world.advance(moving); body.blow(world.gust, world.seconds)
        body.apply(actor.advance(if (moving) seconds else 0f), seconds)
        renderer!!.draw(body, width, height, look.shot, FloatArray(3) { world.light[it] * actor.tint[it] }, world, look.fade + (.02f - look.fade) * actor.wide.coerceIn(0f, 1f).let { if (look.fade <= 0f) 0f else it }, actor.wide, actor.sway)
        val seen = SaraCamera.of(body, width.toFloat() / height, look.shot, actor.wide, actor.sway)
        floor = floatArrayOf(.5f + actor.pose.shift * body.scale / (seen.high * width / height), .5f + seen.middle / seen.high, .5f * body.scale / (seen.high * width / height), actor.wide * (1 - 6 * actor.pose.rise).coerceIn(.4f, 1f))
        // The picture is complete before anybody else reads it.
        GLES30.glFinish()
        if (!EGL14.eglSwapBuffers(display, surface)) {
            check(EGL14.eglGetError() == EGL14.EGL_CONTEXT_LOST && losses++ < 3); closeAll()
        }
    }

    private fun open() {
        if (display == EGL14.EGL_NO_DISPLAY) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(display, v, 0, v, 1))
            config = listOf(4, 2, 0).firstNotNullOf(::config)
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0); check(context != EGL14.EGL_NO_CONTEXT)
        }
        if (surface == EGL14.EGL_NO_SURFACE) {
            val made = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, HELD + 3, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT); reader = made
            made.setOnImageAvailableListener({ if (it === reader) guard { take(it) } }, handler)
            surface = EGL14.eglCreateWindowSurface(display, config, made.surface, intArrayOf(EGL14.EGL_NONE), 0); check(surface != EGL14.EGL_NO_SURFACE)
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
        }
        if (renderer == null) { val model = SaraCharacter.model(app, source); if (rig == null) rig = VrmRig(model); renderer = VrmRenderer(model) }
    }
    private fun config(samples: Int): EGLConfig? {
        val found = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        val wanted = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_DEPTH_SIZE, 24, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RENDERABLE_TYPE, EGL15.EGL_OPENGL_ES3_BIT, EGL14.EGL_SAMPLE_BUFFERS, if (samples > 0) 1 else 0, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE)
        return if (EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, n, 0) && n[0] > 0) found[0] else null
    }
    private fun take(from: ImageReader) {
        val image = from.acquireLatestImage() ?: return
        val bitmap = image.hardwareBuffer?.use { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB)) }
        shown.addLast(image)
        if (bitmap != null) { frame = bitmap; onFrame() }
        // The screen may still be reading the frames before this one.
        while (shown.size > HELD) shown.removeFirst().close()
    }
    private fun closeSurface() {
        if (surface != EGL14.EGL_NO_SURFACE) { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); EGL14.eglDestroySurface(display, surface); surface = EGL14.EGL_NO_SURFACE }
        shown.forEach { it.close() }; shown.clear(); reader?.close(); reader = null; last = 0L
    }
    private fun closeAll() {
        if (surface != EGL14.EGL_NO_SURFACE) renderer?.release()
        renderer = null; closeSurface()
        if (display != EGL14.EGL_NO_DISPLAY) { if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread() }
        context = EGL14.EGL_NO_CONTEXT; display = EGL14.EGL_NO_DISPLAY
    }
    private companion object { const val HELD = 3 }
}
