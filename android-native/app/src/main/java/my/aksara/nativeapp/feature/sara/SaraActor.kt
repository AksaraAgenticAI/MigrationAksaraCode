package my.aksara.nativeapp.feature.sara

import kotlin.math.*
import kotlin.random.Random

/** What a sentence feels like, for the face only. */
internal enum class Mood { CALM, HAPPY, SAD, SURPRISED, THINKING }

/**
 * Sara's own behaviour: she breathes, blinks, looks at the person, listens with her head to one side, moves her hands to
 * what she says and sways to music. Her body is one chain: weight on one leg tilts the hips, the back answers, the chest
 * and neck share every turn of the head, and arms hang from it with a weight of their own. Every movement goes through a spring of its own, so nothing starts or stops with a
 * jerk, and none is fast: a head that hurries behind text makes a reader dizzy.
 */
internal class SaraActor(seed: Int = 7) {
    private val random = Random(seed)
    // What happens around her; written from other threads and read once a frame.
    @Volatile var listening = false
    @Volatile var speaking = false
    @Volatile var thinking = false
    @Volatile var music = false
    /** Her words are a song: she sways with it and her hands take their time. */
    @Volatile var singing = false
    /** What the song asks for, where it is now in beats (NaN: not known) and how strong it is there. */
    @Volatile var dance = Dance.GROOVE
    @Volatile var beat = Double.NaN
    @Volatile var strength = .6f
    /** 0 in a verse of the song and 1 in a chorus; NaN when it is not known. */
    @Volatile var part = Float.NaN
    @Volatile var mood = Mood.CALM
    /** There is room to show the whole of her, and somebody who wants to see her face now. */
    @Volatile var room = false
    @Volatile var near = false
    /** How much of her is seen: 0 down to the waist, 1 the whole of her. The camera goes there and back without haste. */
    @Volatile var wide = 0f; private set
    /** The rest of the camera: how close it has come to her face (0 to 1), how far round her it stands in radians, and how many metres it follows her to the side. */
    @Volatile var close = 0f; private set
    @Volatile var orbit = 0f; private set
    @Volatile var pan = 0f; private set
    private var round = 0f; private var follow = 0f; private var closeSpeed = 0f; private var orbitSpeed = 0f; private var panSpeed = 0f; private var visit = -9.0; private var angle = 0f; private var angleAt = 0.0; private var hears = false; private var hearsUntil = 0.0
    private var wideSpeed = 0f; private var far = false; private var farAt = -9.0; private var nearAt = -9.0
    /** How loud she speaks, 0 to 1. */
    @Volatile var level = 0f
    /** a, i, u, e, o: the shape of the mouth. */
    val mouth = FloatArray(5)
    /** A finger on the picture: -1 to 1 to the viewer's right and up; NaN when there is none. */
    @Volatile var fingerX = Float.NaN
    @Volatile var fingerY = Float.NaN

    /** The colour that the song's cover throws on her, or null for plain light. */
    @Volatile var cover: FloatArray? = null
    /** That light as it is now: one song's colour melts into the next one's. */
    val tint = floatArrayOf(1f, 1f, 1f)

    val pose = VrmPose()
    private var time = 0.0
    private val idleRandom = Random(seed xor 19317)
    private var idleAt = 3.6
    private var idleSide = 0
    private var idleLength = 3.8
    private val goal = FloatArray(Bone.entries.size * 3); private val speed = FloatArray(goal.size); private val at = FloatArray(goal.size)
    private val fingerGoal = floatArrayOf(.25f, .25f); private val fingerAt = floatArrayOf(.25f, .25f)
    private val handMotion = SaraHandMotion()
    private val lips = FloatArray(5); private val feel = FloatArray(4)
    private var blinkAt = 1.8; private var blink = -1.0; private var twice = false
    private val attention = Attention()
    private val mien = SaraMien(Random(seed xor 5077))
    private var glanceAt = 2.0; private var glanceX = 0f; private var glanceY = 0f; private var eyeX = 0f; private var eyeY = 0f
    private var gesture = 0; private var gestureUntil = 0.0; private var gestureAt = .3; private var lastGesture = 0
    private var side = 1f; private var sideAt = 0.0
    /** How much she dances, 0 to 1. */
    @Volatile var sway = 0f; private set
    private var tense = 0f; private var air = 0.0; private var swaySpeed = 0f; private var song = 0f
    private var heard = 0f; private var touched = 0f
    private val dancing = SaraDance(seed)
    /** Both arms as pendulums, sideways and forward: they want to hang straight whatever the body does, and arrive late. */
    private val hang = FloatArray(2); private val hangSpeed = FloatArray(2)
    private val hum = FloatArray(16) { random.nextFloat() * 6.28f }

    private var dream = -1.0; private var dreamAt = 5.0
    /** What she felt before she grew calm; it goes slowly. */
    private var left = Mood.CALM; private var leftAt = -99.0
    private var felt = Mood.CALM; private var feltAt = -9.0; private var brow = 0f; private var browAt = 0.0
    private val wanted = HashMap<String, Float>()
    /** Where her weight is: how much a stance of her own carries it, how far the hips show it, and when she takes the next. */
    private val footRandom = Random(seed xor 5_077); private var placed = 0f; private var hip = 0f; private var stanceAt = 1.5; private var stoodAt = -9.0; private var riseAt = -9.0; private var riseFor = 0f; private var crouch = 0f
    /** How she stands now. */
    val feetNow get() = dancing.feet.stance
    private var arms = Arms.LOOSE; private var touching = false; private var back = false; private var roundAt = -9.0
    private var covered = 0f; private val kick = FloatArray(4); private val kickSpeed = FloatArray(4)
    private var weeps = 0f; private var tearAt = 0.0
    private var nodAt = 2.5; private var nodding = -1.0
    private var dartX = 0f; private var dartY = 0f; private var dartAt = 0.0

    init { stand(); goal.copyInto(at) }
    private fun goal(b: Bone, x: Float, y: Float, z: Float) { val o = b.ordinal * 3; goal[o] = x; goal[o + 1] = y; goal[o + 2] = z }
    private fun lean(b: Bone, x: Float, y: Float, z: Float) { val o = b.ordinal * 3; goal[o] += x; goal[o + 1] += y; goal[o + 2] += z }
    private fun sum(axis: Int, to: Bone) = (0..to.ordinal).sumOf { at[it * 3 + axis].toDouble() }.toFloat()
    private fun stand() {
        goal.fill(0f)
        settleArms()
        fingerGoal[0] = .25f; fingerGoal[1] = .25f
    }
    private fun settleArms() {
        goal(Bone.LEFT_ARM, -.05f, 0f, -1.27f); goal(Bone.RIGHT_ARM, -.05f, 0f, 1.27f)
        goal(Bone.LEFT_FOREARM, 0f, -.28f, -.1f); goal(Bone.RIGHT_FOREARM, 0f, .28f, .1f); goal(Bone.LEFT_HAND, 0f, 0f, 0f); goal(Bone.RIGHT_HAND, 0f, 0f, 0f)
    }
    /** A raised hand is held a little open beside the shoulder; [much] is how high. */
    private fun raise(left: Boolean, much: Float) {
        val s = if (left) -1f else 1f
        goal(if (left) Bone.LEFT_ARM else Bone.RIGHT_ARM, -.12f * much, s * .5f * much, s * (1.27f - .17f * much))
        goal(if (left) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM, -.2f * much, s * (.28f + 1.72f * much), s * (.1f - .42f * much))
        goal(if (left) Bone.LEFT_HAND else Bone.RIGHT_HAND, .1f * much, -s * .18f * much, -s * .12f * much)
        // The shoulder lifts with the arm and brings the chest a little with it.
        goal(if (left) Bone.LEFT_SHOULDER else Bone.RIGHT_SHOULDER, 0f, s * .1f * much, -s * .1f * much)
        lean(Bone.CHEST, 0f, s * .045f * much, 0f); lean(Bone.UPPER_CHEST, 0f, s * .035f * much, s * .025f * much)
        fingerGoal[if (left) 0 else 1] = .12f
    }

    /** An open palm held out low: "here is how it is". */
    private fun offer(left: Boolean, much: Float) {
        val s = if (left) -1f else 1f
        goal(if (left) Bone.LEFT_ARM else Bone.RIGHT_ARM, -.1f * much, s * .42f * much, s * 1.27f)
        goal(if (left) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM, -.55f * much, s * (.28f + 1.3f * much), s * (.1f - .1f * much))
        goal(if (left) Bone.LEFT_HAND else Bone.RIGHT_HAND, -1.15f * much, 0f, s * .1f * much)
        lean(Bone.CHEST, -.012f * much, 0f, 0f); lean(if (left) Bone.LEFT_SHOULDER else Bone.RIGHT_SHOULDER, 0f, s * .06f * much, -s * .04f * much)
        fingerGoal[if (left) 0 else 1] = .1f
    }
    /** A hand laid on the chest. */
    private fun heart(left: Boolean) {
        val s = if (left) -1f else 1f
        goal(if (left) Bone.LEFT_ARM else Bone.RIGHT_ARM, .1f, s * .3f, s * 1.16f)
        goal(if (left) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM, .1f, s * 2.3f, s * -.2f)
        goal(if (left) Bone.LEFT_HAND else Bone.RIGHT_HAND, 0f, s * .1f, 0f)
        lean(if (left) Bone.LEFT_SHOULDER else Bone.RIGHT_SHOULDER, 0f, s * .1f, -s * .05f)
        fingerGoal[if (left) 0 else 1] = .16f
    }

    /** One arm as her dance holds it: [a] is for the right arm and mirrored (see SaraDance.arm). */
    private fun hold(left: Boolean, a: FloatArray) {
        val s = if (left) -1f else 1f
        lean(if (left) Bone.LEFT_ARM else Bone.RIGHT_ARM, a[0], s * a[1], s * a[2]); lean(if (left) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM, a[3], s * a[4], s * a[5]); lean(if (left) Bone.LEFT_HAND else Bone.RIGHT_HAND, a[6], s * a[7], s * a[8])
        fingerGoal[if (left) 0 else 1] = .17f
    }

    /** One frame. [seconds] is what has passed since the last one. */
    fun advance(seconds: Float): VrmPose {
        val dt = seconds.coerceIn(0f, .1f); time += dt
        fun ease(now: Float, to: Float, rate: Float) = now + (to - now) * (1 - exp(-rate * dt))
        // A song takes hold of her and lets her go slowly at first, and not before her last word is over.
        run { val to = if (music && (singing || !speaking && heard < .02f) && !listening && !thinking) 1f else 0f; val w = 2.2f; val e = exp(-w * dt); val d = sway - to; val c = swaySpeed + w * d; sway = (to + (d + c * dt) * e).coerceIn(0f, 1f); swaySpeed = (swaySpeed - w * c * dt) * e }
        song = ease(song, if (singing) 1f else 0f, 4f); heard = ease(heard, if (speaking) level else 0f, 5f)
        val shine = cover; for (i in 0..2) tint[i] = ease(tint[i], shine?.get(i) ?: 1f, .9f)
        // Read once: the finger moves on another thread.
        val fx = fingerX; val fy = fingerY; val touch = fx.isFinite() && fy.isFinite()
        val toX = if (touch) fx.coerceIn(-1f, 1f) else 0f; val toY = if (touch) fy.coerceIn(-1f, 1f) else 0f
        touching = touch; attention.step(dt, touch, toX, toY); touched = ease(touched, if (touch) 1f else 0f, 4f)
        dancing.advance(dt, sway, dance, beat, strength, part, mood, touch, wide, far)
        // A Voice Chat that is quiet still listens, but nobody speaks: then she is at rest.
        if (listening && (near || !room)) hearsUntil = time + 3; hears = listening && time < hearsUntil
        camera(dt, touch)
        mien.step(dt, time, sway < .3f && (thinking || mood == Mood.CALM || mood == Mood.HAPPY), speaking, hears, thinking, touch, mood == Mood.HAPPY)
        stand()
        ground(dt)
        hands()
        // Offset the hands in time. Leave quiet pauses and yield to real cues.
        if (speaking || hears || thinking || music || touch || mien.hold != null || arms != Arms.LOOSE) idleAt = time + 3.6
        if (time >= idleAt + idleLength) {
            idleAt = time + 3.0 + idleRandom.nextDouble()*5.5
            idleLength = 3.2 + idleRandom.nextDouble()*2.3
            idleSide = 1-idleSide
        }
        val phase = ((time-idleAt)/idleLength).toFloat()
        val idle = smooth(phase*3f)*smooth((1f-phase)*2.8f)
        for (i in 0..1) {
            val lift = if (i == idleSide) idle else 0f
            pose.reachWeight[i] = ease(pose.reachWeight[i], lift, 6f)
            if (lift > 0f) {
                val sign = if (i == 0) -1f else 1f
                lean(if (i == 0) Bone.LEFT_SHOULDER else Bone.RIGHT_SHOULDER,0f,sign*.055f*lift,-sign*.045f*lift)
                lean(if (i == 0) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM,-.09f*lift,sign*.72f*lift,-sign*.08f*lift)
                lean(if (i == 0) Bone.LEFT_HAND else Bone.RIGHT_HAND,-.28f*lift,sign*.16f*lift,sign*.12f*lift)
                lean(Bone.CHEST, .014f*lift,sign*.04f*lift,0f)
                fingerGoal[i] -= .15f*lift
            }
        }
        // The head: to one side when she listens, away and up when she thinks, a small nod with her own words.
        val nod = sin(time * 2.1).toFloat() * .035f * heard * (1 - .6f * song)
        val headX = when { thinking -> -.09f; hears -> .035f; mood == Mood.SAD -> .1f; else -> 0f } + nod + mien[Look.TENDER] * .05f + mien.away * .07f - mien[Look.BRIGHT] * .045f - mien[Look.LAUGH] * .08f - mien[Look.TEASE] * .05f + mien[Look.POUT] * .06f
        val headY = if (thinking) side * .16f else attention.x * .22f + (if (touch) 0f else glanceX * .1f + mien.away * mien.side * .13f) - orbit * .45f
        val headZ = when { hears -> side * .12f; thinking -> side * .06f; mood == Mood.HAPPY -> side * .07f; else -> side * .02f } +
            mien.side * (.03f * mien[Look.SMILE] + .11f * mien[Look.CURIOUS] + .07f * mien[Look.TENDER] + .05f * mien[Look.SHY] + .07f * mien[Look.PUZZLED] + .1f * mien[Look.TEASE] + .09f * mien[Look.WINK] + .05f * mien[Look.LAUGH])
        // Somebody who listens nods now and then, once and a little again.
        if (hears && nodding < 0 && time > nodAt) { nodding = time; nodAt = time + 4 + random.nextDouble() * 4.5 }
        val yes = if (nodding < 0) 0f else { val t = (time - nodding).toFloat(); if (t > 2.2f) nodding = -1.0; sin(t / 2.2f * 2 * PI.toFloat() * 1.5f).let { it * it } * .075f * (1 - t / 2.2f).coerceAtLeast(0f) }
        // A feeling is in the back and the shoulders too.
        val start = exp(-(time - feltAt) / 1.4).toFloat()
        when (mood) {
            Mood.SAD -> { lean(Bone.SPINE, .03f, 0f, 0f); lean(Bone.CHEST, .045f, 0f, 0f); lean(Bone.LEFT_SHOULDER, 0f, -.04f, -.05f); lean(Bone.RIGHT_SHOULDER, 0f, .04f, .05f) }
            Mood.SURPRISED -> { val s = .4f + .6f * start; lean(Bone.CHEST, -.05f * s, 0f, 0f); lean(Bone.LEFT_SHOULDER, 0f, 0f, .07f * s); lean(Bone.RIGHT_SHOULDER, 0f, 0f, -.07f * s) }
            Mood.HAPPY -> { val s = .5f + .5f * start; lean(Bone.CHEST, -.025f * s, 0f, 0f); lean(Bone.LEFT_SHOULDER, 0f, 0f, .035f * s); lean(Bone.RIGHT_SHOULDER, 0f, 0f, -.035f * s) }
            else -> Unit
        }
        // So are the small looks: shy shoulders close, a bright one opens the chest, and she leans towards what makes her curious.
        val open = mien[Look.BRIGHT] + mien[Look.LAUGH] - mien.away; val chuckle = mien[Look.LAUGH] * .014f * sin(time * 20).toFloat()
        lean(Bone.CHEST, -.03f * open + .03f * mien[Look.CURIOUS], mien.away * mien.side * .04f, 0f)
        lean(Bone.LEFT_SHOULDER, 0f, -.04f * mien.away, .035f * (mien[Look.BRIGHT] + mien.away) + chuckle); lean(Bone.RIGHT_SHOULDER, 0f, .04f * mien.away, -.035f * (mien[Look.BRIGHT] + mien.away) - chuckle)
        // What makes her tense draws her shoulders up and closes her hands a little.
        tense = ease(tense, (mien[Look.NERVOUS] + mien[Look.GRIT] + .6f * mien[Look.WOW] + .3f * mien[Look.POUT]).coerceAtMost(1f), 2.5f)
        air += dt * (1 + .30 * tense + (if (mood == Mood.HAPPY) .12 else if (mood == Mood.SAD) -.15 else 0.0))
        lean(Bone.LEFT_SHOULDER, 0f, 0f, .06f * tense); lean(Bone.RIGHT_SHOULDER, 0f, 0f, -.06f * tense); for (i in 0..1) fingerGoal[i] += .14f * tense
        val tilt = headX + yes - attention.y * .09f
        // The whole back takes its share of that turn, most of it near the head.
        for (i in SHARE.indices) lean(SPINE[i], tilt * SHARE[i][0], headY * SHARE[i][1], headZ * SHARE[i][2])
        // Weight on one leg: that hip comes up, the back bends the other way and the shoulders level out.
        val rest = side * (1 - .6f * sway) * (1 + 3.2f * hip)
        lean(Bone.HIPS, 0f, rest * .03f, rest * .04f); lean(Bone.SPINE, if (listening) .025f else 0f, -rest * .012f, -rest * .035f)
        lean(Bone.CHEST, 0f, -rest * .012f, -rest * .026f); lean(Bone.NECK, 0f, 0f, rest * .020f)
        settle(dt)
        for (i in at.indices) pose.turns[i] = at[i]
        fun drift(k: Int, period: Double) = (sin(time * 2 * PI / period + hum[k]) * .65 + sin(time * 2 * PI / (period * .59) + hum[(k + 5) % 16]) * .35).toFloat()
        // Breath rises from the belly into the shoulders: quicker when she is tense or glad, slower when she is sad.
        fun breath(late: Double) = sin((air - late) * 2 * PI / 3.9).toFloat() * (1 + .35f * tense)
        val talk = heard * (1 - .5f * song)
        pose.add(Bone.HIPS, 0f, drift(0, 11.0) * .03f, drift(1, 8.3) * .014f)
        pose.add(Bone.SPINE, breath(0.0) * .012f + drift(6, 9.7) * .01f, drift(2, 9.1) * .022f, -drift(1, 8.3) * .012f)
        pose.add(Bone.CHEST, -breath(.15) * .022f + talk * drift(7, 3.1) * .02f, drift(8, 7.3) * .018f + talk * drift(9, 3.7) * .03f, 0f)
        pose.add(Bone.UPPER_CHEST, -breath(.25) * .012f, 0f, drift(10, 6.1) * .01f)
        pose.add(Bone.NECK, breath(.3) * .012f + drift(3, 6.7) * .012f, drift(11, 8.9) * .02f, drift(12, 7.7) * .014f)
        pose.add(Bone.HEAD, breath(.4) * .008f + drift(3, 6.7) * .008f, drift(4, 7.9) * .02f, drift(5, 10.3) * .012f)
        pose.shift = 0f; pose.ahead = 0f; pose.rise = breath(0.0) * .0012f - crouch
        dancing.body(pose, sway)
        val shrug = breath(.3) * .022f + talk * .02f
        pose.add(Bone.LEFT_SHOULDER, 0f, drift(13, 9.3) * .015f, shrug); pose.add(Bone.RIGHT_SHOULDER, 0f, drift(14, 8.1) * .015f, -shrug)
        val o = pose.turns; fun body(axis: Int) = (0..Bone.UPPER_CHEST.ordinal).sumOf { o[it * 3 + axis].toDouble() }.toFloat()
        pendulum(0, -body(2), dt); pendulum(1, -body(0), dt)
        val late = hang[0] + body(2); val lateX = hang[1] + body(0)
        pose.add(Bone.LEFT_ARM, hang[1] + drift(13, 7.1) * .025f, 0f, hang[0] + drift(14, 9.9) * .02f); pose.add(Bone.RIGHT_ARM, hang[1] + drift(15, 8.7) * .025f, 0f, hang[0] + drift(12, 11.3) * .02f)
        pose.add(Bone.LEFT_FOREARM, lateX * .7f, drift(10, 6.3) * .04f, late * .7f); pose.add(Bone.RIGHT_FOREARM, lateX * .7f, drift(11, 7.9) * .04f, late * .7f)
        // A raised hand marks the stress of the words.
        val mark = talk * sin(time * 2 * PI / 1.7).toFloat()
        for ((arm, sign) in listOf(Bone.LEFT_FOREARM to -1f, Bone.RIGHT_FOREARM to 1f)) { val up = ((abs(at[arm.ordinal * 3 + 1]) - .4f) / 1.2f).coerceIn(0f, 1f); pose.add(arm, mark * .1f * up, sign * mark * .09f * up, 0f) }
        pose.add(Bone.LEFT_HAND, drift(9, 5.3) * .04f, 0f, late * .9f + drift(8, 6.9) * .03f); pose.add(Bone.RIGHT_HAND, drift(7, 6.1) * .04f, 0f, late * .9f + drift(6, 5.7) * .03f)
        // The hips move over the standing leg and the feet stay where they are.
        val whole = (at[Bone.HIPS.ordinal * 3 + 2] / .04f).coerceIn(-1f, 1f); val on = whole * (1 - placed); pose.shift += on * .014f + whole * hip * .012f
        // Balance: while her back still leans the way of the last stance, her hips go as far to the other side.
        fun roll(b: Bone) = at[b.ordinal * 3 + 2]
        pose.shift += .8f * placed * (.22f * roll(Bone.HIPS) + .17f * roll(Bone.SPINE) + .10f * roll(Bone.CHEST))
        dancing.stand(pose, on * (1 - sway))
        for (b in listOf(Bone.LEFT_THIGH, Bone.RIGHT_THIGH)) pose.add(b, 0f, -o[1], -o[2] - pose.shift / LEG)
        pose.leftFingers = fingerAt[0]; pose.rightFingers = fingerAt[1]
        dancing.release(pose)
        // A look takes her head and chest along on a loose spring, which swings past its place and comes back.
        KICK.getValue(mien.now).let { k -> val p = if (sway > .3f || speaking || music && !hears && !thinking) 0f else mien.push * (if (hears || thinking || touch) .5f else 1f)
            for (i in 0..3) { val to = if (i == 1 && touch) 0f else p * k[i] * (if (i == 1 || i == 2) mien.side else 1f); var left = dt
                while (left > 1e-5f) { val h = min(left, 1 / 120f); kickSpeed[i] += ((to - kick[i]) * 38f - kickSpeed[i] * 5.9f) * h; kick[i] += kickSpeed[i] * h; left -= h } } }
        pose.add(Bone.NECK, kick[0] * .4f, kick[1] * .4f, kick[2] * .4f); pose.add(Bone.HEAD, kick[0] * .6f, kick[1] * .6f, kick[2] * .6f); pose.add(Bone.UPPER_CHEST, kick[3], kick[1] * .15f, kick[2] * .12f)
        for (i in 0..1) {
            val active = (abs(at[(if (i == 0) Bone.LEFT_FOREARM else Bone.RIGHT_FOREARM).ordinal * 3 + 1]) - .28f).coerceIn(0f, 1f)
            handMotion.advance(pose, i, dt, time, active, talk, thinking && i == 1, listening, gesture == 5)
            val sign = if (i == 0) -1f else 1f
            // Forearm leads and the wrist trails a spoken phrase instead of holding a fixed paddle.
            val pulse = (sin(time * 3.1 - i * .8) * .65 + sin(time * 5.3 - i) * .35).toFloat()
            pose.add(if (i == 0) Bone.LEFT_HAND else Bone.RIGHT_HAND,
                active * (.095f * pulse + .10f * talk * mark),
                sign * active * (.13f * pulse + .09f * talk),
                sign * active * .08f * drift(8+i, 2.7+i*.4))
        }
        // Words said to her come first: a hand that greets or thinks is not pulled away by the music.
        dancing.arms(pose, sway * (1 - smooth(touched)))
        // A hold that fades and a dance that begins add up: an elbow stops where an arm meets itself.
        for (b in listOf(Bone.LEFT_FOREARM, Bone.RIGHT_FOREARM)) { val i = b.ordinal * 3 + 1; val x = pose.turns[i]; val over = abs(x) - ELBOW; if (over > 0) pose.turns[i] = (if (x < 0) -1 else 1) * (ELBOW + .2f * tanh(over / .2f)) }
        eyes(dt, touch, toX, toY); face(dt)
        return pose
    }

    /**
     * What carries her while no song does. Seen from near she only leans from one leg to the other. Seen whole she takes up
     * a stance, keeps it for a while and steps into the next; what passes over her face goes down to her feet.
     */
    private fun ground(dt: Float) {
        val feet = dancing.feet; val whole = wide > .6f && sway < .05f
        fun slow(now: Float, to: Float, rate: Float) = now + (to - now) * (1 - exp(-rate * dt))
        if (!whole && feet.stance == Stance.EVEN) { if (time > sideAt) { side = -side; sideAt = time + 5 + random.nextDouble() * 5 }; if (sway > .05f) stanceAt = time + 7 }
        if (sway > .05f) { feet.stance = Stance.EVEN; arms = Arms.LOOSE }
        if (whole) {
            val felt = if (mien.began && time > stoodAt + 3) LOOKS[mien.now] else null
            val sad = mood == Mood.SAD && feet.stance != Stance.CLOSE && feet.stance != Stance.BEHIND
            if (felt != null && footRandom.nextFloat() < .75f || sad || time > stanceAt) {
                val some = if (sad) SORRY else felt ?: if (thinking) PONDERING else STANCES
                var next = some[footRandom.nextInt(some.size)]; if (next == feet.stance && some.size > 1) next = some[(some.indexOf(next) + 1) % some.size]
                // Her free foot is the one on the side where she looks, as a rule.
                if (footRandom.nextFloat() < .6f) side = -side
                feet.stance = next; feet.way = side; arms = ARMS.getValue(next).let { it[footRandom.nextInt(it.size)] }; stoodAt = time; stanceAt = time + 5.5 + footRandom.nextDouble() * 6
            }
            if (mien.began) when (mien.now) {
                Look.BRIGHT, Look.LAUGH, Look.WOW, Look.YAWN -> if (footRandom.nextFloat() < .7f) { riseAt = time + .1; riseFor = if (mien.now == Look.YAWN) 1.5f else .25f }
                Look.POUT, Look.GRIT -> feet.stamp = footRandom.nextFloat() < .7f
                else -> Unit
            }
        }
        placed = slow(placed, if (feet.stance == Stance.EVEN) 0f else 1f, 1.5f); hip = slow(hip, if (sway > .05f) 0f else feet.stance.hip * wide, 2f)
        // Up on her toes: her knees give a little before it.
        val t = (time - riseAt).toFloat(); feet.high = if (t > riseFor + 1.4f) 0f else smooth((t - .25f) / .45f) * (1 - smooth((t - .7f - riseFor) / .6f)) * (1 - sway)
        crouch = if (t > .8f) 0f else .014f * sin(PI.toFloat() * smooth(t / .5f))
        val shy = mien[Look.SHY] + mien[Look.NERVOUS]; val waits = mien[Look.POUT] + mien[Look.TEASE] + .7f * (if (thinking) 1f else 0f)
        feet.swivel = slow(feet.swivel, wide * .30f * shy.coerceAtMost(1f) * sin(time * 2.3).toFloat(), 5f)
        // Toes that tap, three times and then a pause.
        val p = time * 1.9 % 6; feet.tap = slow(feet.tap, if (p < 3) wide * .26f * waits.coerceAtMost(1f) * sin(PI * (p % 1)).toFloat() else 0f, 14f)
    }

    /** In a song the whole of her is seen in a chorus and while she turns; otherwise when nobody has spoken for a while. */
    private fun camera(dt: Float, touch: Boolean) {
        if (near || speaking && !singing || thinking) nearAt = time
        // At rest it comes to her now and then for a look, and goes back.
        if (far && sway < .1f && !music && !touch && time - farAt > 14) { visit = time; mien.invite(time + .8) }
        val visits = time - visit < 8 && !music
        val want = room && (if (sway > .5f) dancing.open else !music && time - nearAt > 5 && !visits)
        // Not to and fro: each view stays a while, but a word brings her closer at once.
        if (want != far && (time - farAt > 7 || !room || !want && nearAt == time)) { far = want; farAt = time }
        // She takes her arms in before the camera comes closer.
        val to = if (far || dancing.outside > .2f) 1f else 0f
        val w = 1.7f; val e = exp(-w * dt); val d = wide - to; val c = wideSpeed + w * d
        wide = (to + (d + c * dt) * e).coerceIn(0f, 1f); wideSpeed = (wideSpeed - w * c * dt) * e
        fun glide(now: Float, speed: Float, to: Float, w: Float): Pair<Float, Float> { val e = exp(-w * dt); val d = now - to; val c = speed + w * d; return to + (d + c * dt) * e to (speed - w * c * dt) * e }
        // Close to her face only while her hands are down, and for tears.
        val face = room && !far && !touch && sway < .1f && (visits && time - visit > 1 && mien.hold == null || pose.tears > .3f)
        glide(close, closeSpeed, if (face) 1f else 0f, 1.5f).let { close = it.first.coerceIn(0f, 1f); closeSpeed = it.second }
        // Slowly round her, a new side now and then; straight in front for a finger and for somebody who speaks.
        if (time > angleAt) { angleAt = time + 9 + random.nextDouble() * 7; angle = (if (angle > 0) -1 else 1) * (.1f + random.nextFloat() * .14f) }
        glide(round, orbitSpeed, if (!room || touch || near || hears || speaking && !singing) 0f else angle * (if (sway > .5f) 1f else .7f), .55f).let { round = it.first; orbitSpeed = it.second }
        glide(follow, panSpeed, if (room) pose.shift * .7f else 0f, 1.6f).let { follow = it.first; panSpeed = it.second }
        // A dance seen from near fills the picture: there the camera keeps still.
        val free = 1 - sway * (1 - wide); orbit = round * free; pan = follow * free
    }

    private fun hands() {
        var behind = false
        if (speaking && sway < .3f && time > gestureUntil && time > gestureAt && level > .16f) {
            // A hand joins a stressed word, never the same way twice in a row.
            do gesture = 1 + random.nextInt(6) while (gesture == lastGesture)
            lastGesture = gesture; gestureUntil = time + (1.3 + random.nextDouble() * 1.4) * (if (singing) 2 else 1); gestureAt = gestureUntil + .5 + random.nextDouble() * (if (singing) 4.4 else 2.2)
        }
        if ((!speaking || sway >= .3f) && gesture != 0 || time > gestureUntil) gesture = 0
        // One hand is busy; the other arm hangs clear of the skirt, which goes with her hips.
        fun one(a: FloatArray) { hold(mien.side < 0, a); hold(mien.side > 0, FloatArray(9) { SaraDance.LOOSE[it] * placed }) }
        when {
            gesture == 1 -> raise(false, .92f)
            gesture == 2 -> raise(true, .92f)
            gesture == 3 -> { raise(true, .62f); raise(false, .62f) }
            gesture == 4 -> raise(side < 0, .55f)
            gesture == 5 -> { offer(true, 1f); offer(false, 1f) }
            gesture == 6 -> heart(side > 0)
            thinking -> { raise(false, 1f); fingerGoal[1] = .55f }
            touched > .5f && mood == Mood.HAPPY -> raise(side < 0, .8f)
            sway < .3f && !hears -> when (mien.hold) {
                Hold.CHEEKS -> { hold(true, SaraDance.CHEEK_HAND); hold(false, SaraDance.CHEEK_HAND) }
                Hold.CHEEK -> one(SaraDance.CHEEK_HAND); Hold.MOUTH -> one(SaraDance.MOUTH_HAND); Hold.CHIN -> one(SaraDance.CHIN_HAND)
                Hold.HEART -> one(SaraDance.HEART); Hold.YAWN -> one(SaraDance.MOUTH_HAND); Hold.HIPS -> { hold(true, SaraDance.HIP); hold(false, SaraDance.HIP) }
                Hold.COVER -> { hold(true, SaraDance.COVER); hold(false, SaraDance.COVER); lean(Bone.HEAD, .07f, 0f, 0f) }
                Hold.FOLDED -> { hold(mien.side < 0, SaraDance.FOLDED); hold(mien.side > 0, SaraDance.UNDER) }
                Hold.FISTS -> { hold(true, SaraDance.FIST); hold(false, SaraDance.FIST); fingerGoal[0] = .6f; fingerGoal[1] = .6f }
                null -> if (!speaking && !touching && sway < .05f) when (arms) {
                    Arms.LOOSE -> { val k = placed; for (left in listOf(true, false)) { val a = if (left == side > 0) 1f else .55f; hold(left, FloatArray(9) { SaraDance.LOOSE[it] * k * a }) } }
                    // The hand goes where the hip stands out.
                    Arms.HIP -> { hold(side > 0, SaraDance.HIP); hold(side < 0, SaraDance.LOOSE) }
                    Arms.HIPS -> { hold(true, SaraDance.HIP); hold(false, SaraDance.HIP) }
                    Arms.LAP -> { hold(true, SaraDance.LAP); hold(false, SaraDance.LAP) }
                    Arms.BEHIND -> { behind = true; hold(true, SaraDance.BEHIND_LEFT); hold(false, SaraDance.BEHIND); lean(Bone.CHEST, -.025f, 0f, 0f) }
                    Arms.ACROSS -> { hold(side < 0, SaraDance.ACROSS); hold(side > 0, SaraDance.LOOSE) }
                }
            }
        }
        // Behind her and back again her arms go round the skirt and not through it.
        if (behind != back) { back = behind; roundAt = time }
        if (time - roundAt < .55) { settleArms(); hold(true, SaraDance.ROUND); hold(false, SaraDance.ROUND) }
    }
    /** Critically damped springs: arms follow in about half a second, the head and the back a little slower. */
    private fun settle(dt: Float) {
        for (b in Bone.entries) {
            // No two joints arrive together: the head leads, the back follows down to the hips, and a hand trails its arm.
            val w = when (b) {
                Bone.LEFT_ARM, Bone.RIGHT_ARM -> 6.5f; Bone.LEFT_FOREARM, Bone.RIGHT_FOREARM -> 5.6f; Bone.LEFT_HAND, Bone.RIGHT_HAND -> 4.4f; Bone.LEFT_SHOULDER, Bone.RIGHT_SHOULDER -> 5f
                Bone.NECK -> 2.8f; Bone.UPPER_CHEST -> 2.5f; Bone.CHEST -> 2.2f; Bone.SPINE -> 1.9f; Bone.HIPS -> 1.5f + .9f * hip; else -> 3.1f
            }
            for (i in b.ordinal * 3 until b.ordinal * 3 + 3) {
                val e = exp(-w * dt); val d = at[i] - goal[i]; val c = speed[i] + w * d
                at[i] = goal[i] + (d + c * dt) * e; speed[i] = (speed[i] - w * c * dt) * e
            }
        }
        for (i in 0..1) fingerAt[i] += (fingerGoal[i] - fingerAt[i]) * (1 - exp(-5 * dt))
    }

    /** A loose spring that overshoots once and dies away; small steps keep it true at any frame rate. */
    private fun pendulum(i: Int, to: Float, dt: Float) {
        var left = dt
        while (left > 1e-5f) { val h = min(left, 1 / 120f); hangSpeed[i] += ((to - hang[i]) * 22f - hangSpeed[i] * 3.4f) * h; hang[i] += hangSpeed[i] * h; left -= h }
    }

    private fun eyes(dt: Float, touch: Boolean, toX: Float, toY: Float) {
        if (time > glanceAt) {
            val away = if (thinking) .9f else if (speaking) .32f else if (listening) .06f else .22f
            if (glanceX == 0f && random.nextFloat() < away) { glanceX = (if (random.nextBoolean()) 1 else -1) * (.35f + random.nextFloat() * .4f); glanceY = if (thinking) .55f else random.nextFloat() * .5f - .2f; glanceAt = time + .5 + random.nextDouble() * (if (thinking) 1.8 else .8)
                // A look that goes far is often taken with a blink.
                if (random.nextFloat() < .5f) blinkAt = minOf(blinkAt, time) }
            else { glanceX = 0f; glanceY = 0f; glanceAt = time + 1.6 + random.nextDouble() * 3 }
        }
        // Eyes are never quite still: tiny jumps over the face of whoever she looks at.
        if (time > dartAt) { dartX = (random.nextFloat() - .5f) * .11f; dartY = (random.nextFloat() - .5f) * .08f; dartAt = time + .35 + random.nextDouble() * 1.1
            // Nervous eyes do not know where to look.
            if (mien[Look.NERVOUS] > .5f) { dartX = (if (dartX > 0) -1 else 1) * (.25f + random.nextFloat() * .25f); dartY = -random.nextFloat() * .3f; dartAt = time + .3 + random.nextDouble() * .4 } }
        val shy = if (touch) 0f else mien.away
        val x = (if (touch) toX else glanceX * (1 - shy) + mien.side * .55f * shy) + dartX; val y = (if (touch) toY else glanceY * (1 - shy) - .4f * shy) + dartY
        // A far look is a quick jump, a near one a glide.
        val k = 1 - exp(-(16 + 15 * hypot(x - eyeX, y - eyeY).coerceAtMost(1f)) * dt); eyeX += (x - eyeX) * k; eyeY += (y - eyeY) * k
        // The eyes stay on the person while the head turns.
        pose.lookLeft = eyeX - orbit * 2f - sum(1, Bone.HEAD) + dancing.sidelong * .8f; pose.lookUp = eyeY + sum(0, Bone.HEAD)
    }

    private fun face(dt: Float) {
        if (mien.began) { if (random.nextFloat() < .45f) blinkAt = minOf(blinkAt, time + .12); brow = maxOf(brow, .55f) }
        if (blink < 0 && time > blinkAt) blink = time
        var lid = 0f
        if (blink >= 0) {
            // Closed in a tenth of a second, open again in two.
            val t = (time - blink).toFloat()
            lid = if (t < .1f) smooth(t / .1f) else if (t < .13f) 1f else 1 - smooth((t - .13f) / .2f)
            if (t >= .33f) { lid = 0f; blink = -1.0; twice = !twice && random.nextFloat() < .16f; blinkAt = time + if (twice) .09 else 1.7 + random.nextDouble() * 3.6 }
        }
        // Looking down lowers the lids; a long note is sometimes sung with the eyes closed.
        if (singing && speaking && dream < 0 && time > dreamAt) { dream = time; dreamAt = time + 9 + random.nextDouble() * 8 }
        val closed = if (dream < 0) 0f else { val t = (time - dream).toFloat(); if (t > 2.9f) dream = -1.0; smooth(t / .5f) * (1 - smooth((t - 2.2f) / .6f)) }
        lid = maxOf(lid, (-pose.lookUp).coerceIn(0f, 1f) * .22f)
        val total = mouth.sum().coerceAtLeast(1f)
        // A louder word opens the mouth wider. Singing opens it more than speech: vowels are held, and every one has some "a".
        val sings = singing && speaking
        val open = if (sings) 1f else if (speaking) .62f + .38f * (level * 1.6f).coerceIn(0f, 1f) else 0f
        for (i in 0..4) {
            val shape = if (sings) { val full = (mouth[i] * 1.7f).coerceAtMost(1f); if (i == 0) maxOf(full, (total01() * 1.7f).coerceAtMost(1f) * .3f) else full * .9f } else mouth[i] / total
            lips[i] += (shape * open - lips[i]) * (1 - exp(-(if (shape * open > lips[i]) 26f else if (!sings && speaking && total01() < .08f) 34f else 17f) * dt))
        }
        // A feeling arrives a little stronger than it stays.
        if (mood != felt) { if (mood == Mood.CALM) { left = felt; leftAt = time }; felt = mood; feltAt = time }
        val fresh = exp(-(time - feltAt) / 1.1).toFloat()
        val much = { now: Mood, stays: Float, more: Float -> if (thinking) 0f else if (mood == now) stays + more * fresh else if (mood == Mood.CALM && left == now) stays * .5f * exp(-(time - leftAt) / 3.2).toFloat() else 0f }
        // In a song her face follows the song, as far as she is in it.
        val d = dancing; val m = sway.coerceIn(0f, 1f); fun both(said: Float, sung: Float) = said + (sung - said) * m
        val joy = both(much(Mood.HAPPY, .78f, .22f), d.joy); val sorrow = both(much(Mood.SAD, .85f, .15f), d.sorrow); val wonder = maxOf(both(much(Mood.SURPRISED, .6f, .4f), 0f), d.wow * .7f)
        // In a glad song closed eyes smile; in a quiet one they only rest.
        val beam = smooth(joy * 2 - .4f) * m; val dreams = closed * (1 - beam)
        val laugh = d.laugh * (1 - sorrow); val ease = if (mood == Mood.CALM && !thinking) (if (sway > .3f) .55f else .25f) else 0f
        // The brows lift for a stressed word and for somebody she listens to.
        if (speaking && level > .45f && time > browAt) { brow = 1f; browAt = time + 1.6 + random.nextDouble() * 2.6 }
        brow *= exp(-2.6f * dt)
        val lifted = d.brows * .5f + (if (hears) .2f else 0f) + mien[Look.CURIOUS] * .6f + mien[Look.BRIGHT] * .3f + brow * .42f + max(0f, pose.lookUp) * .15f
        val quiet = 1 - lips.sum().coerceIn(0f, 1f) * .55f
        // Her mouth smiles, and her eyes with it: a smile of the mouth alone looks empty. This face hardly shows EYE_Fun, so the lids
        // of EYE_Joy carry it, less when she is curious.
        val giggle = mien[Look.LAUGH]; val tease = mien[Look.TEASE]; val pout = mien[Look.POUT]; val wow = mien[Look.WOW]; val wink = mien.wink; val nervous = mien[Look.NERVOUS]; val yawn = mien[Look.YAWN]; val grit = mien[Look.GRIT]
        val smile = ((ease * .9f * (1 - mien[Look.POUT]) * (1 - mien[Look.WOW]) * (1 - mien[Look.NERVOUS]) * (1 - mien[Look.YAWN]) * (1 - mien[Look.GRIT]) + mien.smile * .65f) * (1 - sorrow) + joy * both(if (speaking) .9f else .35f, .95f) + (if (hears) .2f else 0f)).coerceAtMost(1f)
        val warm = smile * (.42f + .14f * mien[Look.BRIGHT]) * (1 - .55f * mien[Look.CURIOUS]) * (1 - wonder) * (1 - .4f * tease)
        want("BRW_Joy", (joy * .75f + dreams * .3f + mien.smile * .45f + giggle * .3f).coerceAtMost(1f)); want("BRW_Sorrow", (sorrow * .95f + dreams * .35f + d.shy * .5f + mien[Look.TENDER] * .32f + mien[Look.SHY] * .3f + nervous * .8f + yawn * .5f).coerceAtMost(1f)); want("BRW_Angry", maxOf(if (thinking) .15f else d.cool * .42f, mien[Look.PUZZLED] * .55f, pout * .45f, grit * .9f)); want("BRW_Surprised", (maxOf(wonder, wow) * .9f + lifted).coerceAtMost(1f)); want("BRW_Fun", ease * .7f)
        want("EYE_Joy", maxOf(maxOf(joy * both(.38f, .34f), warm) * (1 - d.wink), maxOf(d.shut, closed * beam, giggle * .95f), laugh * .8f * (1 - d.wink))); want("EYE_Sorrow", maxOf(sorrow, pout * .35f)); want("EYE_Surprised", maxOf(wonder, mien[Look.CURIOUS] * .22f, wow * .6f, nervous * .3f)); want("EYE_Fun", ease * .3f); want("EYE_Angry", maxOf(if (thinking) .14f else d.cool * .3f * (1 - d.wink), tease * .42f))
        want("MTH_Fun", smile * quiet * (1 - giggle)); want("MTH_Angry", pout * .8f * quiet)
        // With nothing to sing she smiles with her lips closed; only a laugh opens them.
        want("MTH_Joy", if (speaking) 0f else both(maxOf(joy * (.48f + .32f * mien.smile), mien[Look.BRIGHT] * .32f, giggle * .72f), laugh * .85f)); want("MTH_Sorrow", maxOf(sorrow, nervous * .55f) * quiet)
        want("MTH_Surprised", if (speaking) 0f else maxOf(wonder * .55f, wow * .42f)); want("MTH_Up", if (thinking) .3f else 0f)
        for ((name, now) in pose.fine) pose.fine[name] = now + ((wanted[name] ?: 0f) - now) * (1 - exp(-(if (name.startsWith("BRW")) 7.5f else if (name.startsWith("EYE")) 6f else 4.2f) * dt))
        lid = maxOf(maxOf(lid, dreams * .97f, smooth(d.dreamy * 2.2f - 1f) * .96f), maxOf(maxOf(d.cool, d.shy, d.sorrow) * .2f, mien[Look.TENDER] * .17f, mien.away * .22f))
        if (mien.hold == Hold.COVER) covered = (covered + 2.5f * dt).coerceAtMost(1f) else covered = (covered - 2f * dt).coerceAtLeast(0f)
        lid = maxOf(lid, smooth(covered) * .97f, maxOf(smooth(yawn * 1.4f - .2f) * .95f, grit * .93f))
        // No face is the same on both sides. She drifts a little to one all the time, and a look leans far to its own.
        val talks = if (speaking) .35f else 1f; val own = mien.side * talks; val chew = sin(time * 2.6).toFloat()
        fun to(now: Float, to: Float, rate: Float) = now + (to.coerceIn(-1f, 1f) - now) * (1 - exp(-rate * dt))
        pose.browLean = to(pose.browLean, sin(time * .47 + hum[3]).toFloat() * .22f - own * (.85f * mien[Look.CURIOUS] + .9f * tease + .8f * mien[Look.PUZZLED] + .5f * wink), 6f)
        pose.mouthLean = to(pose.mouthLean, sin(time * .61 + hum[4]).toFloat() * .16f * talks + own * (.85f * tease + .45f * wink + .35f * mien[Look.SMILE] + .3f * mien[Look.CURIOUS]), 5f)
        pose.twist = to(pose.twist, sin(time * .39 + hum[5]).toFloat() * .10f * talks + own * (.5f * tease + .7f * mien[Look.PUZZLED] + .9f * pout * chew + .3f * mien[Look.CURIOUS]) + talks * nervous * .5f * sin(time * 7).toFloat(), 7f)
        // Puzzled or curious, one eye is a little narrower than the other.
        val squint = (mien[Look.PUZZLED] * .24f + mien[Look.CURIOUS] * .08f + tease * .3f) * (1 - lid)
        // The same feelings for a character whose file has whole faces only.
        val whole = floatArrayOf(joy * (if (speaking) .5f else .9f), sorrow, wonder, maxOf(ease, mien.smile * .6f))
        for (i in 0..3) feel[i] += (whole[i] - feel[i]) * (1 - exp(-3.2f * dt))
        val f = pose.face
        f["happy"] = feel[0]; f["sad"] = feel[1]; f["surprised"] = feel[2]; f["relaxed"] = feel[3]; f["blink"] = lid * (1 - maxOf(d.wink, wink))
        f["blinkLeft"] = if (d.winksLeft) d.wink else if (mien.side > 0) maxOf(squint, wink) else 0f; f["blinkRight"] = if (!d.winksLeft && d.wink > 0f) d.wink else if (mien.side > 0) 0f else maxOf(squint, wink)
        // Blood comes to the cheeks within a second and leaves them slowly.
        val red = maxOf(mien[Look.SHY], mien[Look.NERVOUS], .5f * mien[Look.POUT], .4f * mien[Look.LAUGH]).coerceAtLeast(maxOf(.35f * mien[Look.WINK], .3f * mien[Look.TENDER], d.shy * .9f, joy * .22f))
        pose.blush += (red - pose.blush) * (1 - exp(-(if (red > pose.blush) 2.2f else .6f) * dt))
        pose.puff += (pout * (1 - lips.sum().coerceIn(0f, 1f)) - pose.puff) * (1 - exp(-5f * dt))
        // Only sad words that last bring tears, one drop after another, never both eyes at once.
        weeps = if (mood == Mood.SAD && sorrow > .5f && !thinking) weeps + dt else 0f
        pose.tears += ((if (weeps > 3f) 1f else 0f) - pose.tears) * (1 - exp(-1.2f * dt))
        for (i in 0..1) { pose.tear[i] += dt / 2.6f; if (pose.tear[i] >= 1f) { pose.tear[i] = 1f; if (weeps > 3f && time > tearAt) { pose.tear[i] = 0f; tearAt = time + 1.4 + random.nextDouble() * 2.6 } } }
        VOWELS.forEachIndexed { i, name -> f[name] = lips[i] * .85f }
        if (!speaking) { f["aa"] = maxOf(f.getValue("aa"), smooth(yawn) * .8f); f["ih"] = maxOf(f.getValue("ih"), grit * .75f) }
    }
    private fun total01() = mouth.sum().coerceIn(0f, 1f)
    private fun want(shape: String, much: Float) { wanted[shape] = much; if (shape !in pose.fine) pose.fine[shape] = 0f }
    private fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    companion object {
        val VOWELS = listOf("aa", "ih", "ou", "ee", "oh")
        private val SPINE = listOf(Bone.HIPS, Bone.SPINE, Bone.CHEST, Bone.UPPER_CHEST, Bone.NECK, Bone.HEAD)
        /** What each of them takes of a nod, a turn and a tilt of the head. */
        private val SHARE = arrayOf(floatArrayOf(0f, .1f, 0f), floatArrayOf(.05f, .12f, .05f), floatArrayOf(.1f, .15f, .15f), floatArrayOf(.15f, .18f, .2f), floatArrayOf(.5f, .4f, .4f), floatArrayOf(.6f, .45f, .55f))
        /** How she stands at rest, while she thinks, when she is sad, and with the looks that go down to her feet. */
        private val STANCES = listOf(Stance.REST, Stance.TOE, Stance.REST, Stance.CROSS, Stance.REST, Stance.BEHIND, Stance.EVEN, Stance.AHEAD, Stance.WIDE)
        private val ARMS = mapOf(Stance.EVEN to listOf(Arms.LOOSE, Arms.LAP), Stance.REST to listOf(Arms.HIP, Arms.LOOSE, Arms.ACROSS), Stance.TOE to listOf(Arms.BEHIND, Arms.LOOSE, Arms.LAP), Stance.CROSS to listOf(Arms.BEHIND, Arms.LAP, Arms.ACROSS),
            Stance.WIDE to listOf(Arms.HIPS), Stance.CLOSE to listOf(Arms.LAP), Stance.BEHIND to listOf(Arms.BEHIND, Arms.LAP), Stance.AHEAD to listOf(Arms.BEHIND, Arms.LOOSE), Stance.BACK to listOf(Arms.LOOSE))
        private val PONDERING = listOf(Stance.REST, Stance.CROSS, Stance.TOE); private val SORRY = listOf(Stance.CLOSE, Stance.BEHIND)
        private val LOOKS = mapOf(Look.SHY to listOf(Stance.BEHIND, Stance.CLOSE), Look.NERVOUS to listOf(Stance.CLOSE), Look.CURIOUS to listOf(Stance.AHEAD, Stance.TOE), Look.PUZZLED to PONDERING,
            Look.TEASE to listOf(Stance.REST, Stance.CROSS), Look.POUT to listOf(Stance.REST, Stance.WIDE), Look.GRIT to listOf(Stance.WIDE), Look.WOW to listOf(Stance.BACK), Look.WINK to listOf(Stance.TOE, Stance.BEHIND), Look.TENDER to listOf(Stance.CLOSE, Stance.REST))
        /** What a look does to her head (nod, turn, tilt) and her chest (lean), in radians. */
        private val KICK = mapOf(Look.SMILE to floatArrayOf(-.02f, 0f, .03f, 0f), Look.BRIGHT to floatArrayOf(-.09f, 0f, .05f, -.03f), Look.CURIOUS to floatArrayOf(.05f, .04f, .10f, .03f), Look.TENDER to floatArrayOf(.05f, 0f, .07f, .01f),
            Look.SHY to floatArrayOf(.09f, .07f, .06f, .02f), Look.PUZZLED to floatArrayOf(-.03f, .05f, .10f, 0f), Look.LAUGH to floatArrayOf(-.13f, 0f, .06f, -.05f), Look.TEASE to floatArrayOf(-.06f, -.06f, .10f, .02f), Look.WINK to floatArrayOf(.02f, 0f, .12f, 0f),
            Look.POUT to floatArrayOf(-.03f, .17f, .03f, -.02f), Look.WOW to floatArrayOf(-.10f, 0f, 0f, -.06f), Look.NERVOUS to floatArrayOf(.07f, .05f, 0f, .03f), Look.YAWN to floatArrayOf(-.15f, .05f, .04f, -.05f), Look.GRIT to floatArrayOf(.10f, 0f, .03f, .04f))
        /** From hip to ankle on a figure of ordinary size, in metres. */
        private const val LEG = .8f
        /** From here on an elbow gives less and less, in radians. */
        private const val ELBOW = 2.35f
    }
}

/** Her head turns to a finger a moment after her eyes, comes along gradually, and goes back slowly when the finger is gone. */
internal class Attention {
    var x = 0f; private set
    var y = 0f; private set
    private var held = 0f
    fun step(seconds: Float, touch: Boolean, toX: Float, toY: Float) {
        held = if (touch) held + seconds else 0f
        val much = ((held - .055f) / .075f).coerceIn(0f, 1f); val k = 1 - exp(-(if (touch) 14f else 7f) * seconds)
        x += (toX * much - x) * k; y += (toY * much - y) * k
    }
}
