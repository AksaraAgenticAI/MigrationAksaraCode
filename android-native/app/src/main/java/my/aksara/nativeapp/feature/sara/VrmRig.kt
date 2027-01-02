package my.aksara.nativeapp.feature.sara

import kotlin.math.*

/** The bones of the body that a pose may turn, and where each has its place in [VrmPose.turns]. */
internal enum class Bone(val id: String) {
    HIPS("hips"), SPINE("spine"), CHEST("chest"), UPPER_CHEST("upperChest"), NECK("neck"), HEAD("head"), LEFT_SHOULDER("leftShoulder"), RIGHT_SHOULDER("rightShoulder"),
    LEFT_ARM("leftUpperArm"), RIGHT_ARM("rightUpperArm"), LEFT_FOREARM("leftLowerArm"), RIGHT_FOREARM("rightLowerArm"), LEFT_HAND("leftHand"), RIGHT_HAND("rightHand"),
    LEFT_EYE("leftEye"), RIGHT_EYE("rightEye"), LEFT_THIGH("leftUpperLeg"), RIGHT_THIGH("rightUpperLeg"), LEFT_SHIN("leftLowerLeg"), RIGHT_SHIN("rightLowerLeg")
}

/**
 * How a character stands at one moment, the same for every model: turns in radians about x, y and z against a figure that
 * faces the viewer with its arms out, the shapes of its face, and how far the eyes look to its left and up (-1 to 1).
 */
internal class VrmPose {
    val turns = FloatArray(Bone.entries.size * 3)
    /** The bend of every finger, 0 straight to 1 closed. */
    var leftFingers = .25f; var rightFingers = .25f
    // Independent thumb/index/middle/ring/little flexion and proximal spread.
    // Offsets are additive to the legacy whole-hand grip; absent detail stays neutral.
    val fingerOffset = FloatArray(30)
    val fingerSpread = FloatArray(10)
    val reachWeight = FloatArray(2)
    val thumbOpposition = FloatArray(2)
    val face = HashMap<String, Float>()
    /** Brows, eyes and mouth apart, for a file that has them (VrmModel.FINE); empty when only whole faces are meant. */
    val fine = HashMap<String, Float>()
    var lookLeft = 0f; var lookUp = 0f
    /** Red in her cheeks, and tears: how many, and how far the one on her left and the one on her right have run (1: gone). */
    var blush = 0f; var tears = 0f
    /** How large the irises are; 1 as the file has them. */
    var iris = 1f
    /** Cheeks full of air, for a pout. */
    var puff = 0f
    /** Brows and mouth stronger on her left (to 1) or her right (to -1), and the mouth pulled to that side. */
    var browLean = 0f; var mouthLean = 0f; var twist = 0f
    val tear = floatArrayOf(1f, 1f)
    /** Metres on a figure of ordinary size: up, and to the side that a turn about y brings forward. */
    var rise = 0f; var shift = 0f; var ahead = 0f
    /** 1: her feet are where [feet] says and the knees bend as they must; 0: the legs only hang from the hips. */
    var stand = 0f
    /** Left and right foot: metres to her left, up and forward from where the model has it, heel up in radians (toes up below zero), and the way it points. */
    val feet = FloatArray(10)
    /** How far the whole figure has turned on the spot, in radians: half of a round shows its back. */
    var spin = 0f
    fun set(bone: Bone, x: Float, y: Float, z: Float) { val o = bone.ordinal * 3; turns[o] = x; turns[o + 1] = y; turns[o + 2] = z }
    fun add(bone: Bone, x: Float, y: Float, z: Float) { val o = bone.ordinal * 3; turns[o] += x; turns[o + 1] += y; turns[o + 2] += z }
}

/** Brows and mouth that are not the same on both sides of her face: -1 all on her right, 1 all on her left. */
internal class VrmLean(private val face: FloatArray, private val groups: IntArray) {
    var brows = 0f; var mouth = 0f
    fun of(target: Int) = when (groups.getOrElse(target) { 0 }) { 1 -> brows; 2 -> mouth; else -> 0f }
    fun side(x: Float) = ((x - face[0]) * face[3] / face[1] / .55f).coerceIn(-1f, 1f)
}

/** Puts a pose on a model: bones, eyes, face, and the hair and cloth that follow. No Android and no OpenGL here. */
internal class VrmRig(val model: VrmModel) {
    private val n = model.nodes
    private val turn = model.turn.clone(); private val place = model.place.clone()
    val world = FloatArray(n * 16); private val spun = FloatArray(n * 4)
    private val local = FloatArray(16); private val q = FloatArray(4); private val r = FloatArray(4); private val v = FloatArray(3)
    private val still = FloatArray(n * 4) // World turns at rest.
    private val bones = Bone.entries.map { model.bones[it.id] ?: -1 }
    private val fingers = listOf("left", "right").map { side ->
        listOf("Thumb", "Index", "Middle", "Ring", "Little").map { digit ->
            val segments = if (digit == "Thumb") listOf("Metacarpal", "Proximal", "Distal")
                else listOf("Proximal", "Intermediate", "Distal")
            segments.map { part -> model.bones["$side$digit$part"] ?: -1 }
        }
    }
    /** The weight of every shape of the face, by mesh. */
    val shapes: Map<Int, FloatArray> = model.geometries.groupBy { it.mesh }.mapValues { (_, all) -> FloatArray(all.maxOf { it.moves.size }) }.filterValues { it.isNotEmpty() }
    private var rested = false
    /** Moving air: how strong it blows to the right of the picture, and the time that the flutter in it follows. */
    private var gust = 0f; private var air = 0.0
    /** The gust as it reaches her: after a pause the picture may be in another one, and her hair must not jump there. */
    private var felt = 0f
    fun blow(gust: Float, seconds: Double) { this.gust = gust; air = seconds }
    /** Metres from the ground to the eyes, at rest. */
    val eyes: Float; val hips: Float
    /** Where her eyes are at rest, as the shader of her cheeks and tears wants it, and the mesh that it is for; null without two eyes that turn. */
    val face: FloatArray?
    val faceMesh = model.expressions["blink"]?.shapes?.firstOrNull()?.mesh ?: -1
    /** The pieces that turn with an eye. */
    val eyeballs: Set<Int> = setOfNotNull(model.bones["leftEye"], model.bones["rightEye"]).let { eyes -> model.draws.indices.filter { i -> val d = model.draws[i]; val g = model.geometries[d.geometry]
        g.skin >= 0 && d.indices.isNotEmpty() && model.skins[g.skin].joints.let { joints -> d.indices.all { v -> (0..3).sumOf { k -> if (joints[g.joints[v * 4 + k].toInt()] in eyes) g.weights[v * 4 + k].toDouble() else 0.0 } > .9 } } }.toSet() }
    /** Blush, tears, and how far the tear of each eye has run. */
    val mien = floatArrayOf(0f, 0f, 1f, 1f); var puff = 0f; private set; var twist = 0f; private set
    /** Eyes whose iris can grow: the bone, and the middle of the iris as the bone sees it at rest. */
    private val irises: List<Pair<Int, FloatArray>>
    val lean: VrmLean?
    private var span = 1f

    init {
        spread(); model.order.forEach { i -> for (k in 0..3) still[i * 4 + k] = spun[i * 4 + k] }
        val head = model.bones.getValue("head"); val eye = model.bones["leftEye"]
        eyes = if (eye != null) world[eye * 16 + 13] else world[head * 16 + 13] + .06f
        val a = iris("leftEye"); val b = iris("rightEye")
        face = if (a == null || b == null || abs(a[0] - b[0]) < .01f) null else floatArrayOf((a[0] + b[0]) / 2, abs(a[0] - b[0]) / 2, (a[1] + b[1]) / 2, if (model.first) 1f else -1f)
        lean = face?.let { f -> VrmLean(f, IntArray(model.geometries.filter { it.mesh == faceMesh }.maxOf { it.moves.size }).also { groups ->
            for ((name, e) in model.expressions) { val group = if (name.startsWith("BRW_")) 1 else if (name.startsWith("MTH_") || name in SaraActor.VOWELS) 2 else 0; if (group > 0) for (s in e.shapes) if (s.mesh == faceMesh && s.target < groups.size) groups[s.target] = group } }) }
        irises = if (face == null) emptyList() else listOf("leftEye" to a!!, "rightEye" to b!!).map { (name, at) -> val node = model.bones.getValue(name); val o = node * 16
            node to floatArrayOf(at[0] - world[o + 12], at[1] - world[o + 13]) }
            // Only an eye that stands straight in the file, as in most: a slanted one would be squeezed.
            .filter { (node, _) -> world[node * 16] > .99f && world[node * 16 + 5] > .99f }
        hips = world[model.bones.getValue("hips") * 16 + 13]
        span = ((eyes - hips) / .62f).coerceIn(.2f, 4f)
    }
    /** The middle of what turns with an eye: the bone itself lies deep in the head and nearer to the nose. */
    private fun iris(bone: String): FloatArray? {
        val node = model.bones[bone] ?: return null; val low = FloatArray(2) { 1e9f }; val high = FloatArray(2) { -1e9f }
        for (g in model.geometries) if (g.skin >= 0 && g.mesh == faceMesh) { val joints = model.skins[g.skin].joints
            for (v in 0 until g.count) for (k in 0..3) if (g.weights[v * 4 + k] > .5f && joints[g.joints[v * 4 + k].toInt()] == node) for (i in 0..1) { val p = g.position[v * 3 + i]; low[i] = min(low[i], p); high[i] = max(high[i], p) } }
        return if (high[0] < low[0]) null else FloatArray(2) { (low[it] + high[it]) / 2 }
    }
    /** An iris grows round its own middle; the bone it hangs on lies deeper and nearer to the nose. */
    private fun widen(much: Float) {
        if (abs(much - 1) < 1e-3f) return
        for ((node, c) in irises) { val o = node * 16
            for (k in 0..2) { world[o + 12 + k] += (1 - much) * (world[o + k] * c[0] + world[o + 4 + k] * c[1]); world[o + k] *= much; world[o + 4 + k] *= much } }
    }
    /** How much larger the figure is than an ordinary one. */
    val scale get() = span

    private fun spread() { for (i in model.order) spread(i) }
    private fun spread(i: Int) {
        Mat.compose(local, 0, place, i * 3, turn, i * 4, model.size, i * 3)
        val p = model.parent[i]
        if (p < 0) { local.copyInto(world, i * 16); for (k in 0..3) spun[i * 4 + k] = turn[i * 4 + k] }
        else { Mat.mul(world, i * 16, world, p * 16, local, 0); Rot.mul(spun, i * 4, spun, p * 4, turn, i * 4) }
    }

    /** A turn as the viewer sees it becomes a turn of this bone, whatever way its own axes point. */
    private fun bend(node: Int, x: Float, y: Float, z: Float, spin: Float = 0f) {
        // Version 0 looks the other way: the same movement seen from behind.
        if (model.first) Rot.euler(q, 0, x, y, z) else Rot.euler(q, 0, -x, y, -z)
        if (spin != 0f) { Rot.euler(r, 0, 0f, spin, 0f); Rot.mul(q, 0, r, 0, q.clone(), 0) }
        val p = model.parent[node]
        if (p >= 0) { Rot.inverse(r, 0, still, p * 4); Rot.mul(r, 0, r.clone(), 0, q, 0); Rot.mul(q, 0, r, 0, still, p * 4) }
        Rot.mul(turn, node * 4, q, 0, model.turn, node * 4)
    }

    private fun point(i: Int) = ArmPoint(world[i*16+12],world[i*16+13],world[i*16+14])
    /** Turns a bone in the world by what [q] holds, and everything that hangs on it. */
    private fun swing(node: Int) {
        Rot.mul(r,0,q,0,spun,node*4)
        val parent = model.parent[node]
        if (parent >= 0) {
            Rot.inverse(q,0,spun,parent*4)
            Rot.mul(turn,node*4,q,0,r,0)
        } else r.copyInto(turn,node*4)
        Rot.normalize(turn,node*4)
        spread()
    }
    /** Turns a bone so that [child] lies towards [end]. */
    private fun align(node: Int, child: Int, end: ArmPoint) {
        val a = (point(child)-point(node)).unit()
        val b = (end-point(node)).unit()
        Rot.between(q,0,a.x,a.y,a.z,b.x,b.y,b.z)
        swing(node)
    }

    /** A leg of the model: its bones, where its ankle is at rest, and the ends of its sole before and behind that. */
    private inner class Leg(val thigh: Int, val shin: Int, val foot: Int, val toes: Int?) {
        val ankle = point(foot); val upper = (point(shin)-point(thigh)).length(); val lower = (point(foot)-point(shin)).length()
        val tip = (if (toes == null) .16f*span else abs(point(toes).z-ankle.z)+.045f*span); val heel = -.05f*span
        /** Where the sole bends: the toes before it stay on the floor when the heel comes up. */
        val ball = if (toes == null) tip else abs(point(toes).z-ankle.z)*.88f; val toe = toes?.let { point(it) }
    }
    private val legs = listOf("left","right").map { side ->
        val b = model.bones; val thigh = b[side+"UpperLeg"]; val shin = b[side+"LowerLeg"]; val foot = b[side+"Foot"]
        if (thigh == null || shin == null || foot == null) null else Leg(thigh,shin,foot,b[side+"Toes"]).takeIf { it.upper > 1e-3f && it.lower > 1e-3f && it.ankle.y > 0f }
    }
    /**
     * The bones a skirt hangs on. Many files fasten them to the thighs, and a knee that comes up would lift the skirt with
     * it. Here they belong to the hips, where a skirt is worn, and give way to a thigh only a little; the thighs push
     * against the cloth from within, over their whole length.
     */
    private inner class Hem(val node: Int, val thigh: Int) {
        val turned = FloatArray(4).also { Rot.inverse(q,0,still,bones[Bone.HIPS.ordinal]*4); Rot.mul(it,0,q,0,still,node*4) }
        val at = back(bones[Bone.HIPS.ordinal],node)
    }
    /** Where [node] is, as [from] sees it. */
    private fun back(from: Int, node: Int): FloatArray { val d = point(node)-point(from); return back(from,d) }
    private fun back(from: Int, d: ArmPoint): FloatArray {
        val out = FloatArray(3)
        for (k in 0..2) { val o = from*16+k*4; val x = world[o]; val y = world[o+1]; val z = world[o+2]; out[k] = (d.x*x+d.y*y+d.z*z)/(x*x+y*y+z*z) }
        return out
    }
    private val hems = model.springs.mapNotNull { chain ->
        val worn = Bone.entries.map { bones[it.ordinal] }.toSet(); var node = chain.joints.first().node
        while (model.parent[node] >= 0 && model.parent[node] !in worn) node = model.parent[node]
        val thigh = model.parent[node]; if (thigh >= 0 && legs.any { it?.thigh == thigh }) Hem(node,thigh) else null
    }.distinctBy { it.node }
    private val springs = model.springs.map { Chain(it).also { c -> c.measure() } }
    private fun hang() {
        val hip = bones[Bone.HIPS.ordinal]; if (hems.isEmpty()) return
        for (h in hems) {
            Rot.mul(r,0,spun,hip*4,h.turned,0); Rot.inverse(q,0,spun,h.thigh*4); Rot.mul(turn,h.node*4,q,0,r,0)
            var dot = 0f; for (k in 0..3) dot += turn[h.node*4+k]*model.turn[h.node*4+k]
            for (k in 0..3) turn[h.node*4+k] = turn[h.node*4+k]*(1-GIVE)+model.turn[h.node*4+k]*GIVE*(if (dot < 0) -1 else 1)
            Rot.normalize(turn,h.node*4)
            fun along(k: Int) = world[hip*16+k]*h.at[0]+world[hip*16+4+k]*h.at[1]+world[hip*16+8+k]*h.at[2]+world[hip*16+12+k]
            back(h.thigh,ArmPoint(along(0),along(1),along(2))-point(h.thigh)).copyInto(place,h.node*3)
        }
        spread()
    }
    private var spunTo = 0f; private val hipAt = FloatArray(3)
    private var sunk = 0f; private val folds = FloatArray(2); private val toes = arrayOfNulls<ArmPoint>(2)
    /** Where each foot is over the floor: across, ahead, and how high. */
    val soles = FloatArray(6)
    /** Puts both feet where the pose wants them. Knees bend for it, and hips that are too high for both legs come down. */
    private fun steer(pose: VrmPose, seconds: Float) {
        val amount = pose.stand.coerceIn(0f,1f)
        if (amount < .001f || legs.any { it == null }) return
        val sign = if (model.first) 1f else -1f
        val goals = legs.mapIndexed { i, leg -> leg!!; val o = i*5
            val heel = pose.feet[o+3]; val way = pose.feet[o+4]; val c = cos(way); val s = sin(way)
            // On its toes or its heel a foot goes round that end of the sole, which stays on the floor.
            // Its first part bends the sole at the ball, as long as the toes have a floor under them.
            val end = if (heel > 0) leg.tip else leg.heel
            val near = 1-(pose.feet[o+1]/.04f).coerceIn(0f,1f).let { it*it*(3-2*it) }
            val fold = if (heel <= 0 || leg.toes == null || amount < .999f) 0f else FOLD*tanh(heel/FOLD)*near; val whole = heel-fold; folds[i] = fold
            val f0 = leg.ball-leg.ball*cos(fold)+leg.ankle.y*sin(fold); val y0 = leg.ball*sin(fold)+leg.ankle.y*cos(fold)
            fun place(across: Float, f: Float, y: Float): ArmPoint {
                val x = sign*across; val z = sign*leg.ankle.z+end+(f-end)*cos(whole)+y*sin(whole)
                return ArmPoint(sign*(x*c+z*s+pose.feet[o]*span), (end-f)*sin(whole)+y*cos(whole)+pose.feet[o+1]*span, sign*(z*c-x*s+pose.feet[o+2]*span))
            }
            leg.toe?.let { toes[i] = place(it.x,sign*(it.z-leg.ankle.z),it.y) }
            val goal = place(leg.ankle.x,f0,y0)
            point(leg.foot).let { it+(goal-it)*amount }
        }
        var low = -9f
        legs.forEachIndexed { i, leg -> val d = goals[i]-point(leg!!.thigh); val most = (leg.upper+leg.lower)*.996f
            low = max(low,-d.y-sqrt(max(0f,most*most-d.x*d.x-d.z*d.z))) }
        // Neither begins nor lets go with a jolt: knees give a little before a leg is straight, and hips that had to come down rise in their own time.
        val soft = .008f*span; low = (low+sqrt(low*low+soft*soft))/2; sunk = max(low,sunk+(low-sunk)*(1-exp(-7*seconds.coerceIn(0f,.1f)))); low = sunk*amount
        if (low > 1e-6f) { place[bones[Bone.HIPS.ordinal]*3+1] -= low; spread() }
        legs.forEachIndexed { i, leg -> leg!!; val o = i*5
            val off = (pose.feet[o+4]-pose.spin)*.6f*amount; val knee = pose.spin+off
            val root = point(leg.thigh)
            val (bend,end) = solveLeg(leg.upper,leg.lower,goals[i]-root,ArmPoint(sign*sin(knee),0f,sign*cos(knee))) ?: return@forEachIndexed
            Rot.euler(q,0,0f,off,0f); swing(leg.thigh)
            align(leg.thigh,leg.shin,root+bend); align(leg.shin,leg.foot,root+end)
            // The foot itself is turned as the pose says, whatever the leg above it does.
            Rot.euler(r,0,0f,pose.feet[o+4],0f); val tilt = FloatArray(4); Rot.euler(tilt,0,sign*pose.feet[o+3],0f,0f)
            Rot.mul(q,0,r,0,tilt,0); Rot.mul(tilt,0,q,0,still,leg.foot*4)
            if (amount < 1f) { var dot = 0f; for (k in 0..3) dot += tilt[k]*spun[leg.foot*4+k]; for (k in 0..3) tilt[k] = spun[leg.foot*4+k]*(1-amount)+tilt[k]*amount*(if (dot < 0) -1 else 1); Rot.normalize(tilt,0) }
            val parent = model.parent[leg.foot]; Rot.inverse(q,0,spun,parent*4); Rot.mul(turn,leg.foot*4,q,0,tilt,0); Rot.normalize(turn,leg.foot*4); spread()
            val toe = leg.toes; if (toe != null) {
                if (folds[i] < 1e-4f) { model.place.copyInto(place,toe*3,toe*3,toe*3+3); model.turn.copyInto(turn,toe*4,toe*4,toe*4+4) }
                else { back(leg.foot,toes[i]!!-point(leg.foot)).copyInto(place,toe*3)
                    Rot.euler(tilt,0,sign*(pose.feet[o+3]-folds[i]),0f,0f); val flat = FloatArray(4); Rot.mul(flat,0,r,0,tilt,0); Rot.mul(tilt,0,flat,0,still,toe*4); Rot.inverse(q,0,spun,leg.foot*4); Rot.mul(turn,toe*4,q,0,tilt,0); Rot.normalize(turn,toe*4) }
                spread() }
        }
        hang()
        legs.forEachIndexed { i, leg -> val a = point(leg!!.foot); val b = leg.toes?.let(::point) ?: a; soles[i*3] = (a.x+b.x)/2; soles[i*3+1] = (a.z+b.z)/2; soles[i*3+2] = min(a.y-leg.ankle.y,leg.toe?.let { b.y-it.y } ?: 9f).coerceAtLeast(0f) }
    }

    private fun reach(side: String, amount: Float) {
        if (amount <= .0001f) return
        val arm = model.bones[side+"UpperArm"] ?: return
        val fore = model.bones[side+"LowerArm"] ?: return
        val hand = model.bones[side+"Hand"] ?: return
        val root = point(arm)
        val wrist = point(hand)-root
        val sign = if (model.first) 1f else -1f
        val target = wrist + ArmPoint(-wrist.x*.55f,.048f*span,sign*.068f*span)*amount
        val solution = solveArm(point(fore)-root,wrist,target) ?: return
        align(arm,fore,root+solution.first)
        align(fore,hand,root+solution.second)
    }

    fun apply(pose: VrmPose, seconds: Float) {
        mien[0] = pose.blush; mien[1] = pose.tears; pose.tear.copyInto(mien, 2); puff = pose.puff; twist = pose.twist; lean?.let { it.brows = pose.browLean; it.mouth = pose.mouthLean }
        for (b in Bone.entries) { val node = bones[b.ordinal]; if (node >= 0 && b != Bone.LEFT_EYE && b != Bone.RIGHT_EYE) { val o = b.ordinal * 3; bend(node, pose.turns[o], pose.turns[o + 1], pose.turns[o + 2], if (b == Bone.HIPS) pose.spin else 0f) } }
        fingers.forEachIndexed { side, digits ->
            val sign = if (side == 0) -1f else 1f
            val grip = if (side == 0) pose.leftFingers else pose.rightFingers
            digits.forEachIndexed { digit, joints ->
                joints.forEachIndexed { joint, node ->
                    if (node >= 0) {
                        val curl = handJointCurl(grip, pose.fingerOffset[side * 15 + digit * 3 + joint], digit, joint)
                        val spread = if (joint == 0) pose.fingerSpread[side * 5 + digit] else 0f
                        // The thumb moves across the palm, rather than curling on the same axis as four fingers.
                        if (digit == 0) {
                            val opposition = if (joint < 2) pose.thumbOpposition[side] * (if (joint == 0) .75f else .3f) else 0f
                            bend(node, opposition, sign * spread, sign * curl)
                        } else bend(node, 0f, sign * spread, sign * curl)
                    }
                }
            }
        }
        val hip = bones[Bone.HIPS.ordinal]; place[hip * 3 + 1] = model.place[hip * 3 + 1] + pose.rise * span; place[hip * 3] = model.place[hip * 3] + (if (model.first) pose.shift else -pose.shift) * span; place[hip * 3 + 2] = model.place[hip * 3 + 2] + (if (model.first) pose.ahead else -pose.ahead) * span
        face(pose); spread(); steer(pose, seconds)
        reach("left", pose.reachWeight[0])
        reach("right", pose.reachWeight[1])
        val time = seconds.coerceIn(0f, .1f)
        val round = (pose.spin - spunTo).let { it - 2 * PI.toFloat() * round(it / (2 * PI.toFloat())) }; spunTo = pose.spin
        val hip3 = bones[Bone.HIPS.ordinal] * 16 + 12; val part = abs(sin(pose.spin / 2)) * CARRY
        if (rested && round != 0f) springs.forEach { it.carry(round, hipAt[0], hipAt[2], (world[hip3] - hipAt[0]) * part, (world[hip3 + 1] - hipAt[1]) * part, (world[hip3 + 2] - hipAt[2]) * part) }
        for (k in 0..2) hipAt[k] = world[hip3 + k]
        if (!rested) { springs.forEach { it.rest() }; repeat(90) { step(1 / 60f) }; rested = true }
        else { var left = time; while (left > 1e-4f) { val part = min(left, 1 / 60f); step(part); left -= part } }
        widen(pose.iris)
    }
    private fun step(seconds: Float) { felt += (gust - felt) * (1 - exp(-3 * seconds)); springs.forEach { it.step(seconds) } }
    /** After a long pause the hair hangs again instead of swinging from where it was. */
    fun settle() { rested = false }

    /** Where the eyes look, -1 to 1. */
    var lookLeft = 0f; private set
    var lookUp = 0f; private set

    private fun face(pose: VrmPose) {
        shapes.values.forEach { it.fill(0f) }
        // A smile that closes the eyes and a blink on top of it would push the lids through the face.
        var open = 1f; var free = 1f
        val fine = model.fine && pose.fine.isNotEmpty()
        val faces = if (fine) HashMap(pose.face).also { WHOLE.forEach(it::remove); it.putAll(pose.fine) } else pose.face
        // A wink that smiles, where the face has one: the lower lid comes up with it. It closes only what a smile of both eyes has left open.
        if (fine) for ((lid, smiling) in WINKS) if (smiling in model.expressions) faces.remove(lid)?.let { faces[smiling] = it * (1 - (faces["EYE_Joy"] ?: 0f).coerceIn(0f, 1f)) }
        for ((name, w) in faces) model.expressions[name]?.let { if (it.coversBlink) open -= w; if (it.coversMouth) free -= w }
        for ((name, weight) in faces) {
            val w = (weight * when (name) { "blink", "blinkLeft", "blinkRight" -> open.coerceIn(0f, 1f); "aa", "ih", "ou", "ee", "oh" -> free.coerceIn(0f, 1f); else -> 1f }).coerceIn(0f, 1f)
            if (w > .001f) show(name, w)
        }
        val g = model.gaze; val left = pose.lookLeft.coerceIn(-1f, 1f); val up = pose.lookUp.coerceIn(-1f, 1f); lookLeft = left; lookUp = up
        if (!g.bones) { if (left > 0) show("lookLeft", left) else show("lookRight", -left); if (up > 0) show("lookUp", up) else show("lookDown", -up); return }
        val radians = PI.toFloat() / 180; val pitch = -up * (if (up > 0) g.up else g.down) * radians
        val a = bones[Bone.LEFT_EYE.ordinal]; val b = bones[Bone.RIGHT_EYE.ordinal]
        if (a >= 0) bend(a, pitch, left * (if (left > 0) g.outer else g.inner) * radians, 0f)
        if (b >= 0) bend(b, pitch, left * (if (left > 0) g.inner else g.outer) * radians, 0f)
    }
    private companion object {
        /** Against the stiffness of hair, about .5: the strongest gust turns a lock by about ten degrees. */
        const val WIND = .10f
        /** As far as the sole of a shoe bends. */
        const val FOLD = .32f
        /** How much of a thigh's movement a skirt takes over. */
        const val GIVE = .45f
        /** How much of the way her hips go in a turn her skirt makes with them at once. */
        const val CARRY = .7f
        val WINKS = listOf("blinkLeft" to "EYE_Joy_L", "blinkRight" to "EYE_Joy_R")
        val WHOLE = setOf("happy", "sad", "surprised", "relaxed", "angry")
    }
    private fun show(name: String, weight: Float) { model.expressions[name]?.shapes?.forEach { s -> shapes[s.mesh]?.let { if (s.target in it.indices) it[s.target] += s.weight * weight } } }

    /** The matrices of a skin, ready for the vertex shader: 16 numbers a joint. */
    fun joints(skin: VrmSkin, out: FloatArray) { for (i in skin.joints.indices) Mat.mul(out, i * 16, world, skin.joints[i] * 16, skin.inverse, i * 16) }

    /** Hair and cloth: each joint is a weight on a stick that is pulled back to its place, falls, and stays out of the body. */
    private inner class Chain(val chain: VrmSpringChain) {
        private val count = chain.joints.size
        private val axis = FloatArray(count * 3); private val length = FloatArray(count); private val now = FloatArray(count * 3); private val before = FloatArray(count * 3)
        private val dir = FloatArray(3)
        private val own = model.springs.indexOf(chain) * 1.7
        private val push = FloatArray(3)
        /** Hair that is held back too much only follows; with less drag it comes late, goes past its place and hangs again. */
        private val loose = if (chain.airy && model.fine) .62f else 1f
        /** Cloth that hangs on a thigh meets all of it, not only the part the file has in mind. */
        private val within = legs.filterNotNull().filter { leg -> hems.any { h -> var i = chain.joints.first().node; while (i >= 0 && i != h.node) i = model.parent[i]; i == h.node && h.thigh == leg.thigh } }
            .map { leg -> VrmCollider(leg.thigh, FloatArray(3), FloatArray(3) { model.place[leg.shin*3+it]*.9f }, .088f*span) }

        fun measure() = chain.joints.forEachIndexed { i, j ->
            // The last joint has no child: an end seven hundredths of a metre further, as the format says.
            if (j.child >= 0) for (k in 0..2) axis[i * 3 + k] = model.place[j.child * 3 + k] * model.size[j.node * 3 + k]
            else { var n = 0f; for (k in 0..2) { axis[i * 3 + k] = model.place[j.node * 3 + k]; n += axis[i * 3 + k] * axis[i * 3 + k] }; if (n < 1e-12f) { axis[i * 3 + 1] = -1f; n = 1f }; for (k in 0..2) axis[i * 3 + k] *= .07f / sqrt(n) }
            var n = 0f; for (k in 0..2) n += axis[i * 3 + k] * axis[i * 3 + k]; n = sqrt(n)
            length[i] = n; if (n > 1e-6f) for (k in 0..2) axis[i * 3 + k] /= n
        }
        private fun aim(i: Int, j: VrmJoint) {
            val p = model.parent[j.node]
            if (p < 0) for (k in 0..3) q[k] = model.turn[j.node * 4 + k] else Rot.mul(q, 0, spun, p * 4, model.turn, j.node * 4)
            Rot.turn(dir, 0, q, 0, axis[i * 3], axis[i * 3 + 1], axis[i * 3 + 2])
        }
        fun rest() = chain.joints.forEachIndexed { i, j -> turnBack(j.node); aim(i, j); for (k in 0..2) { now[i * 3 + k] = world[j.node * 16 + 12 + k] + dir[k] * length[i]; before[i * 3 + k] = now[i * 3 + k] } }
        private fun turnBack(node: Int) { for (k in 0..3) turn[node * 4 + k] = model.turn[node * 4 + k]; spread(node) }

        /** A gust leans on hair and cloth and shakes them a little, each lock in its own time. */
        private fun feel() {
            push.fill(0f); if (felt < 1e-3f || !chain.airy) return
            // Hair gives way to a breath at once and to a storm less and less, so her face stays free.
            val force = WIND * felt / (1 + .45f * felt)
            val side = force * (1 + .45 * sin(air * 2.6 + own)).toFloat()
            // Version 0 is seen from the other side.
            push[0] = if (model.first) side else -side
            push[1] = force * .30f * sin(air * 2.2 + own * 1.3).toFloat()
            push[2] = force * .25f * sin(air * 1.7 + own * .7).toFloat()
        }
        /** The skirt goes round with her in a turn: left behind it would open on the side it comes from. */
        fun carry(way: Float, x: Float, z: Float, mx: Float, my: Float, mz: Float) {
            if (within.isEmpty()) return; val c = cos(way); val s = sin(way)
            for (a in listOf(now, before)) for (i in 0 until count) { val dx = a[i * 3] - x; val dz = a[i * 3 + 2] - z; a[i * 3] = x + c * dx + s * dz + mx; a[i * 3 + 1] += my; a[i * 3 + 2] = z - s * dx + c * dz + mz }
        }
        fun step(seconds: Float) {
            feel()
            for (i in 0 until count) {
                val j = chain.joints[i]; if (length[i] < 1e-6f) continue
                turnBack(j.node); aim(i, j)
                val x = world[j.node * 16 + 12]; val y = world[j.node * 16 + 13]; val z = world[j.node * 16 + 14]
                for (k in 0..2) { val a = i * 3 + k; v[k] = now[a] + (now[a] - before[a]) * (1 - j.drag * loose) + dir[k] * j.stiffness * seconds + (j.gravity[k] + push[k]) * seconds }
                hold(x, y, z, length[i])
                for (c in chain.colliders) keepOut(c, j.radius, x, y, z, length[i])
                for (c in within) keepOut(c, j.radius, x, y, z, length[i])
                for (k in 0..2) { before[i * 3 + k] = now[i * 3 + k]; now[i * 3 + k] = v[k] }
                Rot.between(r, 0, dir[0], dir[1], dir[2], (v[0] - x) / length[i], (v[1] - y) / length[i], (v[2] - z) / length[i])
                // World turn of the joint, brought back into the space of its parent.
                Rot.mul(q, 0, r, 0, q.clone(), 0)
                val p = model.parent[j.node]
                if (p >= 0) { Rot.inverse(r, 0, spun, p * 4); Rot.mul(turn, j.node * 4, r, 0, q, 0) } else q.copyInto(turn, j.node * 4)
                Rot.normalize(turn, j.node * 4); spread(j.node)
            }
            // What hangs on the last joint moves with it.
            chain.joints.last().child.let { if (it >= 0) spread(it) }
        }
        private fun hold(x: Float, y: Float, z: Float, length: Float) {
            val dx = v[0] - x; val dy = v[1] - y; val dz = v[2] - z; val d = sqrt(dx * dx + dy * dy + dz * dz)
            val s = if (d < 1e-7f) 0f else length / d
            if (s == 0f) { v[0] = x + dir[0] * length; v[1] = y + dir[1] * length; v[2] = z + dir[2] * length } else { v[0] = x + dx * s; v[1] = y + dy * s; v[2] = z + dz * s }
        }
        private fun point(node: Int, o: FloatArray, axis: Int) = world[node * 16 + axis] * o[0] + world[node * 16 + 4 + axis] * o[1] + world[node * 16 + 8 + axis] * o[2] + world[node * 16 + 12 + axis]
        private fun keepOut(c: VrmCollider, radius: Float, x: Float, y: Float, z: Float, length: Float) {
            var cx = point(c.node, c.from, 0); var cy = point(c.node, c.from, 1); var cz = point(c.node, c.from, 2)
            c.to?.let { t ->
                val ex = point(c.node, t, 0) - cx; val ey = point(c.node, t, 1) - cy; val ez = point(c.node, t, 2) - cz; val e = ex * ex + ey * ey + ez * ez
                val s = if (e < 1e-9f) 0f else (((v[0] - cx) * ex + (v[1] - cy) * ey + (v[2] - cz) * ez) / e).coerceIn(0f, 1f); cx += ex * s; cy += ey * s; cz += ez * s
            }
            val reach = c.radius + radius; val dx = v[0] - cx; val dy = v[1] - cy; val dz = v[2] - cz; val d = dx * dx + dy * dy + dz * dz
            if (d >= reach * reach || d < 1e-10f) return
            val s = reach / sqrt(d); v[0] = cx + dx * s; v[1] = cy + dy * s; v[2] = cz + dz * s
            hold(x, y, z, length)
        }
    }
}
