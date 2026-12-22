package my.aksara.nativeapp.feature.chat

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.Choreographer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.hypot

/**
 * Runs the fluid on its own thread with its own OpenGL ES 3.0 context, so neither shader compilation nor simulation
 * ever takes time from the UI thread. It draws a transparent, premultiplied film into a TextureView surface.
 *
 * Work exists only between a touch and the moment the last dye is gone: after that no frame callback is posted, the
 * surface holds one empty frame, and [onQuiet] tells the owner to hide it (with the last [wake] it had seen, so a touch
 * that arrives meanwhile is never hidden). Every failure (no half-float targets, a lost
 * context, a surface that disappears) ends in [onLost] with the GPU objects released; the wallpaper is never involved.
 */
internal class LiquidRenderer(private val touches: LiquidTouches, tier: Int, private val onQuiet: (request: Int) -> Unit,
                              private val onLost: (supported: Boolean) -> Unit) {
    private val thread = HandlerThread("aksara-liquid", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val pace = LiquidPace(tier)
    private val life = LiquidLife()
    private val strokes = Array(LiquidTouches.FINGERS) { LiquidStroke() }
    /** The tier this device settled on; the next renderer starts there. */
    @Volatile var tier = pace.tier; private set
    @Volatile var framesDrawn = 0L; private set

    // Everything below belongs to the render thread.
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var texture: SurfaceTexture? = null
    private var width = 0; private var height = 0
    private var layerWidth = 0f; private var layerHeight = 0f
    private var gpu: Gpu? = null
    private var palette: IntArray? = null
    private var paletteDirty = true
    private var gpuWidth = 0; private var gpuHeight = 0
    private var unsupported = false
    private var request = 0
    private var pendingTouch = false
    private var running = false
    private var dead = false
    private var lastFrame = 0L
    private var fence = 0L
    private var swirlSide = 1f
    private var choreographer: Choreographer? = null
    private val frame = Choreographer.FrameCallback(::onFrame)

    fun attach(target: SurfaceTexture, layerWidth: Int, layerHeight: Int) = handler.post {
        if (dead) { target.release(); return@post }
        texture = target
        resizeNow(layerWidth, layerHeight)
        if (open(target)) begin() else fail()
    }.let { posted -> if (!posted) target.release() }

    fun resize(layerWidth: Int, layerHeight: Int) {
        handler.post {
            if (dead) return@post
            resizeNow(layerWidth, layerHeight)
            if (surface != EGL14.EGL_NO_SURFACE && !prepare()) fail()
        }
    }

    private fun resizeNow(w: Int, h: Int) {
        layerWidth = w.coerceAtLeast(1).toFloat(); layerHeight = h.coerceAtLeast(1).toFloat()
        // The film has no hard edges, so half resolution is indistinguishable and fills a quarter of the pixels.
        width = (w / 2).coerceAtLeast(1); height = (h / 2).coerceAtLeast(1)
        texture?.setDefaultBufferSize(width, height)
    }

    /** The view gives its surface back. It is released here, after EGL has let go of it. */
    fun detach(target: SurfaceTexture) {
        val posted = handler.post {
            stop()
            if (texture === target) { closeSurface(); texture = null }
            target.release()
        }
        if (!posted) target.release()
    }

    /** Nothing is drawn before the first colours arrive; touches wait for them. */
    fun colours(pixels: IntArray) { handler.post { palette = pixels; paletteDirty = true; if (!dead) begin() } }

    /** Something was added to [touches]; [number] counts these requests. */
    fun wake(number: Int) { handler.post { request = number; pendingTouch = true; if (!dead) begin() } }

    /** End the effect now and leave an empty surface. */
    fun cancel() { handler.post { if (!dead) finish() } }

    fun release() {
        handler.post { dead = true; stop(); closeAll() }
        thread.quitSafely()
    }

    private fun begin() {
        if (running || !pendingTouch || palette == null || surface == EGL14.EGL_NO_SURFACE) return
        running = true; lastFrame = 0L
        val c = choreographer ?: Choreographer.getInstance().also { choreographer = it }
        c.postFrameCallback(frame)
    }

    private fun stop() { running = false; choreographer?.removeFrameCallback(frame) }

    private fun onFrame(now: Long) {
        if (!running || dead) return
        // Up to 90 frames a second are drawn as they come; a 120 Hz display gets an even 60.
        if (lastFrame != 0L && now - lastFrame < MIN_FRAME_NANOS) { choreographer?.postFrameCallback(frame); return }
        val g = gpu ?: return
        if (fence != 0L) {
            val state = GLES30.glClientWaitSync(fence, 0, 0L)
            GLES30.glDeleteSync(fence); fence = 0L
            if (pace.frame(state == GLES30.GL_ALREADY_SIGNALED || state == GLES30.GL_CONDITION_SATISFIED)) {
                tier = pace.tier; g.pressureSteps = LiquidGrid.of(width, height, tier).pressureSteps
            }
        }
        val dt = if (lastFrame == 0L) 1f / 60f else ((now - lastFrame) / 1e9f).coerceIn(.001f, 1f / 30f)
        lastFrame = now
        if (paletteDirty) { palette?.let(g::upload); paletteDirty = false }
        pendingTouch = false
        val count = touches.take(strokes)
        for (i in 0 until count) stir(g, strokes[i], dt)
        life.pass(dt)
        if (!life.visible) { finish(); return }
        g.advance(dt)
        g.draw(width, height)
        // Before the swap, which submits it together with the frame it measures.
        fence = GLES30.glFenceSync(GLES30.GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        if (!show()) return
        choreographer?.postFrameCallback(frame)
    }

    private fun stir(g: Gpu, s: LiquidStroke, dt: Float) {
        // Pixels to uv (origin bottom left) and to layer heights per second.
        val fx = s.fromX / layerWidth; val fy = 1f - s.fromY / layerHeight
        val tx = s.toX / layerWidth; val ty = 1f - s.toY / layerHeight
        val sx = (s.speedX / layerHeight).coerceIn(-MAX_FLOW, MAX_FLOW); val sy = (-s.speedY / layerHeight).coerceIn(-MAX_FLOW, MAX_FLOW)
        val pace = (hypot(sx, sy) / FULL_SPEED).coerceIn(0f, 1f)
        val radius = RADIUS * (if (layerWidth < layerHeight) layerWidth / layerHeight else 1f)
        val time = (dt * 60f).coerceIn(.2f, 2f)
        if (s.began) swirlSide = -swirlSide
        // A still finger only turns the water a little; a moving one carries it along.
        g.drag(fx, fy, tx, ty, radius, sx, sy, if (s.speedX == 0f && s.speedY == 0f) 0f else HOLD, if (s.began) swirlSide * TOUCH_SWIRL else 0f)
        val amount = (if (s.began) .5f else (.10f + .26f * pace) * time).coerceAtMost(.6f)
        g.stain(fx, fy, tx, ty, radius * 1.05f, amount)
        life.stir(amount)
    }

    /** The water is still: leave one empty frame, clear the grids, stop. A finger that is still down may stir again. */
    private fun finish() {
        stop(); life.clear(); pendingTouch = false
        val g = gpu
        if (g != null && surface != EGL14.EGL_NO_SURFACE) {
            g.clear()
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glClearColor(0f, 0f, 0f, 0f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            if (!show()) return
        }
        val seen = request
        main.post { onQuiet(seen) }
    }

    private fun show(): Boolean {
        val shown = EGL14.eglSwapBuffers(display, surface)
        val glOk = GLES30.glGetError() == GLES30.GL_NO_ERROR
        if (shown && glOk) { framesDrawn++; return true }
        // The context or surface is gone (GPU reset, view removed). A later touch builds a new one.
        Log.w(TAG, "Fluid surface lost: egl=0x${Integer.toHexString(EGL14.eglGetError())} gl=$glOk")
        fail()
        return false
    }

    private fun fail() {
        stop(); life.clear(); touches.clear()
        closeAll(); dead = true
        val supported = !unsupported
        main.post { onLost(supported) }
    }

    private fun open(target: SurfaceTexture): Boolean {
        if (context == EGL14.EGL_NO_CONTEXT) {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            val version = IntArray(2)
            if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) return false
        }
        val config = config() ?: return false
        if (context == EGL14.EGL_NO_CONTEXT) {
            context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
            if (context == EGL14.EGL_NO_CONTEXT) return false
        }
        closeSurface()
        surface = runCatching { EGL14.eglCreateWindowSurface(display, config, target, intArrayOf(EGL14.EGL_NONE), 0) }.getOrNull() ?: EGL14.EGL_NO_SURFACE
        if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) return false
        // The frame callback already follows the display; the swap must not wait for it a second time.
        EGL14.eglSwapInterval(display, 0)
        return prepare()
    }

    private fun prepare(): Boolean {
        gpu?.let {
            if (gpuWidth == width && gpuHeight == height) return true
            // A new shape means a new grid; the old movement does not belong to it.
            it.release(); gpu = null; life.clear()
        }
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        if (!extensions.contains("GL_EXT_color_buffer_half_float") && !extensions.contains("GL_EXT_color_buffer_float")) { unsupported = true; return false }
        gpu = runCatching { Gpu(LiquidGrid.of(width, height, pace.tier)) }
            .onFailure { Log.w(TAG, "Fluid is not supported on this GPU", it) }.getOrNull()
        paletteDirty = true; gpuWidth = width; gpuHeight = height
        if (gpu == null) unsupported = true
        return gpu != null
    }

    private fun config(): EGLConfig? {
        val wanted = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_NONE)
        val found = arrayOfNulls<EGLConfig>(1); val count = IntArray(1)
        return if (EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) found[0] else null
    }

    private fun closeSurface() {
        if (surface == EGL14.EGL_NO_SURFACE) return
        if (fence != 0L) { GLES30.glDeleteSync(fence); fence = 0L }
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface); surface = EGL14.EGL_NO_SURFACE
    }

    private fun closeAll() {
        if (surface != EGL14.EGL_NO_SURFACE) gpu?.release()
        gpu = null
        closeSurface()
        // Destroying the context also frees whatever it still owned when there was no surface to make it current.
        if (context != EGL14.EGL_NO_CONTEXT) { EGL14.eglDestroyContext(display, context); context = EGL14.EGL_NO_CONTEXT }
        EGL14.eglReleaseThread()
        texture = null
    }

    /** A half-float texture that can be drawn into. */
    private class Field(val width: Int, val height: Int, internal: Int, format: Int, filter: Int) {
        val texture: Int; val target: Int
        init {
            val id = IntArray(1)
            GLES30.glGenTextures(1, id, 0); texture = id[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, internal, width, height, 0, format, GLES30.GL_HALF_FLOAT, null)
            GLES30.glGenFramebuffers(1, id, 0); target = id[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0)
            check(GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE) { "half-float target" }
            clear()
        }
        fun clear() {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target)
            GLES30.glClearColor(0f, 0f, 0f, 0f); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        }
        fun release() { GLES30.glDeleteTextures(1, intArrayOf(texture), 0); GLES30.glDeleteFramebuffers(1, intArrayOf(target), 0) }
    }

    /** Two fields that swap: one is read while the other is written. */
    private class Pair2(width: Int, height: Int, internal: Int, format: Int, filter: Int) {
        var read = Field(width, height, internal, format, filter); private set
        var write = Field(width, height, internal, format, filter); private set
        fun swap() { val r = read; read = write; write = r }
        fun clear() { read.clear(); write.clear() }
        fun release() { read.release(); write.release() }
    }

    private class Program(fragment: String, vararg names: String) {
        val id: Int = GLES30.glCreateProgram()
        private val places: IntArray
        init {
            val v = compile(GLES30.GL_VERTEX_SHADER, LiquidShaders.VERTEX); val f = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
            GLES30.glAttachShader(id, v); GLES30.glAttachShader(id, f); GLES30.glLinkProgram(id)
            GLES30.glDeleteShader(v); GLES30.glDeleteShader(f)
            val ok = IntArray(1); GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, ok, 0)
            check(ok[0] == GLES30.GL_TRUE) { "link: " + GLES30.glGetProgramInfoLog(id) }
            places = IntArray(names.size) { GLES30.glGetUniformLocation(id, names[it]) }
        }
        /** Uniform location by its position in the constructor. */
        operator fun get(index: Int) = places[index]
        private fun compile(type: Int, source: String): Int {
            val s = GLES30.glCreateShader(type)
            GLES30.glShaderSource(s, source); GLES30.glCompileShader(s)
            val ok = IntArray(1); GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] == GLES30.GL_TRUE) { "compile: " + GLES30.glGetShaderInfoLog(s) }
            return s
        }
    }

    /** All GPU objects for one grid. */
    private class Gpu(grid: LiquidGrid) {
        var pressureSteps = grid.pressureSteps
        private val flow = Pair2(grid.flowWidth, grid.flowHeight, GLES30.GL_RG16F, GLES30.GL_RG, GLES30.GL_LINEAR)
        private val pressure = Pair2(grid.flowWidth, grid.flowHeight, GLES30.GL_R16F, GLES30.GL_RED, GLES30.GL_NEAREST)
        private val curl = Field(grid.flowWidth, grid.flowHeight, GLES30.GL_R16F, GLES30.GL_RED, GLES30.GL_NEAREST)
        private val divergence = Field(grid.flowWidth, grid.flowHeight, GLES30.GL_R16F, GLES30.GL_RED, GLES30.GL_NEAREST)
        private val dye = Pair2(grid.dyeWidth, grid.dyeHeight, GLES30.GL_RGBA16F, GLES30.GL_RGBA, GLES30.GL_LINEAR)
        private val aspect = grid.flowWidth.toFloat() / grid.flowHeight
        private val paletteTexture: Int
        private val paletteBytes = ByteBuffer.allocateDirect(LiquidPalette.WIDTH * LiquidPalette.HEIGHT * 4).order(ByteOrder.nativeOrder())

        private val dragP = Program(LiquidShaders.DRAG, "velocity", "from", "to", "radius", "aspect", "speed", "hold", "swirl")
        private val dyeP = Program(LiquidShaders.DYE, "dye", "from", "to", "radius", "aspect", "palette", "amount")
        private val curlP = Program(LiquidShaders.CURL, "velocity", "texel")
        private val vortexP = Program(LiquidShaders.VORTICITY, "velocity", "texel", "curl", "strength", "dt")
        private val divergeP = Program(LiquidShaders.DIVERGENCE, "velocity", "texel")
        private val pressureP = Program(LiquidShaders.PRESSURE, "pressure", "texel", "divergence", "keep")
        private val projectP = Program(LiquidShaders.PROJECT, "pressure", "texel", "velocity")
        private val advectP = Program(LiquidShaders.ADVECT, "velocity", "source", "aspect", "dt", "fade", "loss")
        private val displayP = Program(LiquidShaders.DISPLAY, "dye", "texel", "opacity")

        init {
            val id = IntArray(1); GLES30.glGenTextures(1, id, 0); paletteTexture = id[0]
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, paletteTexture)
            for (p in intArrayOf(GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_LINEAR)
            for (p in intArrayOf(GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T)) GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, p, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            check(GLES30.glGetError() == GLES30.GL_NO_ERROR) { "fluid setup" }
        }

        fun upload(pixels: IntArray) {
            paletteBytes.clear()
            for (p in pixels) paletteBytes.put((p shr 16).toByte()).put((p shr 8).toByte()).put(p.toByte()).put(-1)
            paletteBytes.flip()
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, paletteTexture)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, LiquidPalette.WIDTH, LiquidPalette.HEIGHT, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, paletteBytes)
        }

        private fun use(p: Program) { GLES30.glUseProgram(p.id) }
        private fun sample(place: Int, unit: Int, texture: Int) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit); GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture); GLES30.glUniform1i(place, unit)
        }
        private fun into(f: Field) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f.target); GLES30.glViewport(0, 0, f.width, f.height)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
        private fun texel(place: Int, f: Field) = GLES30.glUniform2f(place, 1f / f.width, 1f / f.height)

        fun drag(fx: Float, fy: Float, tx: Float, ty: Float, radius: Float, sx: Float, sy: Float, hold: Float, swirl: Float) {
            use(dragP); sample(dragP[0], 0, flow.read.texture)
            GLES30.glUniform2f(dragP[1], fx, fy); GLES30.glUniform2f(dragP[2], tx, ty)
            GLES30.glUniform1f(dragP[3], radius); GLES30.glUniform1f(dragP[4], aspect)
            GLES30.glUniform2f(dragP[5], sx, sy); GLES30.glUniform1f(dragP[6], hold); GLES30.glUniform1f(dragP[7], swirl)
            into(flow.write); flow.swap()
        }

        fun stain(fx: Float, fy: Float, tx: Float, ty: Float, radius: Float, amount: Float) {
            use(dyeP); sample(dyeP[0], 0, dye.read.texture); sample(dyeP[5], 1, paletteTexture)
            GLES30.glUniform2f(dyeP[1], fx, fy); GLES30.glUniform2f(dyeP[2], tx, ty)
            GLES30.glUniform1f(dyeP[3], radius); GLES30.glUniform1f(dyeP[4], aspect); GLES30.glUniform1f(dyeP[6], amount)
            into(dye.write); dye.swap()
        }

        fun advance(dt: Float) {
            use(curlP); sample(curlP[0], 0, flow.read.texture); texel(curlP[1], curl); into(curl)

            use(vortexP); sample(vortexP[0], 0, flow.read.texture); texel(vortexP[1], curl); sample(vortexP[2], 1, curl.texture)
            GLES30.glUniform1f(vortexP[3], VORTICITY); GLES30.glUniform1f(vortexP[4], dt)
            into(flow.write); flow.swap()

            use(divergeP); sample(divergeP[0], 0, flow.read.texture); texel(divergeP[1], divergence); into(divergence)

            use(pressureP); sample(pressureP[2], 1, divergence.texture); texel(pressureP[1], divergence)
            for (i in 0 until pressureSteps) {
                // The last frame's pressure is a good first guess; it is weakened once so errors cannot build up.
                GLES30.glUniform1f(pressureP[3], if (i == 0) PRESSURE_MEMORY else 1f)
                sample(pressureP[0], 0, pressure.read.texture); into(pressure.write); pressure.swap()
            }

            use(projectP); sample(projectP[0], 0, pressure.read.texture); texel(projectP[1], divergence); sample(projectP[2], 1, flow.read.texture)
            into(flow.write); flow.swap()

            use(advectP); GLES30.glUniform1f(advectP[2], aspect); GLES30.glUniform1f(advectP[3], dt)
            sample(advectP[0], 0, flow.read.texture); sample(advectP[1], 1, flow.read.texture)
            GLES30.glUniform1f(advectP[4], LiquidLife.fade(dt, LiquidLife.FLOW_DECAY)); GLES30.glUniform1f(advectP[5], 0f)
            into(flow.write); flow.swap()
            sample(advectP[0], 0, flow.read.texture); sample(advectP[1], 1, dye.read.texture)
            GLES30.glUniform1f(advectP[4], LiquidLife.fade(dt, LiquidLife.DYE_DECAY)); GLES30.glUniform1f(advectP[5], LiquidLife.loss(dt))
            into(dye.write); dye.swap()
        }

        fun draw(width: Int, height: Int) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0); GLES30.glViewport(0, 0, width, height)
            use(displayP); sample(displayP[0], 0, dye.read.texture); texel(displayP[1], dye.read); GLES30.glUniform1f(displayP[2], OPACITY)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }

        fun clear() { flow.clear(); pressure.clear(); dye.clear() }

        fun release() {
            flow.release(); pressure.release(); curl.release(); divergence.release(); dye.release()
            GLES30.glDeleteTextures(1, intArrayOf(paletteTexture), 0)
            for (p in arrayOf(dragP, dyeP, curlP, vortexP, divergeP, pressureP, projectP, advectP, displayP)) GLES30.glDeleteProgram(p.id)
        }
    }

    private companion object {
        const val TAG = "AksaraLiquid"
        const val MIN_FRAME_NANOS = 10_500_000L
        /** Finger influence as a share of the layer's shorter side. */
        const val RADIUS = .07f
        /** Share of the finger speed the water under it takes on each frame; more would carry the dye away as one blob. */
        const val HOLD = .42f
        const val MAX_FLOW = 2.4f
        const val FULL_SPEED = .9f
        const val TOUCH_SWIRL = .22f
        const val VORTICITY = 14f
        const val PRESSURE_MEMORY = .8f
        const val OPACITY = .52f
    }
}
