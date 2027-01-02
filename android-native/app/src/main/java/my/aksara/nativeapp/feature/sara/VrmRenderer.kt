package my.aksara.nativeapp.feature.sara

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES30 as GL
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * What the camera sees of the figure. [head] is how far below the top of the picture the eyes are; [height] is how much of
 * an ordinary figure fits, in metres, and [aspect] the narrowest picture that needs no more distance.
 */
internal enum class SaraShot(val head: Float, val height: Float, val aspect: Float) { WAIST(.285f, .83f, .75f), BUST(.44f, .47f, .8f), WHOLE(.19f, 2.3f, .6f) }

/** Draws one [VrmModel] into the current OpenGL ES 3 context. Everything belongs to the thread that made it. */
internal class VrmRenderer(private val model: VrmModel) {
    private class Shape(val vertices: Int, val moving: Int, val fresh: FloatBuffer?, val from: FloatArray, val into: FloatArray?)
    private val program: Int
    private val shadow = IntArray(1)
    private val depth = IntArray(1)
    private val shadowSize = 1536
    private var casting = false
    private var wire = false
    private val edgesByPart = HashMap<Int, Int>()
    private val wireOverlay = android.util.Log.isLoggable("SaraWire", android.util.Log.DEBUG)
    private val uvChecker = android.util.Log.isLoggable("SaraUV", android.util.Log.DEBUG)
    private val uniform = HashMap<String, Int>()
    private val shapes: List<Shape>
    private val ranges: List<IntArray>
    private val textures = IntArray(model.textures.size)
    private val boneMaps = IntArray(model.skins.size)
    private val matrices = model.skins.map { FloatArray(it.joints.size * 16) }
    private val upload = model.skins.map { floats(it.joints.size * 16) }
    /** The longest side a picture of this character may have. */
    private val side: Int
    private val white: Int; private val black: Int
    private val order = model.draws.indices.sortedWith(compareBy({ model.materials[model.draws[it].material].order }, { it }))
    private val kept = HashMap<Int, FloatArray>()
    private val buffers = ArrayList<Int>(); private val arrays = ArrayList<Int>()

    init {
        program = link(VrmShaders.VERTEX, VrmShaders.FRAGMENT)
        white = flat(-1); black = flat(0xFF000000.toInt())
        // Colours are stored for the eye and read as light; directions and widths are plain numbers.
        val data = HashSet<Int>(); model.materials.forEach { data += it.normalMap; data += it.outlineMap; data += it.detailMap }
        val drawn = model.draws.map { it.material }.toSet()
        val used = model.materials.filterIndexed { i, _ -> i in drawn }.flatMap { listOf(it.baseMap, it.shadeMap, it.glowMap, it.normalMap, it.matcap, it.outlineMap, it.detailMap) }.toSet()
        side = VrmModel.textureSide(textures.indices.filter { it in used }.mapNotNull { i -> model.image(model.textures[i])?.let(::measured) })
        for (i in textures.indices) if (i in used) textures[i] = texture(model.textures[i], i in data)
        shapes = model.geometries.map(::geometry)
        ranges = model.draws.map { d ->
            val b = make(); GL.glBindVertexArray(0); GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, b)
            GL.glBufferData(GL.GL_ELEMENT_ARRAY_BUFFER, d.indices.size * 4, ByteBuffer.allocateDirect(d.indices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().put(d.indices).position(0), GL.GL_STATIC_DRAW)
            intArrayOf(b, d.indices.size)
        }
        for (i in boneMaps.indices) {
            boneMaps[i] = name(); GL.glBindTexture(GL.GL_TEXTURE_2D, boneMaps[i])
            GL.glTexStorage2D(GL.GL_TEXTURE_2D, 1, GL.GL_RGBA32F, 4, max(1, model.skins[i].joints.size)); sharp()
        }
        val prior = IntArray(1)
        GL.glGetIntegerv(GL.GL_FRAMEBUFFER_BINDING, prior, 0)
        GL.glGenFramebuffers(1, shadow, 0)
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, shadow[0])
        depth[0] = name()
        bind(8, depth[0])
        GL.glTexStorage2D(GL.GL_TEXTURE_2D, 1, GL.GL_DEPTH_COMPONENT24, shadowSize, shadowSize)
        sharp()
        GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER, GL.GL_DEPTH_ATTACHMENT, GL.GL_TEXTURE_2D, depth[0], 0)
        GL.glDrawBuffers(1, intArrayOf(GL.GL_NONE), 0)
        GL.glReadBuffer(GL.GL_NONE)
        val complete = GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER) == GL.GL_FRAMEBUFFER_COMPLETE
        GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, prior[0])
        if (!complete) {
            GL.glDeleteFramebuffers(1, shadow, 0)
            shadow[0] = 0
        }
        check(GL.glGetError() == GL.GL_NO_ERROR) { "OpenGL refused the character" }
    }

    private fun floats(n: Int): FloatBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun make() = IntArray(1).also { GL.glGenBuffers(1, it, 0) }[0].also { buffers += it }
    private fun name() = IntArray(1).also { GL.glGenTextures(1, it, 0) }[0]
    private fun at(name: String) = uniform.getOrPut(name) { GL.glGetUniformLocation(program, name) }
    private fun sharp() { for (p in listOf(GL.GL_TEXTURE_MIN_FILTER, GL.GL_TEXTURE_MAG_FILTER)) GL.glTexParameteri(GL.GL_TEXTURE_2D, p, GL.GL_NEAREST); edges(GL.GL_CLAMP_TO_EDGE) }
    private fun edges(how: Int) { GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_S, how); GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_WRAP_T, how) }
    private fun flat(colour: Int): Int = name().also { GL.glBindTexture(GL.GL_TEXTURE_2D, it); val b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); b.setPixel(0, 0, colour); GLUtils.texImage2D(GL.GL_TEXTURE_2D, 0, b, 0); b.recycle(); sharp() }

    private fun measured(bytes: ByteArray): Pair<Int, Int>? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        return if (size.outWidth <= 0 || size.outHeight <= 0) null else size.outWidth to size.outHeight
    }
    private fun texture(image: Int, data: Boolean): Int {
        val bytes = model.image(image) ?: return 0
        val (width, height) = measured(bytes) ?: return 0
        val sample = VrmModel.sample(width, height, side)
        val picture = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample; inPremultiplied = false; inScaled = false; inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: return 0
        val made = name(); GL.glBindTexture(GL.GL_TEXTURE_2D, made)
        // A bitmap knows its size and hands its pixels over as they are, not multiplied.
        val pixels = ByteBuffer.allocateDirect(picture.byteCount).order(ByteOrder.nativeOrder()); picture.copyPixelsToBuffer(pixels); pixels.position(0)
        GL.glTexImage2D(GL.GL_TEXTURE_2D, 0, if (data) GL.GL_RGBA8 else GL.GL_SRGB8_ALPHA8, picture.width, picture.height, 0, GL.GL_RGBA, GL.GL_UNSIGNED_BYTE, pixels)
        picture.recycle()
        GL.glGenerateMipmap(GL.GL_TEXTURE_2D)
        GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MIN_FILTER, GL.GL_LINEAR_MIPMAP_LINEAR); GL.glTexParameteri(GL.GL_TEXTURE_2D, GL.GL_TEXTURE_MAG_FILTER, GL.GL_LINEAR); edges(GL.GL_REPEAT)
        return made
    }

    private fun geometry(g: VrmGeometry): Shape {
        val array = IntArray(1).also { GL.glGenVertexArrays(1, it, 0) }[0].also { arrays += it }; GL.glBindVertexArray(array)
        // Position and normal together: the only part that changes when the face does.
        val both = FloatArray(g.count * 6); for (i in 0 until g.count) { g.position.copyInto(both, i * 6, i * 3, i * 3 + 3); g.normal.copyInto(both, i * 6 + 3, i * 3, i * 3 + 3) }
        val moving = make(); GL.glBindBuffer(GL.GL_ARRAY_BUFFER, moving)
        val fresh = floats(both.size).put(both).position(0) as FloatBuffer
        GL.glBufferData(GL.GL_ARRAY_BUFFER, both.size * 4, fresh, if (g.moves.isEmpty()) GL.GL_STATIC_DRAW else GL.GL_DYNAMIC_DRAW)
        GL.glEnableVertexAttribArray(0); GL.glVertexAttribPointer(0, 3, GL.GL_FLOAT, false, 24, 0); GL.glEnableVertexAttribArray(1); GL.glVertexAttribPointer(1, 3, GL.GL_FLOAT, false, 24, 12)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, make()); GL.glBufferData(GL.GL_ARRAY_BUFFER, g.uv.size * 4, floats(g.uv.size).put(g.uv).position(0), GL.GL_STATIC_DRAW)
        GL.glEnableVertexAttribArray(2); GL.glVertexAttribPointer(2, 2, GL.GL_FLOAT, false, 0, 0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, make()); GL.glBufferData(GL.GL_ARRAY_BUFFER, g.joints.size * 2, ByteBuffer.allocateDirect(g.joints.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer().put(g.joints).position(0), GL.GL_STATIC_DRAW)
        GL.glEnableVertexAttribArray(3); GL.glVertexAttribIPointer(3, 4, GL.GL_UNSIGNED_SHORT, 0, 0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, make()); GL.glBufferData(GL.GL_ARRAY_BUFFER, g.weights.size * 4, floats(g.weights.size).put(g.weights).position(0), GL.GL_STATIC_DRAW)
        GL.glEnableVertexAttribArray(4); GL.glVertexAttribPointer(4, 4, GL.GL_FLOAT, false, 0, 0)
        GL.glBindVertexArray(0)
        return Shape(array, moving, fresh.takeIf { g.moves.isNotEmpty() }, both, if (g.moves.isEmpty()) null else both.clone())
    }

    /** Only the shapes that are on are added, and only when the face has changed. */
    private fun express(rig: VrmRig) = model.geometries.forEachIndexed { i, g ->
        val s = shapes[i]; val into = s.into ?: return@forEachIndexed; val weights = rig.shapes[g.mesh] ?: return@forEachIndexed
        val lean = rig.lean?.takeIf { g.mesh == rig.faceMesh }; val now = if (lean == null) weights else weights + lean.brows + lean.mouth
        if (kept[i]?.contentEquals(now) == true) return@forEachIndexed
        kept[i] = now.copyOf(); morph(g, weights, s.from, into, lean)
        s.fresh!!.position(0); s.fresh.put(into).position(0)
        GL.glBindBuffer(GL.GL_ARRAY_BUFFER, s.moving); GL.glBufferData(GL.GL_ARRAY_BUFFER, into.size * 4, s.fresh, GL.GL_DYNAMIC_DRAW)
    }

    /** Draws a frame of [width] by [height]. [light] is the colour of the light and [world] tells where it comes from, so she belongs to the wallpaper behind her. */
    fun draw(rig: VrmRig, width: Int, height: Int, aim: SaraCamera, light: FloatArray, world: SaraWorld, fade: Float) {
        express(rig)
        GL.glViewport(0, 0, width, height); GL.glClearColor(0f, 0f, 0f, 0f); GL.glDepthMask(true); GL.glColorMask(true, true, true, true); GL.glClear(GL.GL_COLOR_BUFFER_BIT or GL.GL_DEPTH_BUFFER_BIT)
        GL.glUseProgram(program); GL.glEnable(GL.GL_DEPTH_TEST); GL.glDepthFunc(GL.GL_LEQUAL)
        GL.glUniformMatrix4fv(at("camera"), 1, false, aim.lens, 0); GL.glUniformMatrix4fv(at("view"), 1, false, aim.view, 0)
        GL.glUniform3fv(at("toLight"), 1, world.toLight, 0); GL.glUniform3fv(at("rim"), 1, world.rim, 0); GL.glUniform1f(at("fall"), world.fall)
        // What an eye mirrors stays where the light is while the eye turns under it.
        GL.glUniform2f(at("slide"), (world.toLight[0] + .40f) * .012f - rig.lookLeft * .010f, -(world.toLight[1] - .52f) * .012f + rig.lookUp * .008f); GL.glUniform3fv(at("light"), 1, light, 0); GL.glUniform2f(at("fade"), if (fade <= 0) -2f else 0f, if (fade <= 0) -1f else fade * height)
        for ((unit, name) in listOf("baseMap", "shadeMap", "glowMap", "normalMap", "matcap", "bones", "widthMap", "detailMap").withIndex()) GL.glUniform1i(at(name), unit)
        model.skins.forEachIndexed { i, skin ->
            rig.joints(skin, matrices[i]); val b = upload[i]; b.position(0); b.put(matrices[i]).position(0)
            bind(5, boneMaps[i]); GL.glTexSubImage2D(GL.GL_TEXTURE_2D, 0, 0, 0, 4, skin.joints.size, GL.GL_RGBA, GL.GL_FLOAT, b)
        }
        // Lines come right after the solid parts and before what can be seen through.
        val (solid, clear) = order.partition { model.materials[model.draws[it].material].blend != VrmBlend.BLEND }
        GL.glUniform4fv(at("mien"), 1, rig.mien, 0); GL.glUniform1f(at("puff"), rig.puff); GL.glUniform1f(at("twist"), rig.twist)
        GL.glUniform1i(at("shadowMap"), 8)
        GL.glUniform1i(at("checker"), if (uvChecker) 1 else 0)
        GL.glUniform1i(at("shadows"), if (shadow[0] != 0) 1 else 0)
        bind(8, white)
        if (shadow[0] != 0) {
            val prior = IntArray(1)
            GL.glGetIntegerv(GL.GL_FRAMEBUFFER_BINDING, prior, 0)
            val matrix = FloatArray(16)
            val sun = FloatArray(16)
            val projection = FloatArray(16)
            val scale = rig.scale
            val sign = if (model.first) 1f else -1f
            // The light's own picture takes in her feet when they are seen.
            val y = rig.eyes - (.36f + .46f * aim.wide) * scale; val half = scale * (1f + .2f * aim.wide)
            val l = world.toLight
            android.opengl.Matrix.setLookAtM(sun, 0, sign*l[0]*3f*scale, y+l[1]*3f*scale,
                sign*l[2]*3f*scale, 0f,y,0f, 0f,1f,0f)
            android.opengl.Matrix.orthoM(projection,0,-half,half,-half,half,scale,5f*scale)
            android.opengl.Matrix.multiplyMM(matrix,0,projection,0,sun,0)
            GL.glUniformMatrix4fv(at("lightMatrix"),1,false,matrix,0)
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,shadow[0])
            GL.glViewport(0,0,shadowSize,shadowSize)
            GL.glClear(GL.GL_DEPTH_BUFFER_BIT)
            GL.glUniform1i(at("depthPass"),1)
            casting = true
            solid.forEach { part(it,rig,false) }
            casting = false
            GL.glUniform1i(at("depthPass"),0)
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,prior[0])
            GL.glViewport(0,0,width,height)
            bind(8,depth[0])
        }
        solid.forEach { part(it, rig, false) }; solid.forEach { part(it, rig, true) }; clear.forEach { part(it, rig, false) }
        if (wireOverlay) {
            wire = true
            GL.glUniform1i(at("wire"),1)
            solid.forEach { part(it,rig,false) }
            GL.glUniform1i(at("wire"),0)
            wire = false
        }
        GL.glBindVertexArray(0)
    }
    private fun bind(unit: Int, texture: Int) { GL.glActiveTexture(GL.GL_TEXTURE0 + unit); GL.glBindTexture(GL.GL_TEXTURE_2D, texture) }
    private fun map(index: Int, other: Int) = textures.getOrElse(index) { 0 }.takeIf { it != 0 } ?: other

    private fun part(index: Int, rig: VrmRig, line: Boolean) {
        val d = model.draws[index]; val m = model.materials[d.material]; val g = model.geometries[d.geometry]
        if (line && m.outline <= 0f) return
        if (m.twoSided && !line) GL.glDisable(GL.GL_CULL_FACE) else { GL.glEnable(GL.GL_CULL_FACE); GL.glCullFace(if (line) GL.GL_FRONT else GL.GL_BACK) }
        if (m.blend == VrmBlend.BLEND) { GL.glEnable(GL.GL_BLEND); GL.glBlendFunc(GL.GL_ONE, GL.GL_ONE_MINUS_SRC_ALPHA) } else GL.glDisable(GL.GL_BLEND)
        GL.glDepthMask(casting || (!wire && m.writesDepth))
        bind(0, map(m.baseMap, white)); bind(1, map(m.shadeMap, white)); bind(2, map(m.glowMap, white)); bind(3, map(m.normalMap, black)); bind(4, map(m.matcap, black)); bind(6, map(m.outlineMap, white)); bind(7, map(m.detailMap, black))
        GL.glUniform1i(at("detail"), if (textures.getOrElse(m.detailMap) { 0 } != 0) m.detail!!.ordinal + 1 else 0)
        if (g.skin >= 0) bind(5, boneMaps[g.skin])
        GL.glUniform1i(at("skinned"), if (g.skin >= 0) 1 else 0); GL.glUniformMatrix4fv(at("place"), 1, false, rig.world, g.node * 16)
        GL.glUniform4fv(at("base"), 1, m.base, 0); GL.glUniform3fv(at("shade"), 1, m.shade, 0); GL.glUniform3fv(at("glow"), 1, m.glow, 0)
        GL.glUniform1f(at("bump"), if (textures.getOrElse(m.normalMap) { 0 } != 0) m.normalScale else 0f); GL.glUniform1i(at("shiny"), if (textures.getOrElse(m.matcap) { 0 } != 0) 1 else 0)
        GL.glUniform2f(at("edge"), m.dark, m.light); GL.glUniform1f(at("cutoff"), if (m.blend == VrmBlend.CUTOUT) max(m.cutoff, .004f) else 0f); GL.glUniform1i(at("solid"), if (m.blend == VrmBlend.OPAQUE) 1 else 0)
        GL.glUniform1i(at("line"), if (line) 1 else 0); GL.glUniform1f(at("outline"), if (line) m.outline else 0f); GL.glUniform1i(at("widthChannel"), m.outlineChannel)
        GL.glUniform4f(at("lineColour"), m.outlineColour[0], m.outlineColour[1], m.outlineColour[2], m.outlineLit)
        val eyes = rig.face; if (eyes != null && g.mesh == rig.faceMesh) GL.glUniform4fv(at("face"), 1, eyes, 0) else GL.glUniform4f(at("face"), 0f, 1f, 0f, 0f)
        GL.glUniform1f(at("behind"), if (index in rig.eyeballs) .002f * rig.scale else 0f)
        GL.glBindVertexArray(shapes[d.geometry].vertices)
        if (wire) {
            val buffer = edgesByPart.getOrPut(index) {
                val edges = ByteBuffer.allocateDirect(d.indices.size * 8).order(ByteOrder.nativeOrder()).asIntBuffer()
                for (i in 0 until d.indices.size - 2 step 3) {
                    val a = d.indices[i]; val b = d.indices[i+1]; val c = d.indices[i+2]
                    edges.put(a).put(b).put(b).put(c).put(c).put(a)
                }
                edges.flip()
                make().also {
                    GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER,it)
                    GL.glBufferData(GL.GL_ELEMENT_ARRAY_BUFFER,edges.remaining()*4,edges,GL.GL_STATIC_DRAW)
                }
            }
            GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER,buffer)
            GL.glDrawElements(GL.GL_LINES,d.indices.size / 3 * 6,GL.GL_UNSIGNED_INT,0)
            return
        }
        GL.glBindBuffer(GL.GL_ELEMENT_ARRAY_BUFFER, ranges[index][0]); GL.glDrawElements(GL.GL_TRIANGLES, ranges[index][1], GL.GL_UNSIGNED_INT, 0)
    }

    fun release() {
        GL.glDeleteFramebuffers(1,shadow,0)
        GL.glDeleteTextures(1,depth,0)
        GL.glDeleteProgram(program); val all = (textures.filter { it != 0 } + boneMaps.toList() + white + black).toIntArray(); GL.glDeleteTextures(all.size, all, 0)
        GL.glDeleteBuffers(buffers.size, buffers.toIntArray(), 0); GL.glDeleteVertexArrays(arrays.size, arrays.toIntArray(), 0)
    }
    private fun link(vertex: String, fragment: String): Int {
        fun compile(type: Int, code: String): Int = GL.glCreateShader(type).also { s -> GL.glShaderSource(s, code); GL.glCompileShader(s)
            val ok = IntArray(1); GL.glGetShaderiv(s, GL.GL_COMPILE_STATUS, ok, 0); check(ok[0] != 0) { "Shader: " + GL.glGetShaderInfoLog(s) } }
        val a = compile(GL.GL_VERTEX_SHADER, vertex); val b = compile(GL.GL_FRAGMENT_SHADER, fragment)
        return GL.glCreateProgram().also { p -> GL.glAttachShader(p, a); GL.glAttachShader(p, b); GL.glLinkProgram(p); val ok = IntArray(1); GL.glGetProgramiv(p, GL.GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { "Program: " + GL.glGetProgramInfoLog(p) }; GL.glDeleteShader(a); GL.glDeleteShader(b) }
    }
}

/** Adds the shapes of a face to its vertices: three numbers of place and three of direction each. [lean] makes brows and mouth stronger on one side than on the other. */
internal fun morph(g: VrmGeometry, weights: FloatArray, from: FloatArray, into: FloatArray, lean: VrmLean? = null) {
    from.copyInto(into)
    for (t in g.moves.indices) {
        val w = weights.getOrElse(t) { 0f }; if (w < .0005f) continue
        val move = g.moves[t]; val turn = g.turns[t]; val more = lean?.of(t) ?: 0f
        for (v in 0 until g.count) { val u = if (more == 0f) w else (w * (1 + more * lean!!.side(g.position[v * 3]))).coerceIn(0f, 1f)
            for (k in 0..2) { into[v * 6 + k] += move[v * 3 + k] * u; if (turn != null) into[v * 6 + 3 + k] += turn[v * 3 + k] * u } }
    }
}

/** A long lens straight in front of the figure, whichever way its file faces. */
internal class SaraCamera(val lens: FloatArray, val view: FloatArray, val middle: Float, val high: Float, val wide: Float) {
    /** The shadows on the floor as [SaraStage.floor] tells them: under her hips, and under each foot as long as it is near the floor. */
    fun shades(rig: VrmRig): FloatArray {
        val m = FloatArray(16); Mat.mul(m, 0, lens, 0, view, 0); val out = FloatArray(12); val s = rig.soles; val hip = rig.model.bones.getValue("hips") * 16 + 12
        fun put(i: Int, x: Float, z: Float, size: Float, dark: Float) { val w = m[3] * x + m[11] * z + m[15]; if (w <= 0f) return
            out[i] = .5f + (m[0] * x + m[8] * z + m[12]) / w / 2; out[i + 1] = .5f - (m[1] * x + m[9] * z + m[13]) / w / 2; out[i + 2] = size * rig.scale * lens[0] / w / 2; out[i + 3] = dark * wide }
        val low = 1 - (min(s[2], s[5]) / (.25f * rig.scale)).coerceIn(0f, .5f)
        put(0, (rig.world[hip] * 2 + s[0] + s[3]) / 4, (rig.world[hip + 2] * 2 + s[1] + s[4]) / 4, .52f, .62f * low)
        for (i in 0..1) { val up = (s[i * 3 + 2] / (.10f * rig.scale)).coerceIn(0f, 1f); put(4 + i * 4, s[i * 3], s[i * 3 + 1], .19f + .10f * up, .95f * (1 - up) * (1 - up)) }
        return out
    }
    companion object {
        private const val FOV = 18f
        /** How far below the top of the picture her eyes are when [wide] of the way to the whole of her. */
        fun head(shot: SaraShot, wide: Float, close: Float = 0f) = shot.head + (SaraShot.WHOLE.head - shot.head) * wide + (.40f - shot.head) * close * (1 - wide)
        /** What is left of the height when the camera has come close. */
        private const val CLOSE = .64f
        /** Where her own camera stands now. */
        fun of(rig: VrmRig, aspect: Float, shot: SaraShot, her: SaraActor) = of(rig, aspect, shot, her.wide, her.sway, her.close, her.orbit, her.pan, her.tilt, her.roll, her.lens, her.seen, her.drop, if (her.room) (her.wide / .6f).coerceAtMost(1f) else 0f, her.reach)
        fun head(shot: SaraShot, her: SaraActor) = head(shot, her.wide, her.close) + her.drop
        /** The height of the picture in her metres. A narrow one steps back, so the arms stay in it; further for a dance ([arms]), which needs more room than a talk. */
        private fun high(shot: SaraShot, aspect: Float, arms: Float) = shot.height * max(1f, (shot.aspect + (DANCE.getValue(shot) - shot.aspect) * arms) / aspect)
        /** A little room beside her hands. */
        private const val ARMS = 1.03f
        private val DANCE = mapOf(SaraShot.WAIST to 1.05f, SaraShot.BUST to SaraShot.BUST.aspect, SaraShot.WHOLE to .85f)
        fun of(rig: VrmRig, aspect: Float, shot: SaraShot, wide: Float = 0f, arms: Float = 0f, close: Float = 0f, orbit: Float = 0f, pan: Float = 0f, tilt: Float = 0f, roll: Float = 0f, lens: Float = 1f, seen: Float = 1f, drop: Float = 0f, above: Float = 0f, reach: Float = .95f): SaraCamera {
            // Each moment of the way makes her smaller by the same part.
            val near = high(shot, aspect, arms) * (seen + arms * ((seen + .94f + kotlin.math.sqrt((seen - .94f) * (seen - .94f) + .004f)) / 2 - seen)); val calm = high(SaraShot.WHOLE, aspect, 0f) * seen
            // In a dance as high as the take wants it, or as the room for her hands needs; one goes softly over into the other.
            val want = SaraShot.WHOLE.height * seen; val need = 2 * ARMS * reach / aspect; val dance = (want + need + kotlin.math.sqrt((want - need) * (want - need) + .01f)) / 2
            val high = rig.scale * near * (calm * (dance / calm).pow(arms) / near).pow(wide) * CLOSE.pow(close * (1 - wide))
            // A wider lens stands nearer, so that she stays as large; what is behind and before her changes.
            val angle = FOV * lens; val far = high / 2 / kotlin.math.tan(angle * Math.PI.toFloat() / 360)
            val below = high * (.5f - head(shot, wide, close) - drop)
            // [above]: it stands at least as high as her hips and looks down from there, however much of her it shows.
            val down = max(tilt, above * ((rig.hips - rig.eyes + below) / far).coerceIn(0f, .2f)); val y = rig.eyes - below / cos(down)
            // Round her at the height where it stands: never from below. A file of version 0 faces the other way.
            val round = orbit + if (rig.model.first) 0f else PI.toFloat(); val c = cos(round); val s = sin(round); val view = FloatArray(16)
            // Turned, sunk to the height it looks at, tilted down over her and slanted, and then as far away as it stands.
            val ct = cos(down); val st = sin(down); val cr = cos(roll); val sr = sin(roll); val px = -pan * rig.scale
            val x0 = c; val x2 = s; val y0 = st * s; val y2 = -st * c; val z0 = -ct * s; val z2 = ct * c
            view[0] = cr * x0 - sr * y0; view[4] = -sr * ct; view[8] = cr * x2 - sr * y2; view[12] = cr * px + sr * ct * y
            view[1] = sr * x0 + cr * y0; view[5] = cr * ct; view[9] = sr * x2 + cr * y2; view[13] = sr * px - cr * ct * y
            view[2] = z0; view[6] = st; view[10] = z2; view[14] = -st * y - far; view[15] = 1f
            return SaraCamera(Mat.perspective(angle, aspect, far * .3f, far * 3), view, y, high, wide)
        }
    }
}
