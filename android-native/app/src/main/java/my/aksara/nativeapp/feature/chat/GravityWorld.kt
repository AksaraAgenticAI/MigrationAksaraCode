package my.aksara.nativeapp.feature.chat

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A small 2D rigid-body world for the visible chat bubbles. Pure Kotlin and allocation-free after construction, so it
 * runs inside a frame callback. Units are dp and seconds; y grows downwards, like the screen.
 *
 * Each bubble is an oriented box. One [step] integrates forces, finds contacts (separating axes, then a clipped
 * two-point manifold), solves them with sequential impulses that are warm-started from the previous step, and removes
 * leftover overlap with a separate position impulse, so un-overlapping never adds speed. The design follows the
 * engines the owner asked us to study (Matter.js: area mass, restitution, friction, sleeping) and Erin Catto's
 * published sequential-impulse method; no third-party code is included.
 */
internal class GravityWorld {
    var count = 0; private set
    val x = FloatArray(MAX_BODIES); val y = FloatArray(MAX_BODIES); val angle = FloatArray(MAX_BODIES)
    val vx = FloatArray(MAX_BODIES); val vy = FloatArray(MAX_BODIES); val spin = FloatArray(MAX_BODIES)
    val halfWidth = FloatArray(MAX_BODIES); val halfHeight = FloatArray(MAX_BODIES)
    private val previousX = FloatArray(MAX_BODIES); private val previousY = FloatArray(MAX_BODIES)
    private val previousAngle = FloatArray(MAX_BODIES)
    private val inverseMass = FloatArray(MAX_BODIES); private val inverseInertia = FloatArray(MAX_BODIES)
    private val oversized = BooleanArray(MAX_BODIES)
    // Where every body was when the current rest window began.
    private val markX = FloatArray(MAX_BODIES); private val markY = FloatArray(MAX_BODIES); private val markAngle = FloatArray(MAX_BODIES)
    // Position-only velocities: they move bodies apart for one step and are then discarded.
    private val pushX = FloatArray(MAX_BODIES); private val pushY = FloatArray(MAX_BODIES); private val pushSpin = FloatArray(MAX_BODIES)
    // Impulses of the tilt limit, for speed and for overlap. The solver has to know the limit: a bubble that leans on
    // another one at full tilt would otherwise keep a hidden speed and never come to rest.
    private val limitSpin = FloatArray(MAX_BODIES); private val limitPush = FloatArray(MAX_BODIES)
    // How far a body starts outside each wall (left, top, right, bottom). The wall for that body starts there and
    // closes in smoothly, so a half-scrolled bubble slides into view instead of being thrown.
    private val slack = FloatArray(MAX_BODIES * 4)

    var width = 0f; private set
    var height = 0f; private set
    /** True when every body has come to rest; [step] then does nothing until [wake]. */
    var sleeping = false; private set
    private var restSteps = 0
    private var awake = 0f
    private var stepIndex = 1
    private var steadyGx = 0f; private var steadyGy = 0f

    // Contacts of the current step. B is a body, or a wall when it is >= MAX_BODIES.
    private var contacts = 0
    private val cA = IntArray(MAX_CONTACTS); private val cB = IntArray(MAX_CONTACTS); private val cKey = IntArray(MAX_CONTACTS)
    private val nx = FloatArray(MAX_CONTACTS); private val ny = FloatArray(MAX_CONTACTS); private val depth = FloatArray(MAX_CONTACTS)
    private val rax = FloatArray(MAX_CONTACTS); private val ray = FloatArray(MAX_CONTACTS)
    private val rbx = FloatArray(MAX_CONTACTS); private val rby = FloatArray(MAX_CONTACTS)
    private val massN = FloatArray(MAX_CONTACTS); private val massT = FloatArray(MAX_CONTACTS)
    private val bounce = FloatArray(MAX_CONTACTS)
    private val impulseN = FloatArray(MAX_CONTACTS); private val impulseT = FloatArray(MAX_CONTACTS); private val impulseP = FloatArray(MAX_CONTACTS)
    // Impulses of the previous step per pair and contact feature.
    private val savedN = FloatArray(PAIR_KEYS); private val savedT = FloatArray(PAIR_KEYS)
    private val savedStep = IntArray(PAIR_KEYS); private val savedFace = IntArray(PAIR_KEYS)
    private val clip = FloatArray(4)

    fun reset(width: Float, height: Float) {
        count = 0; contacts = 0; sleeping = false; restSteps = 0; awake = 0f
        this.width = width; this.height = height
        stepIndex += 2 // Impulses saved by an earlier session never match again.
    }

    /** The viewport changed a little (for example the Dynamic Island row); bodies follow the new walls. */
    fun resize(width: Float, height: Float) {
        if (width == this.width && height == this.height) return
        for (i in 0 until count) {
            slack[i * 4 + 2] += (this.width - width).coerceAtLeast(0f)
            slack[i * 4 + 3] += (this.height - height).coerceAtLeast(0f)
        }
        this.width = width; this.height = height
        wake()
    }

    /** Add a box by its centre and full size. Returns its index, or -1 when the world is full or the box is empty. */
    fun add(centerX: Float, centerY: Float, boxWidth: Float, boxHeight: Float): Int {
        if (count >= MAX_BODIES || !(boxWidth > 0f) || !(boxHeight > 0f) || !centerX.isFinite() || !centerY.isFinite()) return -1
        val i = count++
        x[i] = centerX; y[i] = centerY; angle[i] = 0f
        vx[i] = 0f; vy[i] = 0f; spin[i] = 0f
        halfWidth[i] = boxWidth / 2f; halfHeight[i] = boxHeight / 2f
        previousX[i] = centerX; previousY[i] = centerY; previousAngle[i] = 0f
        // A message too tall to tumble stays upright and only slides; its walls stay where it started (see [closeWalls]).
        oversized[i] = boxHeight > height * OVERSIZED || boxWidth > width
        // Bigger bubbles are heavier, within a range the solver keeps stable in a stack.
        val mass = (boxWidth * boxHeight / 10_000f).coerceIn(.4f, 6f)
        inverseMass[i] = 1f / mass
        inverseInertia[i] = if (oversized[i]) 0f else 12f / (mass * (boxWidth * boxWidth + boxHeight * boxHeight))
        slack[i * 4] = (halfWidth[i] - centerX).coerceAtLeast(0f)
        slack[i * 4 + 1] = (halfHeight[i] - centerY).coerceAtLeast(0f)
        slack[i * 4 + 2] = (centerX + halfWidth[i] - width).coerceAtLeast(0f)
        slack[i * 4 + 3] = (centerY + halfHeight[i] - height).coerceAtLeast(0f)
        return i
    }

    fun kick(i: Int, velocityX: Float, velocityY: Float, angular: Float) {
        vx[i] += velocityX; vy[i] += velocityY
        if (!oversized[i]) spin[i] += angular
        wake()
    }

    fun wake() { sleeping = false; restSteps = 0; awake = 0f }

    /** Wake a resting world only when gravity really turned or changed, not for sensor noise. */
    fun wakeIfGravityChanged(gx: Float, gy: Float) {
        if (sleeping && turned(gx, gy)) wake()
    }
    private fun turned(gx: Float, gy: Float) = abs(gx - steadyGx) > WAKE_GRAVITY || abs(gy - steadyGy) > WAKE_GRAVITY

    fun finite(): Boolean {
        for (i in 0 until count) if (!x[i].isFinite() || !y[i].isFinite() || !angle[i].isFinite()) return false
        return true
    }

    // Positions between the last two steps, so motion is even at any refresh rate.
    fun renderX(i: Int, alpha: Float) = previousX[i] + (x[i] - previousX[i]) * alpha
    fun renderY(i: Int, alpha: Float) = previousY[i] + (y[i] - previousY[i]) * alpha
    fun renderAngle(i: Int, alpha: Float) = previousAngle[i] + (angle[i] - previousAngle[i]) * alpha

    /** Advance by [STEP] seconds. Gravity is in screen axes, 1 = standard gravity along the screen plane. */
    fun step(gx: Float, gy: Float) {
        for (i in 0 until count) { previousX[i] = x[i]; previousY[i] = y[i]; previousAngle[i] = angle[i] }
        if (sleeping || count == 0) return
        // While the phone is held still, a pile that keeps rocking meets more and more resistance.
        if (turned(gx, gy)) { steadyGx = gx; steadyGy = gy; awake = 0f }
        awake += STEP
        val calm = (awake - CALM_AFTER).coerceAtLeast(0f) * CALMING
        val linear = 1f / (1f + STEP * (LINEAR_DAMPING + calm))
        val angular = 1f / (1f + STEP * (ANGULAR_DAMPING + calm))
        for (i in 0 until count) {
            vx[i] = (vx[i] + gx * GRAVITY * STEP) * linear
            vy[i] = (vy[i] + gy * GRAVITY * STEP) * linear
            // A slight preference for lying flat keeps the text readable and the tilt subtle.
            if (!oversized[i]) spin[i] = (spin[i] - angle[i] * RIGHTING * STEP) * angular
            pushX[i] = 0f; pushY[i] = 0f; pushSpin[i] = 0f; limitSpin[i] = 0f; limitPush[i] = 0f
        }
        closeWalls()
        contacts = 0
        for (a in 0 until count) {
            wallContacts(a)
            for (b in a + 1 until count) collide(a, b)
        }
        prepare()
        repeat(VELOCITY_ITERATIONS) { limitTilt(spin, limitSpin); solveVelocity() }
        repeat(POSITION_ITERATIONS) { limitTilt(pushSpin, limitPush); solveOverlap() }
        integrate()
        for (c in 0 until contacts) {
            val key = cKey[c]
            savedN[key] = impulseN[c]; savedT[key] = impulseT[c]; savedStep[key] = stepIndex
        }
        stepIndex++
        rest()
    }

    /**
     * Walls close only as far as there is room. A full screen whose first and last bubbles are cut by the edges can
     * hold more bubble than viewport; those two then stay cut, never more than they were, instead of crushing the rest.
     */
    private fun closeWalls() {
        var needed = PACKING
        for (i in 0 until count) needed += 2f * halfHeight[i]
        val below = (needed - height).coerceAtLeast(0f)
        var kept = 0f
        for (i in 0 until count) if (!oversized[i]) {
            close(i * 4, 0f); close(i * 4 + 2, 0f); close(i * 4 + 3, below)
        }
        for (i in 0 until count) kept = maxOf(kept, minOf(slack[i * 4 + 3], below))
        for (i in 0 until count) if (!oversized[i]) close(i * 4 + 1, below - kept)
    }
    private fun close(k: Int, keep: Float) { if (slack[k] > keep) slack[k] = (slack[k] - WALL_SPEED * STEP).coerceAtLeast(keep) }

    private fun contact(a: Int, b: Int, feature: Int, face: Int, normalX: Float, normalY: Float, px: Float, py: Float, overlap: Float) {
        if (contacts >= MAX_CONTACTS) return
        val c = contacts++
        val key = (a * SIDES + b) * 4 + feature
        cA[c] = a; cB[c] = b; cKey[c] = key
        nx[c] = normalX; ny[c] = normalY; depth[c] = overlap
        rax[c] = px - x[a]; ray[c] = py - y[a]
        if (b < MAX_BODIES) { rbx[c] = px - x[b]; rby[c] = py - y[b] } else { rbx[c] = 0f; rby[c] = 0f }
        val warm = savedStep[key] == stepIndex - 1 && savedFace[key] == face
        impulseN[c] = if (warm) savedN[key] else 0f
        impulseT[c] = if (warm) savedT[key] else 0f
        impulseP[c] = 0f
        savedFace[key] = face
    }

    /** Corners of a box beyond a wall. The normal points from the body into the wall. */
    private fun wallContacts(a: Int) {
        val c = cos(angle[a]); val s = sin(angle[a])
        for (corner in 0 until 4) {
            val lx = if (corner == 0 || corner == 3) -halfWidth[a] else halfWidth[a]
            val ly = if (corner < 2) -halfHeight[a] else halfHeight[a]
            val px = x[a] + c * lx - s * ly
            val py = y[a] + s * lx + c * ly
            val left = -slack[a * 4] - px
            val top = -slack[a * 4 + 1] - py
            val right = px - width - slack[a * 4 + 2]
            val bottom = py - height - slack[a * 4 + 3]
            if (left > 0f) contact(a, MAX_BODIES, corner, corner, -1f, 0f, px, py, left)
            if (top > 0f) contact(a, MAX_BODIES + 1, corner, corner, 0f, -1f, px, py, top)
            if (right > 0f) contact(a, MAX_BODIES + 2, corner, corner, 1f, 0f, px, py, right)
            if (bottom > 0f) contact(a, MAX_BODIES + 3, corner, corner, 0f, 1f, px, py, bottom)
        }
    }

    /** Box against box: the axis of least overlap, then the incident edge clipped to the reference face. */
    private fun collide(a: Int, b: Int) {
        val dx = x[b] - x[a]; val dy = y[b] - y[a]
        val reach = halfWidth[a] + halfHeight[a] + halfWidth[b] + halfHeight[b]
        if (abs(dx) > reach || abs(dy) > reach) return
        val ca = cos(angle[a]); val sa = sin(angle[a]); val cb = cos(angle[b]); val sb = sin(angle[b])
        // B's centre in A's frame and the reverse; the relative rotation is shared.
        val ax = ca * dx + sa * dy; val ay = -sa * dx + ca * dy
        val bx = -(cb * dx + sb * dy); val by = -(-sb * dx + cb * dy)
        val rc = abs(ca * cb + sa * sb); val rs = abs(ca * sb - sa * cb)
        val o0 = halfWidth[a] + halfWidth[b] * rc + halfHeight[b] * rs - abs(ax)
        val o1 = halfHeight[a] + halfWidth[b] * rs + halfHeight[b] * rc - abs(ay)
        val o2 = halfWidth[b] + halfWidth[a] * rc + halfHeight[a] * rs - abs(bx)
        val o3 = halfHeight[b] + halfWidth[a] * rs + halfHeight[a] * rc - abs(by)
        if (o0 <= 0f || o1 <= 0f || o2 <= 0f || o3 <= 0f) return
        // Prefer the earlier axis unless another is clearly shallower, so the manifold does not flip between steps.
        var axis = 0; var overlap = o0
        if (o1 < overlap - AXIS_MARGIN) { axis = 1; overlap = o1 }
        if (o2 < overlap - AXIS_MARGIN) { axis = 2; overlap = o2 }
        if (o3 < overlap - AXIS_MARGIN) { axis = 3; overlap = o3 }
        val fromA = axis < 2
        val r = if (fromA) a else b
        val i = if (fromA) b else a
        val rcos = if (fromA) ca else cb; val rsin = if (fromA) sa else sb
        val icos = if (fromA) cb else ca; val isin = if (fromA) sb else sa
        val alongX = axis and 1 == 0
        val local = if (fromA) (if (alongX) ax else ay) else (if (alongX) bx else by)
        val sign = if (local >= 0f) 1f else -1f
        // Outward normal of the reference face, pointing at the other box, and the face's own direction.
        val fnx = if (alongX) rcos * sign else -rsin * sign
        val fny = if (alongX) rsin * sign else rcos * sign
        val tx = -fny; val ty = fnx
        val faceDistance = if (alongX) halfWidth[r] else halfHeight[r]
        val faceExtent = if (alongX) halfHeight[r] else halfWidth[r]
        // The edge of the other box that faces the reference face most directly.
        val lnx = icos * fnx + isin * fny; val lny = -isin * fnx + icos * fny
        val e1x: Float; val e1y: Float; val e2x: Float; val e2y: Float
        if (abs(lnx) > abs(lny)) {
            e1x = if (lnx > 0f) -halfWidth[i] else halfWidth[i]; e2x = e1x; e1y = -halfHeight[i]; e2y = halfHeight[i]
        } else {
            e1y = if (lny > 0f) -halfHeight[i] else halfHeight[i]; e2y = e1y; e1x = -halfWidth[i]; e2x = halfWidth[i]
        }
        clip[0] = x[i] + icos * e1x - isin * e1y - x[r]; clip[1] = y[i] + isin * e1x + icos * e1y - y[r]
        clip[2] = x[i] + icos * e2x - isin * e2y - x[r]; clip[3] = y[i] + isin * e2x + icos * e2y - y[r]
        val t1 = clip[0] * tx + clip[1] * ty; val t2 = clip[2] * tx + clip[3] * ty
        val span = t2 - t1
        for (end in 0..1) {
            val t = (if (end == 0) t1 else t2)
            val clamped = t.coerceIn(-faceExtent, faceExtent)
            val f = if (abs(span) < 1e-4f) end.toFloat() else (clamped - t1) / span
            if (f < -1e-3f || f > 1.001f) continue
            val px = clip[0] + (clip[2] - clip[0]) * f; val py = clip[1] + (clip[3] - clip[1]) * f
            val inside = faceDistance - (px * fnx + py * fny)
            if (inside <= 0f) continue
            contact(a, b, end, axis * 2 + if (sign > 0f) 1 else 0, if (fromA) fnx else -fnx, if (fromA) fny else -fny, px + x[r], py + y[r], inside)
        }
    }

    private fun prepare() {
        for (c in 0 until contacts) {
            val a = cA[c]; val b = cB[c]; val wall = b >= MAX_BODIES
            val tx = -ny[c]; val ty = nx[c]
            val ran = rax[c] * ny[c] - ray[c] * nx[c]; val rat = rax[c] * ty - ray[c] * tx
            var kn = inverseMass[a] + inverseInertia[a] * ran * ran
            var kt = inverseMass[a] + inverseInertia[a] * rat * rat
            if (!wall) {
                val rbn = rbx[c] * ny[c] - rby[c] * nx[c]; val rbt = rbx[c] * ty - rby[c] * tx
                kn += inverseMass[b] + inverseInertia[b] * rbn * rbn
                kt += inverseMass[b] + inverseInertia[b] * rbt * rbt
            }
            massN[c] = 1f / kn; massT[c] = 1f / kt
            // Only a real impact bounces; resting contacts stay quiet.
            val approach = -normalVelocity(c, wall)
            bounce[c] = if (approach > BOUNCE_SPEED) RESTITUTION * (approach - BOUNCE_SPEED) else 0f
        }
        for (c in 0 until contacts) apply(c, impulseN[c] * nx[c] - impulseT[c] * ny[c], impulseN[c] * ny[c] + impulseT[c] * nx[c])
    }

    /** Separation speed of B from A along the normal; negative while they approach. */
    private fun normalVelocity(c: Int, wall: Boolean): Float {
        val a = cA[c]; val b = cB[c]
        val ax = vx[a] - spin[a] * ray[c]; val ay = vy[a] + spin[a] * rax[c]
        val bx = if (wall) 0f else vx[b] - spin[b] * rby[c]; val by = if (wall) 0f else vy[b] + spin[b] * rbx[c]
        return (bx - ax) * nx[c] + (by - ay) * ny[c]
    }

    private fun apply(c: Int, ix: Float, iy: Float) {
        val a = cA[c]; val b = cB[c]
        vx[a] -= ix * inverseMass[a]; vy[a] -= iy * inverseMass[a]
        spin[a] -= (rax[c] * iy - ray[c] * ix) * inverseInertia[a]
        if (b < MAX_BODIES) {
            vx[b] += ix * inverseMass[b]; vy[b] += iy * inverseMass[b]
            spin[b] += (rbx[c] * iy - rby[c] * ix) * inverseInertia[b]
        }
    }

    /** A one-sided constraint: at the tilt limit a body may turn back but not further. */
    private fun limitTilt(turn: FloatArray, applied: FloatArray) {
        for (i in 0 until count) {
            if (abs(angle[i]) < MAX_ANGLE) continue
            val side = if (angle[i] > 0f) 1f else -1f
            val old = applied[i]
            applied[i] = (old + turn[i] * side).coerceAtLeast(0f)
            turn[i] -= side * (applied[i] - old)
        }
    }

    private fun solveVelocity() {
        for (c in 0 until contacts) {
            val a = cA[c]; val b = cB[c]; val wall = b >= MAX_BODIES
            val tx = -ny[c]; val ty = nx[c]
            val sx = (if (wall) 0f else vx[b] - spin[b] * rby[c]) - (vx[a] - spin[a] * ray[c])
            val sy = (if (wall) 0f else vy[b] + spin[b] * rbx[c]) - (vy[a] + spin[a] * rax[c])
            val limit = FRICTION * impulseN[c]
            val oldT = impulseT[c]
            impulseT[c] = (oldT - (sx * tx + sy * ty) * massT[c]).coerceIn(-limit, limit)
            val dt = impulseT[c] - oldT
            apply(c, dt * tx, dt * ty)
            val oldN = impulseN[c]
            impulseN[c] = (oldN + (bounce[c] - normalVelocity(c, wall)) * massN[c]).coerceAtLeast(0f)
            val dn = impulseN[c] - oldN
            apply(c, dn * nx[c], dn * ny[c])
        }
    }

    private fun solveOverlap() {
        for (c in 0 until contacts) {
            val target = ((depth[c] - SLOP) * CORRECTION / STEP).coerceIn(0f, MAX_CORRECTION_SPEED)
            if (target == 0f && impulseP[c] == 0f) continue
            val a = cA[c]; val b = cB[c]; val wall = b >= MAX_BODIES
            val ax = pushX[a] - pushSpin[a] * ray[c]; val ay = pushY[a] + pushSpin[a] * rax[c]
            val bx = if (wall) 0f else pushX[b] - pushSpin[b] * rby[c]; val by = if (wall) 0f else pushY[b] + pushSpin[b] * rbx[c]
            val separating = (bx - ax) * nx[c] + (by - ay) * ny[c]
            val old = impulseP[c]
            impulseP[c] = (old + (target - separating) * massN[c]).coerceAtLeast(0f)
            val p = impulseP[c] - old
            val ix = p * nx[c]; val iy = p * ny[c]
            pushX[a] -= ix * inverseMass[a]; pushY[a] -= iy * inverseMass[a]
            pushSpin[a] -= (rax[c] * iy - ray[c] * ix) * inverseInertia[a]
            if (!wall) {
                pushX[b] += ix * inverseMass[b]; pushY[b] += iy * inverseMass[b]
                pushSpin[b] += (rbx[c] * iy - rby[c] * ix) * inverseInertia[b]
            }
        }
    }

    private fun integrate() {
        for (i in 0 until count) {
            // Below this speed a body moves less than half the thinnest bubble per step, so nothing is skipped over.
            val speed = sqrt(vx[i] * vx[i] + vy[i] * vy[i])
            if (speed > MAX_SPEED) { vx[i] *= MAX_SPEED / speed; vy[i] *= MAX_SPEED / speed }
            spin[i] = spin[i].coerceIn(-MAX_SPIN, MAX_SPIN)
            x[i] += (vx[i] + pushX[i]) * STEP
            y[i] += (vy[i] + pushY[i]) * STEP
            angle[i] += (spin[i] + pushSpin[i]) * STEP
            if (abs(angle[i]) > MAX_ANGLE) {
                angle[i] = angle[i].coerceIn(-MAX_ANGLE, MAX_ANGLE)
                if (spin[i] * angle[i] > 0f) spin[i] = 0f
            }
            contain(i)
        }
    }

    /** Last guarantee, independent of the solver: a bubble never leaves the chat viewport. */
    private fun contain(i: Int) {
        val c = abs(cos(angle[i])); val s = abs(sin(angle[i]))
        val ex = halfWidth[i] * c + halfHeight[i] * s; val ey = halfWidth[i] * s + halfHeight[i] * c
        val minX = -slack[i * 4] - LEAK + ex; val maxX = width + slack[i * 4 + 2] + LEAK - ex
        val minY = -slack[i * 4 + 1] - LEAK + ey; val maxY = height + slack[i * 4 + 3] + LEAK - ey
        x[i] = if (minX > maxX) (minX + maxX) / 2f else x[i].coerceIn(minX, maxX)
        y[i] = if (minY > maxY) (minY + maxY) / 2f else y[i].coerceIn(minY, maxY)
    }

    /** At rest means that nothing went anywhere for a while; tiny contact jitter does not count as movement. */
    private fun rest() {
        if (restSteps++ == 0) { mark(); return }
        if (restSteps <= REST_STEPS) return
        for (i in 0 until count) {
            if (abs(x[i] - markX[i]) > REST_DISTANCE || abs(y[i] - markY[i]) > REST_DISTANCE ||
                abs(angle[i] - markAngle[i]) * halfWidth[i] > REST_DISTANCE || abs(vx[i]) + abs(vy[i]) > REST_SPEED) { restSteps = 1; mark(); return }
        }
        sleeping = true
        for (i in 0 until count) { vx[i] = 0f; vy[i] = 0f; spin[i] = 0f }
    }
    private fun mark() { for (i in 0 until count) { markX[i] = x[i]; markY[i] = y[i]; markAngle[i] = angle[i] } }

    companion object {
        const val MAX_BODIES = 28
        const val STEP = 1f / 120f
        /** Real gravity crosses a phone screen in about 0.15 s; this scale reads as weight without a slam. */
        const val GRAVITY = 2400f
        const val MAX_SPEED = 1800f
        const val MAX_ANGLE = .22f
        const val OVERSIZED = .6f
        private const val SIDES = MAX_BODIES + 4
        private const val PAIR_KEYS = MAX_BODIES * SIDES * 4
        private const val MAX_CONTACTS = 512
        private const val MAX_SPIN = 3f
        private const val LINEAR_DAMPING = .5f
        private const val ANGULAR_DAMPING = 2.2f
        private const val RIGHTING = 9f
        private const val RESTITUTION = .2f
        private const val BOUNCE_SPEED = 90f
        private const val FRICTION = .32f
        private const val SLOP = .4f
        private const val CORRECTION = .25f
        private const val MAX_CORRECTION_SPEED = 420f
        private const val WALL_SPEED = 620f
        private const val AXIS_MARGIN = .3f
        private const val LEAK = 2f
        private const val PACKING = 8f
        private const val VELOCITY_ITERATIONS = 14
        private const val POSITION_ITERATIONS = 8
        private const val REST_STEPS = 45
        private const val REST_DISTANCE = 1f
        private const val REST_SPEED = 60f
        private const val CALM_AFTER = 2f
        private const val CALMING = 6f
        private const val WAKE_GRAVITY = .045f
    }
}

/** Critically soft springs that bring every bubble back to its own place. Offsets are dp from home. */
internal class GravityReturn(capacity: Int = GravityWorld.MAX_BODIES) {
    val dx = FloatArray(capacity); val dy = FloatArray(capacity); val angle = FloatArray(capacity)
    val vx = FloatArray(capacity); val vy = FloatArray(capacity); val spin = FloatArray(capacity)
    var count = 0; private set

    fun begin(bodies: Int) { count = bodies }

    /** Returns true while any bubble is still moving; at the end every offset is exactly zero. */
    fun advance(seconds: Float): Boolean {
        var left = seconds.coerceIn(0f, .05f)
        while (left > 0f) {
            val dt = minOf(left, 1f / 240f); left -= dt
            for (i in 0 until count) {
                vx[i] += (-STIFFNESS * dx[i] - DAMPING * vx[i]) * dt; dx[i] += vx[i] * dt
                vy[i] += (-STIFFNESS * dy[i] - DAMPING * vy[i]) * dt; dy[i] += vy[i] * dt
                spin[i] += (-STIFFNESS * angle[i] - DAMPING * spin[i]) * dt; angle[i] += spin[i] * dt
            }
        }
        for (i in 0 until count) {
            val near = abs(dx[i]) < .3f && abs(dy[i]) < .3f && abs(angle[i]) < .0015f
            val slow = abs(vx[i]) < 8f && abs(vy[i]) < 8f && abs(spin[i]) < .04f
            if (!near || !slow || !dx[i].isFinite()) { if (dx[i].isFinite() && dy[i].isFinite() && angle[i].isFinite()) return true }
        }
        for (i in 0 until count) { dx[i] = 0f; dy[i] = 0f; angle[i] = 0f; vx[i] = 0f; vy[i] = 0f; spin[i] = 0f }
        return false
    }

    private companion object {
        const val STIFFNESS = 190f
        const val DAMPING = 24.5f // ratio of about .89: arrives softly with no visible bounce
    }
}
