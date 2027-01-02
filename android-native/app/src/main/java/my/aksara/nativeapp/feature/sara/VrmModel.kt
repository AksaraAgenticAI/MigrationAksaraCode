package my.aksara.nativeapp.feature.sara

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.pow

/** Why a file cannot be a character, in words for the person who chose it. */
internal class VrmRefused(val english: String, val malay: String) : Exception(english)

/** Vertices that several draws share. [joints] and [weights] hold four numbers a vertex; [moves] and [turns] hold the shapes of the face. */
internal class VrmGeometry(val position: FloatArray, val normal: FloatArray, val uv: FloatArray, val joints: ShortArray, val weights: FloatArray,
    val skin: Int, val node: Int, val mesh: Int, val moves: List<FloatArray>, val turns: List<FloatArray?>) { val count get() = position.size / 3 }
internal class VrmDraw(val geometry: Int, val material: Int, val indices: IntArray)
internal class VrmSkin(val joints: IntArray, val inverse: FloatArray)
internal enum class VrmBlend { OPAQUE, CUTOUT, BLEND }
/** What a map of Aksara's own tells about a surface. Only the packaged character has such maps; [key] names them in her file. */
internal enum class VrmDetail(val key: String) { EYE("_AksaraEye"), CLOTH("_AksaraCloth") }

/** What the toon shader needs, the same for both versions of VRM. Colours are linear. The surface is lit between [dark] and [light]. */
internal class VrmMaterial(val base: FloatArray, val shade: FloatArray, val glow: FloatArray, val baseMap: Int, val shadeMap: Int, val glowMap: Int,
    val normalMap: Int, val normalScale: Float, val matcap: Int, val dark: Float, val light: Float, val blend: VrmBlend, val cutoff: Float,
    val twoSided: Boolean, val writesDepth: Boolean, val order: Int, val outline: Float, val outlineMap: Int, val outlineChannel: Int, val outlineColour: FloatArray, val outlineLit: Float,
    val detail: VrmDetail? = null, val detailMap: Int = -1)

internal class VrmShape(val mesh: Int, val target: Int, val weight: Float)
internal class VrmExpression(val shapes: List<VrmShape>, val coversBlink: Boolean, val coversMouth: Boolean)
internal class VrmCollider(val node: Int, val from: FloatArray, val to: FloatArray?, val radius: Float)
internal class VrmJoint(val node: Int, val child: Int, val stiffness: Float, val gravity: FloatArray, val drag: Float, val radius: Float)
/** Joints from the root to the tip, and what they may not pass through. [airy] is hair and cloth, which a wind moves; the body is not. */
internal class VrmSpringChain(val joints: List<VrmJoint>, val colliders: List<VrmCollider>, val airy: Boolean = true)
/** How far the eyes turn, in degrees: to the nose, to the ear, down, up. */
internal class VrmGaze(val bones: Boolean, val inner: Float, val outer: Float, val down: Float, val up: Float)

/**
 * A VRM character, version 0 or 1, read from a file: only what is drawn or moved. It holds no Android object, so it is
 * read and checked the same way in a test. Nothing in the file is executed and no address in it is opened.
 */
internal class VrmModel private constructor(val title: String, val author: String, val first: Boolean, val parent: IntArray, val order: IntArray,
    val place: FloatArray, val turn: FloatArray, val size: FloatArray, val geometries: List<VrmGeometry>, val draws: List<VrmDraw>, val skins: List<VrmSkin>,
    val materials: List<VrmMaterial>, private val pictures: List<ByteBuffer?>, val textures: IntArray, val bones: Map<String, Int>,
    val expressions: Map<String, VrmExpression>, val gaze: VrmGaze, val springs: List<VrmSpringChain>) {
    val nodes get() = parent.size
    /** Whether brows, eyes and mouth can be moved apart, under names such as BRW_Joy. */
    val fine = FINE.all { it in expressions }
    val images get() = pictures.size
    /** The bytes of a picture as they are in the file: PNG, JPEG or WebP. */
    fun image(index: Int): ByteArray? = pictures.getOrNull(index)?.duplicate()?.let { b -> ByteArray(b.remaining()).also(b::get) }

    companion object {
        const val MAX_BYTES = 128L shl 20
        private const val MAX_VERTICES = 400_000
        /** Text that describes the file. The largest characters in use stay far below this. */
        private const val MAX_JSON = 24 shl 20
        /** What the textures of one character may take on the graphics processor, with their smaller copies. */
        const val TEXTURE_BYTES = 512L shl 20
        private const val LARGEST_SIDE = 2048
        private val refused = VrmRefused("This is not a VRM character.", "Fail ini bukan watak VRM.")

        /** The longest side at which all pictures of these sizes fit in [TEXTURE_BYTES]; the usual one unless there are too many. */
        fun textureSide(sizes: List<Pair<Int, Int>>): Int {
            var side = LARGEST_SIDE
            while (side > 256 && sizes.sumOf { (w, h) -> val s = sample(w, h, side).toLong(); (w / s) * (h / s) * 16 / 3 } > TEXTURE_BYTES) side /= 2
            return side
        }
        fun sample(width: Int, height: Int, side: Int): Int { var by = 1; while (maxOf(width, height) / by > side) by *= 2; return by }

        fun read(bytes: ByteArray): VrmModel = read(ByteBuffer.wrap(bytes))
        /**
         * [decoded] bounds what the numbers of the file take in memory, counted before they are read: a small file can
         * ask for a very large body, because several shapes may point at the same numbers.
         */
        fun read(bytes: ByteBuffer, decoded: Long = Long.MAX_VALUE): VrmModel = try { Reader(bytes, decoded).model() }
            catch (e: VrmRefused) { throw e } catch (e: Exception) { throw VrmRefused("This VRM file is damaged.", "Fail VRM ini rosak.") }

        private fun JSONObject.numbers(key: String, size: Int, other: Float = 0f): FloatArray {
            val a = optJSONArray(key); return FloatArray(size) { a?.optDouble(it, other.toDouble())?.toFloat() ?: other }
        }
        private fun JSONObject.float(key: String, other: Float) = optDouble(key, other.toDouble()).toFloat()
        private fun JSONObject.objects(key: String): List<JSONObject> = optJSONArray(key).objects()
        private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { optJSONObject(it) ?: JSONObject() }
        private fun JSONArray?.ints(): List<Int> = if (this == null) emptyList() else (0 until length()).map { getInt(it) }
        private fun JSONObject.xyz(key: String, z: Float = 1f): FloatArray {
            val v = optJSONObject(key) ?: return FloatArray(3); return floatArrayOf(v.float("x", 0f), v.float("y", 0f), v.float("z", 0f) * z)
        }
        private fun linear(c: Float) = if (c <= .04045f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f)
        private fun FloatArray.toLinear() = also { for (i in 0 until minOf(3, size)) it[i] = linear(it[i]) }

        private class Reader(bytes: ByteBuffer, private var room: Long) {
            private val file: ByteBuffer = bytes.duplicate().order(ByteOrder.LITTLE_ENDIAN)
            private fun take(count: Int, bytesEach: Int) { room -= count.toLong() * bytesEach; if (room < 0) throw heavy() }
            private fun heavy() = VrmRefused("This character is too detailed for this phone.", "Watak ini terlalu terperinci untuk telefon ini.")
            private val json: JSONObject
            private val data: ByteBuffer
            init {
                val all = file.limit()
                if (all < 28 || file.getInt(0) != 0x46546C67) throw refused
                val length = file.getInt(12)
                if (length <= 0 || 20L + length + 8 > all) throw refused
                if (length > MAX_JSON) throw heavy()
                json = JSONObject(String(ByteArray(length).also { file.duplicate().apply { position(20) }.get(it) }, Charsets.UTF_8))
                val start = 20 + length + 8; val size = file.getInt(20 + length)
                require(size >= 0 && start.toLong() + size <= all)
                data = file.duplicate().apply { position(start); limit(start + size) }.slice().order(ByteOrder.LITTLE_ENDIAN)
            }
            private val views = json.objects("bufferViews"); private val accessors = json.objects("accessors")
            private val extension = json.optJSONObject("extensions") ?: throw refused
            private val old = extension.optJSONObject("VRM"); private val new = extension.optJSONObject("VRMC_vrm")

            private fun numbers(accessor: Int, width: Int): FloatArray {
                val a = accessors[accessor]; val count = a.getInt("count"); require(count in 0..MAX_VERTICES); take(count, width * 4)
                val out = FloatArray(count * width)
                val type = a.getInt("componentType"); val scale = if (!a.optBoolean("normalized")) 1f else when (type) { 5121 -> 1 / 255f; 5123 -> 1 / 65535f; 5120 -> 1 / 127f; else -> 1 / 32767f }
                val bytes = when (type) { 5120, 5121 -> 1; 5122, 5123 -> 2; else -> 4 }
                fun at(o: Int): Float = when (type) { 5126 -> data.getFloat(o); 5125 -> data.getInt(o).toFloat(); 5123 -> (data.getShort(o).toInt() and 0xFFFF) * scale; 5122 -> data.getShort(o) * scale; 5121 -> (data.get(o).toInt() and 0xFF) * scale; else -> data.get(o) * scale }
                if (a.has("bufferView")) {
                    val v = views[a.getInt("bufferView")]; val start = v.optInt("byteOffset") + a.optInt("byteOffset"); val step = v.optInt("byteStride").takeIf { it > 0 } ?: (bytes * width)
                    for (i in 0 until count) for (k in 0 until width) out[i * width + k] = at(start + i * step + k * bytes)
                }
                a.optJSONObject("sparse")?.let { s ->
                    val which = s.getJSONObject("indices"); val what = s.getJSONObject("values")
                    val wi = views[which.getInt("bufferView")].optInt("byteOffset") + which.optInt("byteOffset"); val wt = which.getInt("componentType")
                    val vi = views[what.getInt("bufferView")].optInt("byteOffset") + what.optInt("byteOffset")
                    for (i in 0 until s.getInt("count")) {
                        val index = when (wt) { 5121 -> data.get(wi + i).toInt() and 0xFF; 5123 -> data.getShort(wi + i * 2).toInt() and 0xFFFF; else -> data.getInt(wi + i * 4) }
                        for (k in 0 until width) out[index * width + k] = at(vi + (i * width + k) * bytes)
                    }
                }
                return out
            }

            fun model(): VrmModel {
                if (old == null && new == null) throw refused
                val nodes = json.objects("nodes"); val n = nodes.size; require(n in 1..4096)
                val parent = IntArray(n) { -1 }
                nodes.forEachIndexed { i, node -> node.optJSONArray("children").ints().forEach { require(it != i && parent[it] < 0); parent[it] = i } }
                val order = IntArray(n); var filled = 0; val done = BooleanArray(n)
                while (filled < n) { val before = filled; for (i in 0 until n) if (!done[i] && (parent[i] < 0 || done[parent[i]])) { done[i] = true; order[filled++] = i }; require(filled > before) }
                val place = FloatArray(n * 3); val turn = FloatArray(n * 4); val size = FloatArray(n * 3)
                nodes.forEachIndexed { i, node ->
                    require(!node.has("matrix"))
                    node.numbers("translation", 3).copyInto(place, i * 3); node.numbers("scale", 3, 1f).copyInto(size, i * 3)
                    if (node.has("rotation")) node.numbers("rotation", 4).copyInto(turn, i * 4) else turn[i * 4 + 3] = 1f
                    Rot.normalize(turn, i * 4)
                }
                val skins = json.objects("skins").map { s ->
                    val joints = s.getJSONArray("joints").ints().toIntArray(); require(joints.size <= 1024)
                    VrmSkin(joints, if (s.has("inverseBindMatrices")) numbers(s.getInt("inverseBindMatrices"), 16) else FloatArray(joints.size * 16) { if (it % 16 % 5 == 0) 1f else 0f })
                }
                val meshes = json.objects("meshes"); val geometries = ArrayList<VrmGeometry>(); val draws = ArrayList<VrmDraw>()
                val hidden = hiddenMeshes(nodes)
                nodes.forEachIndexed { node, it ->
                    val mesh = it.optInt("mesh", -1); if (mesh < 0 || node in hidden) return@forEachIndexed
                    val known = HashMap<String, Int>(); val parts = LinkedHashMap<Pair<Int, Int>, ArrayList<IntArray>>()
                    for (p in meshes[mesh].objects("primitives")) {
                        if (p.optInt("mode", 4) != 4) continue
                        val a = p.getJSONObject("attributes"); val targets = p.objects("targets")
                        val key = listOf("POSITION", "NORMAL", "TEXCOORD_0", "JOINTS_0", "WEIGHTS_0").joinToString { k -> a.optInt(k, -1).toString() } + targets.joinToString { t -> t.optInt("POSITION", -1).toString() }
                        val geometry = known.getOrPut(key) {
                            val position = numbers(a.getInt("POSITION"), 3); val count = position.size / 3
                            // What the file leaves out is made here and takes as much room.
                            listOf("NORMAL" to 12, "TEXCOORD_0" to 8, "JOINTS_0" to 16, "WEIGHTS_0" to 16).forEach { (k, size) -> if (!a.has(k)) take(count, size) }
                            targets.forEach { t -> if (!t.has("POSITION")) take(count, 12) }
                            val joints = if (a.has("JOINTS_0")) numbers(a.getInt("JOINTS_0"), 4) else FloatArray(count * 4)
                            geometries += VrmGeometry(position, if (a.has("NORMAL")) numbers(a.getInt("NORMAL"), 3) else FloatArray(count * 3) { i -> if (i % 3 == 2) 1f else 0f },
                                if (a.has("TEXCOORD_0")) numbers(a.getInt("TEXCOORD_0"), 2) else FloatArray(count * 2), ShortArray(joints.size) { i -> joints[i].toInt().toShort() },
                                if (a.has("WEIGHTS_0")) numbers(a.getInt("WEIGHTS_0"), 4) else FloatArray(count * 4) { i -> if (i % 4 == 0) 1f else 0f }, it.optInt("skin", -1), node, mesh,
                                targets.map { t -> if (t.has("POSITION")) numbers(t.getInt("POSITION"), 3) else FloatArray(count * 3) }, targets.map { t -> if (t.has("NORMAL")) numbers(t.getInt("NORMAL"), 3) else null })
                            geometries.lastIndex
                        }
                        val count = geometries[geometry].count
                        val index = if (p.has("indices")) numbers32(p.getInt("indices")) else IntArray(count) { i -> i }
                        require(index.all { i -> i in 0 until count })
                        parts.getOrPut(geometry to p.optInt("material", 0)) { ArrayList() } += index
                    }
                    parts.forEach { (k, lists) -> draws += VrmDraw(k.first, k.second, IntArray(lists.sumOf { l -> l.size }).also { all -> var o = 0; lists.forEach { l -> l.copyInto(all, o); o += l.size } }) }
                }
                require(geometries.sumOf { it.count } <= MAX_VERTICES && draws.isNotEmpty())
                geometries.forEach { g -> if (g.skin >= 0) { val joints = skins[g.skin].joints.size; require(g.joints.all { it in 0 until joints }) } }
                val pictures = json.objects("images").map { image ->
                    // A picture is only taken from inside the file.
                    if (!image.has("bufferView")) null else views[image.getInt("bufferView")].let { v -> data.duplicate().apply { position(v.optInt("byteOffset")); limit(v.optInt("byteOffset") + v.getInt("byteLength")) }.slice() }
                }
                val textures = json.objects("textures").map { it.optInt("source", -1) }.toIntArray()
                val materials = json.objects("materials").mapIndexed { i, m -> if (old != null) oldMaterial(m, old.objects("materialProperties").getOrNull(i)) else newMaterial(m) }.ifEmpty { listOf(newMaterial(JSONObject())) }
                require(draws.all { it.material in materials.indices })
                val human = (old ?: new!!).getJSONObject("humanoid")
                val bones = HashMap<String, Int>()
                if (old != null) human.objects("humanBones").forEach { b -> if (b.optInt("node", -1) in 0 until n) bones[b.getString("bone").let { name -> OLD_THUMBS[name] ?: name }] = b.getInt("node") }
                else human.getJSONObject("humanBones").let { all -> all.keys().forEach { k -> bones[k] = all.getJSONObject(k).getInt("node") } }
                if (listOf("hips", "spine", "head", "leftUpperArm", "rightUpperArm").any { it !in bones }) throw VrmRefused("This character has no human skeleton.", "Watak ini tiada rangka manusia.")
                val meta = (old ?: new!!).optJSONObject("meta") ?: JSONObject()
                return VrmModel(meta.optString("name").ifBlank { meta.optString("title") }.trim().take(60), (meta.optJSONArray("authors")?.optString(0) ?: meta.optString("author")).trim().take(80),
                    new != null && old == null, parent, order, place, turn, size, geometries, draws, skins, materials, pictures, textures, bones,
                    (if (old != null) oldExpressions(old) else newExpressions(new!!, nodes)) + parts(), if (old != null) oldGaze(old) else newGaze(new!!), if (old != null) oldSprings(old, nodes) else newSprings(nodes))
            }
            private fun numbers32(accessor: Int): IntArray {
                val a = accessors[accessor]; val v = views[a.getInt("bufferView")]; val start = v.optInt("byteOffset") + a.optInt("byteOffset"); val count = a.getInt("count"); require(count in 0..3_000_000); take(count, 8)
                return when (a.getInt("componentType")) { 5121 -> IntArray(count) { data.get(start + it).toInt() and 0xFF }; 5123 -> IntArray(count) { data.getShort(start + it * 2).toInt() and 0xFFFF }; else -> IntArray(count) { data.getInt(start + it * 4) } }
            }
            /** Meshes made for the wearer's own eyes only, such as a body without its head. */
            private fun hiddenMeshes(nodes: List<JSONObject>): Set<Int> {
                val marks = (old ?: new!!).optJSONObject("firstPerson")?.objects("meshAnnotations").orEmpty()
                return if (old != null) marks.filter { it.optString("firstPersonFlag") == "FirstPersonOnly" }.flatMap { m -> nodes.indices.filter { nodes[it].optInt("mesh", -1) == m.optInt("mesh", -2) } }.toSet()
                    else marks.filter { it.optString("type") == "firstPersonOnly" }.map { it.optInt("node", -1) }.toSet()
            }
            private fun oldMaterial(m: JSONObject, p: JSONObject?): VrmMaterial {
                if (p == null || p.optString("shader") != "VRM/MToon") return newMaterial(m)
                val f = p.optJSONObject("floatProperties") ?: JSONObject(); val v = p.optJSONObject("vectorProperties") ?: JSONObject(); val t = p.optJSONObject("textureProperties") ?: JSONObject()
                val blend = when (f.float("_BlendMode", 0f).toInt()) { 0 -> VrmBlend.OPAQUE; 1 -> VrmBlend.CUTOUT; else -> VrmBlend.BLEND }
                val detail = VrmDetail.entries.firstOrNull { t.has(it.key) }
                val shift = f.float("_ShadeShift", 0f); val toony = f.float("_ShadeToony", .9f)
                // Width 1 is the world, in hundredths of a metre; 2 is the screen and is drawn as a thin line of the world.
                val mode = f.float("_OutlineWidthMode", 0f).toInt()
                return VrmMaterial(v.numbers("_Color", 4, 1f).toLinear(), v.numbers("_ShadeColor", 4, 1f).toLinear(), v.numbers("_EmissionColor", 4).toLinear(), t.optInt("_MainTex", -1), t.optInt("_ShadeTexture", -1),
                    t.optInt("_EmissionMap", -1), t.optInt("_BumpMap", -1), f.float("_BumpScale", 1f), t.optInt("_SphereAdd", -1), shift, 1 + (shift - 1) * toony, blend, f.float("_Cutoff", .5f),
                    f.float("_CullMode", 2f).toInt() == 0, blend != VrmBlend.BLEND || f.float("_ZWrite", 0f) > .5f, p.optInt("renderQueue", 2000), if (mode == 0) 0f else f.float("_OutlineWidth", 0f) * .01f * (if (mode == 2) .5f else 1f),
                    t.optInt("_OutlineWidthTexture", -1), 0, v.numbers("_OutlineColor", 4).toLinear(), if (f.float("_OutlineColorMode", 0f) > .5f) f.float("_OutlineLightingMix", 1f) else 0f,
                    detail, detail?.let { t.optInt(it.key, -1) } ?: -1)
            }
            private fun newMaterial(m: JSONObject): VrmMaterial {
                val p = m.optJSONObject("pbrMetallicRoughness") ?: JSONObject(); val t = m.optJSONObject("extensions")?.optJSONObject("VRMC_materials_mtoon")
                fun JSONObject?.map(key: String) = this?.optJSONObject(key)?.optInt("index", -1) ?: -1
                val blend = when (m.optString("alphaMode")) { "MASK" -> VrmBlend.CUTOUT; "BLEND" -> VrmBlend.BLEND; else -> VrmBlend.OPAQUE }
                val base = p.numbers("baseColorFactor", 4, 1f); val shift = t?.float("shadingShiftFactor", 0f) ?: 0f; val toony = t?.float("shadingToonyFactor", .9f) ?: .5f
                val writes = blend != VrmBlend.BLEND || t?.optBoolean("transparentWithZWrite") == true
                val strength = m.optJSONObject("extensions")?.optJSONObject("KHR_materials_emissive_strength")?.float("emissiveStrength", 1f) ?: 1f
                return VrmMaterial(base, t?.numbers("shadeColorFactor", 3, 0f)?.plus(1f) ?: floatArrayOf(base[0] * .8f, base[1] * .76f, base[2] * .78f, 1f), FloatArray(4) { if (it < 3) m.numbers("emissiveFactor", 3)[it] * strength else 1f },
                    p.map("baseColorTexture"), t.map("shadeMultiplyTexture"), m.map("emissiveTexture"), m.map("normalTexture"), m.optJSONObject("normalTexture")?.float("scale", 1f) ?: 1f,
                    if (t != null && t.numbers("matcapFactor", 3, 1f).any { it > 0 }) t.map("matcapTexture") else -1, -1 + toony - shift, 1 - toony - shift, blend, m.float("alphaCutoff", .5f), m.optBoolean("doubleSided"), writes,
                    when (blend) { VrmBlend.OPAQUE -> 2000; VrmBlend.CUTOUT -> 2450; VrmBlend.BLEND -> (if (writes) 2501 else 3000) + (t?.optInt("renderQueueOffsetNumber") ?: 0) },
                    if (t == null || t.optString("outlineWidthMode", "none") == "none") 0f else t.float("outlineWidthFactor", 0f) * (if (t.optString("outlineWidthMode") == "screenCoordinates") .5f else 1f), t.map("outlineWidthMultiplyTexture"), 1,
                    t?.numbers("outlineColorFactor", 3)?.plus(1f) ?: FloatArray(4), t?.float("outlineLightingMixFactor", 1f) ?: 1f)
            }
            /** Many characters name every movement of their face in the mesh itself, brows, eyes and mouth apart. */
            private fun parts(): Map<String, VrmExpression> = HashMap<String, VrmExpression>().also { all ->
                json.objects("meshes").forEachIndexed { mesh, m ->
                    val first = m.objects("primitives").firstOrNull()
                    val names = m.optJSONObject("extras")?.optJSONArray("targetNames") ?: first?.optJSONObject("extras")?.optJSONArray("targetNames") ?: return@forEachIndexed
                    val shapes = first?.optJSONArray("targets")?.length() ?: 0
                    for (i in 0 until minOf(names.length(), shapes)) PART.find(names.optString(i))?.let { found ->
                        val name = found.groupValues[1]; if (name !in all) all[name] = VrmExpression(listOf(VrmShape(mesh, i, 1f)), coversBlink = name == "EYE_Joy", coversMouth = false)
                    }
                }
            }
            private fun oldExpressions(vrm: JSONObject): Map<String, VrmExpression> = HashMap<String, VrmExpression>().also { all ->
                vrm.optJSONObject("blendShapeMaster")?.objects("blendShapeGroups")?.forEach { g ->
                    val preset = g.optString("presetName").lowercase(); val name = OLD_NAMES[preset] ?: OLD_NAMES[g.optString("name").lowercase()] ?: return@forEach
                    val shapes = g.objects("binds").map { VrmShape(it.optInt("mesh"), it.optInt("index"), it.float("weight", 0f) / 100) }
                    if (name !in all || shapes.isNotEmpty()) all[name] = VrmExpression(shapes, coversBlink = name == "happy", coversMouth = false)
                }
            }
            private fun newExpressions(vrm: JSONObject, nodes: List<JSONObject>): Map<String, VrmExpression> = HashMap<String, VrmExpression>().also { all ->
                val e = vrm.optJSONObject("expressions") ?: return@also
                for (group in listOf("custom", "preset")) e.optJSONObject(group)?.let { g -> g.keys().forEach { k -> val x = g.getJSONObject(k)
                    all[k] = VrmExpression(x.objects("morphTargetBinds").map { VrmShape(nodes[it.getInt("node")].optInt("mesh", -1), it.getInt("index"), it.float("weight", 1f)) },
                        x.optString("overrideBlink", "none") != "none" || k == "happy", x.optString("overrideMouth", "none") != "none") } }
            }
            private fun oldGaze(vrm: JSONObject): VrmGaze {
                val f = vrm.optJSONObject("firstPerson") ?: JSONObject()
                fun of(key: String) = f.optJSONObject(key)?.float("yRange", 8f) ?: 8f
                return VrmGaze(f.optString("lookAtTypeName", "Bone") != "BlendShape", of("lookAtHorizontalInner"), of("lookAtHorizontalOuter"), of("lookAtVerticalDown"), of("lookAtVerticalUp"))
            }
            private fun newGaze(vrm: JSONObject): VrmGaze {
                val f = vrm.optJSONObject("lookAt") ?: JSONObject()
                fun of(key: String) = f.optJSONObject(key)?.float("outputScale", 8f) ?: 8f
                return VrmGaze(f.optString("type", "bone") != "expression", of("rangeMapHorizontalInner"), of("rangeMapHorizontalOuter"), of("rangeMapVerticalDown"), of("rangeMapVerticalUp"))
            }
            private fun oldSprings(vrm: JSONObject, nodes: List<JSONObject>): List<VrmSpringChain> {
                val all = vrm.optJSONObject("secondaryAnimation") ?: return emptyList()
                // Offsets were written by an engine whose depth runs the other way.
                val groups = all.objects("colliderGroups").map { g -> g.objects("colliders").map { VrmCollider(g.getInt("node"), it.xyz("offset", -1f), null, it.float("radius", 0f)) } }
                return all.objects("boneGroups").flatMap { g ->
                    val colliders = g.optJSONArray("colliderGroups").ints().flatMap { groups.getOrElse(it) { emptyList() } }
                    val power = g.float("gravityPower", 0f); val pull = g.xyz("gravityDir", -1f).also { for (i in 0..2) it[i] *= power }
                    fun joint(node: Int, child: Int) = VrmJoint(node, child, g.float("stiffiness", 1f), pull, g.float("dragForce", .4f), g.float("hitRadius", .02f))
                    val airy = !g.optString("comment").contains("bust", true)
                    val chains = ArrayList<VrmSpringChain>()
                    fun walk(node: Int, sofar: List<VrmJoint>, depth: Int) {
                        val children = nodes[node].optJSONArray("children").ints(); require(depth < 256)
                        if (children.isEmpty()) chains += VrmSpringChain(sofar + joint(node, -1), colliders, airy)
                        else { walk(children[0], sofar + joint(node, children[0]), depth + 1); children.drop(1).forEach { walk(it, emptyList(), depth + 1) } }
                    }
                    g.optJSONArray("bones").ints().filter { it in nodes.indices }.forEach { walk(it, emptyList(), 0) }
                    chains
                }
            }
            private fun newSprings(nodes: List<JSONObject>): List<VrmSpringChain> {
                val all = extension.optJSONObject("VRMC_springBone") ?: return emptyList()
                val colliders = all.objects("colliders").map { c -> val shape = c.optJSONObject("shape") ?: JSONObject(); val capsule = shape.optJSONObject("capsule"); val s = capsule ?: shape.optJSONObject("sphere") ?: JSONObject()
                    VrmCollider(c.getInt("node"), s.numbers("offset", 3), capsule?.numbers("tail", 3), s.float("radius", 0f)) }
                val groups = all.objects("colliderGroups").map { g -> g.optJSONArray("colliders").ints().map { colliders[it] } }
                return all.objects("springs").map { s ->
                    val joints = s.objects("joints")
                    VrmSpringChain(joints.dropLast(1).mapIndexed { i, j -> val power = j.float("gravityPower", 0f); val dir = if (j.has("gravityDir")) j.numbers("gravityDir", 3) else floatArrayOf(0f, -1f, 0f)
                        VrmJoint(j.getInt("node").also { require(it in nodes.indices) }, joints[i + 1].getInt("node").also { require(it in nodes.indices) }, j.float("stiffness", 1f), FloatArray(3) { dir[it] * power }, j.float("dragForce", .5f), j.float("hitRadius", 0f)) },
                        s.optJSONArray("colliderGroups").ints().flatMap { groups[it] }, !s.optString("name").contains("bust", true))
                }.filter { it.joints.isNotEmpty() }
            }
        }
        /** Version 0 named the bones of the thumb one joint further out than version 1. */
        private val OLD_THUMBS = listOf("left", "right").flatMap { s -> listOf("${s}ThumbProximal" to "${s}ThumbMetacarpal", "${s}ThumbIntermediate" to "${s}ThumbProximal") }.toMap()
        private val PART = Regex("Fcl_((?:BRW|EYE|MTH)_(?:Joy(?:_[LR])?|Fun|Angry|Sorrow|Surprised|Up))$")
        private val FINE = listOf("BRW_Joy", "BRW_Sorrow", "BRW_Surprised", "EYE_Joy", "EYE_Surprised", "MTH_Fun", "MTH_Sorrow")
        private val OLD_NAMES = mapOf("a" to "aa", "i" to "ih", "u" to "ou", "e" to "ee", "o" to "oh", "blink" to "blink", "blink_l" to "blinkLeft", "blink_r" to "blinkRight", "angry" to "angry", "fun" to "relaxed",
            "joy" to "happy", "sorrow" to "sad", "surprised" to "surprised", "lookup" to "lookUp", "lookdown" to "lookDown", "lookleft" to "lookLeft", "lookright" to "lookRight", "neutral" to "neutral")
    }
}
