package my.aksara.nativeapp.feature.sara

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt
import my.aksara.nativeapp.feature.chat.LyricLine
import my.aksara.nativeapp.feature.chat.parseLyricLines
import org.junit.Assert.*
import org.junit.Test

/** Sara herself: the packaged character is read, stands, moves gently and keeps her face whole. */
class SaraBodyTest {
    companion object { private val bytes by lazy { File("src/main/assets/sara/sara.vrm").readBytes() }; private val sara by lazy { VrmModel.read(bytes) } }

    @Test fun `the packaged character is complete`() {
        assertEquals(167, sara.nodes); assertEquals(3, sara.skins.size); assertEquals(16, sara.materials.size)
        assertTrue(bytes.size < 6_000_000)
        for (name in listOf("aa", "ih", "ou", "ee", "oh", "blink", "happy", "sad", "surprised", "relaxed")) assertTrue(name, sara.expressions.getValue(name).shapes.isNotEmpty())
        assertTrue(sara.gaze.bones); assertTrue(sara.springs.size > 20); assertTrue(sara.springs.any { it.colliders.isNotEmpty() })
        sara.draws.map { sara.materials[it.material] }.forEach { m -> assertNotNull(sara.image(sara.textures[m.baseMap])) }
        assertEquals(1f, VrmRig(sara).scale, .25f)
    }
    @Test fun `the file says that anyone may use and change her`() {
        val json = String(bytes, 20, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(12))
        assertTrue(json.contains("\"licenseName\":\"CC0\"")); assertTrue(json.contains("\"commercialUssageName\":\"Allow\""))
    }

    @Test fun `index flexion is independent of other fingers in the packaged rig`() {
        val rig = VrmRig(sara)
        val pose = VrmPose().apply { leftFingers = 0f; rightFingers = 0f }
        val index = sara.bones.getValue("leftIndexProximal") * 16
        val ring = sara.bones.getValue("leftRingProximal") * 16
        rig.apply(pose, 0f)
        val indexRest = rig.world.copyOfRange(index, index + 16)
        val ringRest = rig.world.copyOfRange(ring, ring + 16)
        pose.fingerOffset[3] = .65f
        rig.apply(pose, 0f)
        assertTrue(rig.world.all { it.isFinite() })
        assertTrue(indexRest.indices.any { i -> abs(indexRest[i] - rig.world[index + i]) > .01f })
        assertArrayEquals(ringRest, rig.world.copyOfRange(ring, ring + 16), 1e-5f)
    }

    private fun head(rig: VrmRig) = rig.world.copyOfRange(rig.model.bones.getValue("head") * 16 + 12, rig.model.bones.getValue("head") * 16 + 15)
    private fun hand(rig: VrmRig, side: String) = rig.world.copyOfRange(rig.model.bones.getValue("${side}Hand") * 16 + 12, rig.model.bones.getValue("${side}Hand") * 16 + 15)

    @Test fun `her arms hang at her sides and a raised hand comes up in front`() {
        val rig = VrmRig(sara); val actor = SaraActor()
        repeat(60) { rig.apply(actor.advance(1 / 30f), 1 / 30f) }
        val chest = rig.world[sara.bones.getValue("chest") * 16 + 13]
        for (side in listOf("left", "right")) { assertTrue(hand(rig, side)[1] < chest - .2f); assertTrue(abs(hand(rig, side)[0]) < .35f) }
        actor.thinking = true; repeat(60) { rig.apply(actor.advance(1 / 30f), 1 / 30f) }
        val raised = hand(rig, "right")
        assertTrue("hand at ${raised[1]}, chest $chest", raised[1] > chest)
        // Version 0 faces -Z.
        assertTrue("in front", raised[2] < head(rig)[2] - .04f)
    }

    @Test fun `nothing she does is quick`() {
        val rig = VrmRig(sara); val actor = SaraActor(3); var before: FloatArray? = null; var fastest = 0f
        for (frame in 0 until 30 * 60) {
            val part = frame / 300
            actor.listening = part == 1; actor.speaking = part == 2 || part == 4; actor.thinking = part == 3; actor.music = part == 5
            actor.level = if (actor.speaking) .5f else 0f; actor.mood = Mood.entries[part % 5]; actor.mouth[0] = if (frame / 4 % 2 == 0) 1f else 0f
            rig.apply(actor.advance(1 / 30f), 1 / 30f)
            assertTrue(rig.world.all { it.isFinite() })
            val now = rig.world.copyOfRange(sara.bones.getValue("head") * 16 + 8, sara.bones.getValue("head") * 16 + 11)
            before?.let { b -> fastest = maxOf(fastest, sqrt(now.indices.sumOf { ((now[it] - b[it]) * 30.0).let { d -> d * d } }).toFloat()) }
            before = now
        }
        // Where her face points, in radians a second: below a third of a turn of the head.
        assertTrue("fastest $fastest", fastest < .55f)
    }

    @Test fun `she blinks and never through a smile`() {
        val rig = VrmRig(sara); val actor = SaraActor(); val face = sara.expressions.getValue("blink").shapes[0]; val glad = sara.expressions.getValue("EYE_Joy").shapes[0]; var blinks = 0; var shut = false
        repeat(30 * 40) { rig.apply(actor.advance(1 / 30f), 1 / 30f); val w = rig.shapes.getValue(face.mesh)[face.target] + rig.shapes.getValue(glad.mesh)[glad.target]; if (w > .9f && !shut) { blinks++; shut = true }; if (w < .5f) shut = false; assertTrue("lids $w", w <= 1.001f) }
        assertTrue("$blinks", blinks in 6..24)
        val pose = VrmPose(); pose.face["happy"] = 1f; pose.face["blink"] = 1f; rig.apply(pose, .03f)
        assertEquals(0f, rig.shapes.getValue(face.mesh)[face.target], 0f)
    }

    @Test fun `her hair hangs keeps its length and comes to rest`() {
        val rig = VrmRig(sara); val pose = VrmPose(); rig.apply(pose, .03f)
        val chain = sara.springs.maxBy { it.joints.size }.joints.dropLast(1)
        fun length(j: VrmJoint) = sqrt((12..14).sumOf { (rig.world[j.node * 16 + it] - rig.world[j.child * 16 + it]).toDouble().let { d -> d * d } })
        val before = chain.map(::length)
        repeat(200) { pose.set(Bone.HEAD, 0f, if (it < 60) .4f else 0f, 0f); rig.apply(pose, 1 / 30f) }
        chain.map(::length).zip(before).forEach { (a, b) -> assertEquals(b, a, 1e-4) }
        val rest = rig.world.clone(); rig.apply(pose, 1 / 30f); assertArrayEquals(rest, rig.world, 2e-3f)
    }

    private fun tips(rig: VrmRig) = sara.springs.filter { it.airy }.map { it.joints.last().node }.map { rig.world[it * 16 + 12] }
    @Test fun `a gust carries her hair and leaves her body and her calm alone`() {
        val still = VrmRig(sara); val blown = VrmRig(sara); val pose = VrmPose(); var fastest = 0f; var before: List<Float>? = null
        for (frame in 0 until 30 * 40) {
            val t = frame / 30.0
            blown.blow(if (t < 30) (.85f + .75f * kotlin.math.sin(t * .9).toFloat()) else 0f, t)
            still.apply(pose, 1 / 30f); blown.apply(pose, 1 / 30f)
            assertTrue(blown.world.all { it.isFinite() })
            val now = tips(blown); before?.let { b -> fastest = maxOf(fastest, now.zip(b) { p, q -> abs(p - q) * 30 }.max()) }; before = now
            if (frame == 30 * 29) {
                // Version 0 is seen from behind its own axes: to the right of the picture is towards -x.
                val moved = tips(still).zip(now) { a, b -> a - b }
                assertTrue("to the right ${moved.average()}", moved.average() > .002); assertTrue("within reason ${moved.max()}", moved.max() < .2f)
                assertArrayEquals(head(still), head(blown), 0f)
                sara.springs.filterNot { it.airy }.also { assertEquals(2, it.size) }.flatMap { it.joints }.forEach { j -> for (k in 0..15) assertEquals(still.world[j.node * 16 + k], blown.world[j.node * 16 + k], 0f) }
            }
        }
        assertTrue("fastest $fastest", fastest < .35f)
        tips(still).zip(tips(blown)).forEach { (a, b) -> assertEquals("it hangs again", a, b, .012f) }
    }

    @Test fun `she feels the picture behind her and nothing where there is none`() {
        val noise = ByteArray(256 * 256) { (it * 37 % 251).toByte() }; var now = System.nanoTime()
        fun world(scene: SaraWorld.Scene) = SaraWorld(scene, { now }, living = true) { noise }.apply { x = 540f; y = 1100f; width = 1080f; height = 2340f }
        val plain = world(SaraWorld.Scene.PLAIN).apply { advance(true) }
        assertEquals(0f, plain.gust, 0f); assertArrayEquals(floatArrayOf(-.40f, .52f, .755f), plain.toLight, 0f); assertArrayEquals(FloatArray(3), plain.rim, 0f)
        val mist = world(SaraWorld.Scene.MIST); val kittens = world(SaraWorld.Scene.KITTENS); val gusts = ArrayList<Float>(); val heights = ArrayList<Float>()
        repeat(60 * 30) {
            now += 33_000_000L; mist.advance(true); kittens.advance(true); gusts += mist.gust; heights += kittens.toLight[1]
            for (w in listOf(mist, kittens)) assertEquals(1f, sqrt(w.toLight.sumOf { (it * it).toDouble() }).toFloat(), 1e-4f)
        }
        assertTrue(gusts.all { it in .1f..1.6f }); assertTrue(gusts.max() - gusts.min() > .3f); assertTrue("smooth", gusts.zipWithNext().all { (a, b) -> abs(a - b) < .3f })
        assertTrue("the sun is on the left", mist.toLight[0] < 0); assertTrue("the window is on the right", kittens.toLight[0] > 0)
        assertEquals(0f, kittens.gust, 0f); assertTrue("the light wanders", heights.max() - heights.min() > .2f)
        val still=SaraWorld(SaraWorld.Scene.MIST,{now}).apply{x=540f;y=1100f;width=1080f;height=2340f;advance(true)}
        val rim=still.rim.clone();val light=still.toLight.clone();val seconds=still.seconds
        now+=1_000_000_000L;still.advance(true)
        assertTrue(still.seconds>seconds);assertEquals(0f,still.gust,0f)
        assertArrayEquals(rim,still.rim,0f);assertArrayEquals(light,still.toLight,0f)
        mist.advance(false); assertEquals("a still picture has no wind", 0f, mist.gust, 0f)
        SaraWorld(SaraWorld.Scene.MIST, { now }, living = true) { noise }.apply { advance(true); assertEquals("not placed yet", 0f, gust, 0f) }
    }

    @Test fun `her eyes go to a finger first and her head follows calmly`() {
        val actor = SaraActor(3); val rig = VrmRig(sara); repeat(60) { rig.apply(actor.advance(1 / 30f), 1 / 30f) }
        fun face() = rig.world.copyOfRange(sara.bones.getValue("head") * 16 + 8, sara.bones.getValue("head") * 16 + 11)
        val start = face(); actor.fingerX = 1f; actor.fingerY = 0f; rig.apply(actor.advance(1 / 30f), 1 / 30f)
        assertTrue("eyes at once ${actor.pose.lookLeft}", actor.pose.lookLeft > .4f); assertTrue(start.zip(face()) { a, b -> abs(a - b) }.max() < .01f)
        var before = face(); var fastest = 0f
        repeat(120) { n -> if (n == 60) { actor.fingerX = -1f }; rig.apply(actor.advance(1 / 30f), 1 / 30f); val now = face()
            fastest = maxOf(fastest, sqrt(now.indices.sumOf { ((now[it] - before[it]) * 30.0).let { d -> d * d } }).toFloat()); before = now }
        assertTrue("fastest $fastest", fastest < 1.2f); assertTrue(start.zip(before) { a, b -> abs(a - b) }.max() > .05f)
        // Half a place is no place.
        actor.fingerY = Float.NaN; rig.apply(actor.advance(1 / 30f), 1 / 30f); assertTrue(rig.world.all { it.isFinite() })
    }
    @Test fun `only she has the maps of her eyes and of her dress`() {
        val details = sara.materials.filter { it.detail != null }
        assertEquals(setOf(VrmDetail.EYE, VrmDetail.CLOTH), details.map { it.detail }.toSet()); assertEquals(2, details.size)
        details.forEach { assertNotNull(sara.image(sara.textures[it.detailMap])) }
    }

    @Test fun `a file that is not a character is refused and names a reason`() {
        for (bad in listOf(ByteArray(0), ByteArray(5000), bytes.copyOf(3_000_000), "glTF".toByteArray() + ByteArray(100))) {
            val why = runCatching { VrmModel.read(bad) }.exceptionOrNull()
            assertTrue(why.toString(), why is VrmRefused); assertTrue((why as VrmRefused).malay.isNotBlank())
        }
    }

    @Test fun `a character that would not fit in memory is refused before it is read`() {
        assertEquals("Sara fits well within the smallest phone's share", sara.nodes, VrmModel.read(ByteBuffer.wrap(bytes), 96L shl 20).nodes)
        val why = runCatching { VrmModel.read(ByteBuffer.wrap(bytes), 2L shl 20) }.exceptionOrNull()
        assertTrue(why.toString(), why is VrmRefused && why.english.contains("too detailed"))
    }
    @Test fun `many large pictures are made smaller together`() {
        assertEquals("Sara keeps every pixel", 2048, VrmModel.textureSide(List(28) { 1024 to 1024 }))
        assertEquals(2048, VrmModel.textureSide(listOf(8192 to 8192))); assertEquals(1024, VrmModel.textureSide(List(28) { 2048 to 2048 }))
        assertEquals(1, VrmModel.sample(2048, 512, 2048)); assertEquals(4, VrmModel.sample(8192, 512, 2048))
    }

    @Test fun `the mood of a sentence comes from its words`() {
        assertEquals(Mood.HAPPY, SaraFeeling.of("Tahniah! Projek tu dah siap.")); assertEquals(Mood.SAD, SaraFeeling.of("Maaf, malangnya fail itu hilang."))
        assertEquals(Mood.SURPRISED, SaraFeeling.of("Wow, that is incredible")); assertEquals(Mood.CALM, SaraFeeling.of("Mesyuarat pukul tiga petang."))
        assertEquals(Mood.CALM, SaraFeeling.of("Itu tidak bagus")); assertEquals(Mood.CALM, SaraFeeling.of(""))
    }

    @Test fun `the mouth follows the letters and the word the voice is at`() {
        val said = SaraReading("mari sini", 1f); val out = FloatArray(5)
        assertEquals(0f, said.mouth(0f, out), 0f)
        said.start(10f); assertEquals("lips meet for m", 0f, said.mouth(10.01f, out), 0f)
        said.mouth(10.08f, out); assertEquals(1f, out[0], 0f)
        said.word(5, 11f); said.mouth(11.06f, out); assertEquals(1f, out[1], 0f)
        assertEquals(0f, said.mouth(30f, out), 0f)
    }

    private val song = SaraSong(listOf(LyricLine(1_000, "mari sini"), LyricLine(3_000, ""), LyricLine(20_000, "lagi satu baris"), LyricLine(60_000, "\u6b4c\u3092\u6b4c\u3046")))

    @Test fun `she sings a line in its own time and is quiet in the music between`() {
        val out = FloatArray(5)
        assertFalse(song.sings(0)); assertEquals(0f, song.mouth(500, out), 0f); assertEquals(0, song.letters(0, 500))
        assertTrue(song.sings(1_100)); assertEquals("the first word is lit whole", 4, song.letters(0, 1_200)); assertEquals(9, song.letters(0, 2_900))
        assertFalse(song.sings(4_000)); assertTrue(song.sings(21_000)); assertFalse("music for half a minute", song.sings(40_000))
        assertTrue((1_000L..2_800L step 20).map { song.mouth(it, out) }.count { it == 1f } > 20)
        assertTrue("another script opens her mouth too", (60_000L..61_000L step 20).any { song.mouth(it, out) == 1f }); assertEquals(1, song.letters(3, 60_050))
    }

    @Test fun `words that come with their own times are lit and sung at those times`() {
        val timed = SaraSong(parseLyricLines("[00:10.00]<00:10.50>So<00:10.90> <00:14.00>far<00:15.00>\n[00:20.00]mari sini"))
        val out = FloatArray(5)
        assertFalse("the line is there, the voice is not", timed.sings(10_200)); assertEquals(0f, timed.sung(0, 10_200), 0f)
        assertEquals(1f, timed.sung(0, 10_700), .01f); assertTrue("the light waits with the singer", timed.sung(0, 12_000) in 2f..3f)
        assertEquals("half a word is half lit", 4.5f, timed.sung(0, 14_500), .01f); assertEquals("without animation the whole word", 6, timed.letters(0, 14_500))
        timed.mouth(14_500, out); assertEquals("the a of far", 1f, out[0], 0f)
        assertEquals(6f, timed.sung(0, 15_000), 0f); assertFalse(timed.sings(16_000)); assertEquals(0f, timed.mouth(16_000, out), 0f)
        assertTrue("a line without times still moves evenly", (20_000L..21_500L step 100).map { timed.sung(1, it) }.zipWithNext().all { (a, b) -> b > a })
        assertFalse(timed.has(7)); assertEquals(0f, timed.sung(-1, 500), 0f)
    }

    @Test fun `singing is as slow as everything else`() {
        val rig = VrmRig(sara); val actor = SaraActor(3); actor.music = true; actor.singing = true; var before: FloatArray? = null; var fastest = 0f; var open = 0f; var turned = 0f
        for (frame in 0 until 30 * 60) {
            val at = frame * 1000L / 30 % 24_000
            actor.speaking = song.sings(at); actor.level = if (actor.speaking) song.mouth(at, actor.mouth).coerceAtLeast(.3f) else 0f; if (!actor.speaking) actor.mouth.fill(0f)
            val pose = actor.advance(1 / 30f); rig.apply(pose, 1 / 30f); open = maxOf(open, pose.face["aa"]!!)
            val now = rig.world.copyOfRange(sara.bones.getValue("head") * 16 + 8, sara.bones.getValue("head") * 16 + 11)
            // A turn on the spot is meant to be quick; her head is slow before, after and apart from it.
            val still = pose.spin == 0f && turned == 0f; turned = pose.spin
            before?.let { b -> if (still) fastest = maxOf(fastest, sqrt(now.indices.sumOf { ((now[it] - b[it]) * 30.0).let { d -> d * d } }).toFloat()) }; before = now
        }
        assertTrue("fastest $fastest", fastest < .55f); assertTrue("mouth $open", open > .5f)
    }

    @Test fun `singing is on until it is turned off`() {
        assertTrue(SaraChoice.of("{}").sing); assertFalse(SaraChoice.of(SaraChoice(sing = false).json()).sing)
    }

    @Test fun `the light of a cover keeps skin skin and changes slowly`() {
        fun all(c: Long) = IntArray(100) { c.toInt() }
        assertNull(coverLight(all(0xFF777777))); assertNull(coverLight(all(0xFF000000)))
        val blue = coverLight(all(0xFF1040F0))!!; assertEquals(1f, blue[2], 0f); assertTrue(blue.all { it in .74f..1f }); assertTrue(blue[0] < .8f)
        val actor = SaraActor(); actor.cover = blue; actor.advance(1 / 30f); assertTrue(actor.tint[0] > .98f)
        repeat(150) { actor.advance(1 / 30f) }; assertEquals(blue[0], actor.tint[0], .02f)
        actor.cover = null; repeat(200) { actor.advance(1 / 30f) }; assertEquals(1f, actor.tint[0], .02f)
    }

    private fun spot(rig: VrmRig, bone: String) = rig.world.copyOfRange(rig.model.bones.getValue(bone) * 16 + 12, rig.model.bones.getValue(bone) * 16 + 15)
    private fun span(all: List<FloatArray>, axis: Int) = all.maxOf { it[axis] } - all.minOf { it[axis] }

    @Test fun `her whole body is alive while her feet stay put`() {
        for (dancing in listOf(false, true)) {
            val rig = VrmRig(sara); val actor = SaraActor(3); actor.music = dancing
            val seen = listOf("hips", "chest", "leftHand", "leftFoot").associateWith { ArrayList<FloatArray>() }
            repeat(30 * 40) { frame -> rig.apply(actor.advance(1 / 30f), 1 / 30f); if (frame > 90 && actor.pose.spin == 0f) seen.forEach { (bone, all) -> all += spot(rig, bone) } }
            assertTrue("hips", span(seen.getValue("hips"), 0) > .015f); assertTrue("chest", span(seen.getValue("chest"), 0) > .015f); assertTrue("arms hang loose", span(seen.getValue("leftHand"), 0) > .025f)
            // What they do in a dance is in SaraStepsTest.
            if (!dancing) assertTrue("foot ${span(seen.getValue("leftFoot"), 0)}", span(seen.getValue("leftFoot"), 0) < .008f)
        }
    }
    @Test fun `a turn of the head goes through the neck and the back and no joint arrives with another`() {
        val actor = SaraActor(3); actor.fingerX = 1f; actor.fingerY = 0f
        fun turn(b: Bone) = abs(actor.pose.turns[b.ordinal * 3 + 1])
        repeat(18) { actor.advance(1 / 30f) }; val early = turn(Bone.UPPER_CHEST) / turn(Bone.HEAD)
        repeat(180) { actor.advance(1 / 30f) }
        for (b in listOf(Bone.CHEST, Bone.UPPER_CHEST, Bone.NECK, Bone.HEAD)) assertTrue("$b", turn(b) > .012f)
        assertTrue("the back follows the head", early < turn(Bone.UPPER_CHEST) / turn(Bone.HEAD) + .1f)
    }
    @Test fun `every gesture is calm`() {
        val rig = VrmRig(sara); val actor = SaraActor(9); actor.speaking = true; actor.level = .5f; var before: FloatArray? = null; var fastest = 0f
        repeat(30 * 90) { rig.apply(actor.advance(1 / 30f), 1 / 30f); val now = spot(rig, "rightHand"); before?.let { b -> fastest = maxOf(fastest, sqrt(now.indices.sumOf { ((now[it] - b[it]) * 30.0).let { d -> d * d } }).toFloat()) }; before = now }
        assertTrue("metres a second $fastest", fastest < 1.5f)
    }
    @Test fun `brows eyes and mouth feel apart from each other and leave the lips to the words`() {
        assertTrue(sara.fine)
        val target = sara.expressions.getValue("MTH_Joy").shapes[0]; val brow = sara.expressions.getValue("BRW_Sorrow").shapes[0]; val whole = sara.expressions.getValue("happy").shapes[0]
        val rig = VrmRig(sara); val actor = SaraActor()
        fun show(mood: Mood, speaks: Boolean) { actor.mood = mood; actor.speaking = speaks; actor.level = .4f; repeat(120) { rig.apply(actor.advance(1 / 30f), 1 / 30f); rig.shapes.values.forEach { all -> assertTrue(all.all { it in 0f..1.001f }) } } }
        fun weight(s: VrmShape) = rig.shapes.getValue(s.mesh)[s.target]
        show(Mood.HAPPY, false); assertTrue("${weight(target)}", weight(target) > .35f); assertEquals("a whole face is not laid over the parts", 0f, weight(whole), 0f)
        show(Mood.HAPPY, true); assertTrue("her grin makes room for vowels", weight(target) < .05f)
        show(Mood.SAD, false); assertTrue(weight(brow) > .6f); assertTrue(weight(target) < .05f)
    }
}
