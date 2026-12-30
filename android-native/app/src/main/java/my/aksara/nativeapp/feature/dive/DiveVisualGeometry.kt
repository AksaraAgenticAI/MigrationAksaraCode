package my.aksara.nativeapp.feature.dive

/**
 * Local visual-action grounding; no provider payload carries a screen origin or OS window id.
 *
 * Adapted from Freedive `AgentGeometry.kt` WindowBounds, `AgentGesture.kt`
 * surface/agentPress, and `AgentVision.kt` ScreenFrame/native mask geometry,
 * MIT, Copyright (c) 2026 Larry Wang, pinned
 * 231a5fb9155ac2b49ae3afd0502310d77be811e8. Aksara maps normalized
 * model coordinates back into the captured window and proves conservative
 * rectangular coverage after excluding higher windows, overlays, and masks.
 *
 * This helper cannot grant capture permission or identify a safe foreground
 * window. Callers must supply only current live geometry and independently
 * validate generation, revision, active/focused window, consent, privacy,
 * fresh pixel evidence, user approval and callback outcome.
 */
internal object DiveVisualGeometry {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Long get() = right.toLong() - left
        val height: Long get() = bottom.toLong() - top
        val valid: Boolean get() = width in 1..Int.MAX_VALUE.toLong() &&
            height in 1..Int.MAX_VALUE.toLong()

        fun contains(other: Bounds): Boolean = valid && other.valid &&
            other.left >= left && other.top >= top &&
            other.right <= right && other.bottom <= bottom

        fun intersects(other: Bounds): Boolean = valid && other.valid &&
            left < other.right && right > other.left &&
            top < other.bottom && bottom > other.top

        fun intersection(other: Bounds): Bounds? =
            if (!intersects(other)) null else Bounds(maxOf(left, other.left), maxOf(top, other.top),
                minOf(right, other.right), minOf(bottom, other.bottom))
    }

    data class Point(val x: Int, val y: Int)

    private const val NORMALIZED = 1000L

    /**
     * Both axes use captured-window coordinates, not display dimensions.
     * Preserve half-pixel precision until rounding, and keep the maximum
     * coordinate inside the exclusive right/bottom bounds.
     */
    fun mapPoint(window: Bounds, x: Int, y: Int): Point? {
        if (!window.valid || x !in 0..NORMALIZED.toInt() || y !in 0..NORMALIZED.toInt()) return null
        fun pixel(origin: Int, span: Long, value: Int): Int =
            (origin.toLong() + ((value.toLong() * span + NORMALIZED / 2) / NORMALIZED)
                .coerceIn(0, span - 1)).toInt()
        return Point(pixel(window.left, window.width, x), pixel(window.top, window.height, y))
    }

    /** A conservative screen rectangle enclosing the entire normalized box. */
    fun mapBox(window: Bounds, left: Int, top: Int, right: Int, bottom: Int): Bounds? {
        if (!window.valid || left !in 0..NORMALIZED.toInt() || top !in 0..NORMALIZED.toInt() ||
            right !in 0..NORMALIZED.toInt() || bottom !in 0..NORMALIZED.toInt() ||
            left >= right || top >= bottom) return null
        fun lower(origin: Int, span: Long, value: Int) =
            (origin.toLong() + value.toLong() * span / NORMALIZED).toInt()
        fun upper(origin: Int, span: Long, value: Int) =
            (origin.toLong() + (value.toLong() * span + NORMALIZED - 1) / NORMALIZED).toInt()
        return Bounds(lower(window.left, window.width, left), lower(window.top, window.height, top),
            upper(window.left, window.width, right), upper(window.top, window.height, bottom))
            .takeIf(window::contains)
    }

    /** Center of a proven target rectangle, never the exclusive right/bottom edge. */
    fun center(target: Bounds): Point? = if (!target.valid) null else Point(
        (target.left.toLong() + (target.width - 1) / 2).toInt(),
        (target.top.toLong() + (target.height - 1) / 2).toInt(),
    )

    /** The contact/gesture corridor must be wholly inside the focused unobscured window. */
    fun corridor(window: Bounds, start: Point, end: Point = start, radiusPx: Int = 0): Bounds? {
        if (!window.valid || radiusPx < 0) return null
        val l = minOf(start.x, end.x).toLong() - radiusPx
        val t = minOf(start.y, end.y).toLong() - radiusPx
        val r = maxOf(start.x, end.x).toLong() + radiusPx + 1
        val b = maxOf(start.y, end.y).toLong() + radiusPx + 1
        if (l < Int.MIN_VALUE || t < Int.MIN_VALUE || r > Int.MAX_VALUE || b > Int.MAX_VALUE) return null
        return Bounds(l.toInt(), t.toInt(), r.toInt(), b.toInt()).takeIf(window::contains)
    }

    /**
     * Equivalent conservative proof to subtracting each rectangular blocker
     * from the application Region then checking that the Region covers the
     * contact rectangle. Bounding rectangles deliberately err toward refusal
     * for non-rectangular windows. Unknown/invalid blocker geometry fails closed.
     */
    fun isUnobscured(window: Bounds, target: Bounds, blockers: List<Bounds>): Boolean =
        window.contains(target) && blockers.all { it.valid && !it.intersects(target) }

    /** Clip a screen-space privacy mask to native screenshot coordinates, before any interpolation. */
    fun safeMaskRelative(window: Bounds, mask: Bounds): Bounds? {
        if (!window.valid || !mask.valid) return null
        val overlap = window.intersection(mask) ?: return null
        return Bounds((overlap.left.toLong() - window.left).toInt(),
            (overlap.top.toLong() - window.top).toInt(),
            (overlap.right.toLong() - window.left).toInt(),
            (overlap.bottom.toLong() - window.top).toInt())
    }

    /** Both timestamps must belong to one monotonic clock; future/expired frames are not current. */
    fun isFresh(capturedAtMs: Long, nowMs: Long, maxAgeMs: Long): Boolean =
        capturedAtMs >= 0 && nowMs >= capturedAtMs && maxAgeMs >= 0 &&
            nowMs - capturedAtMs <= maxAgeMs
}
