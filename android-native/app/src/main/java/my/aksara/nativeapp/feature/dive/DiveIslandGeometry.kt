package my.aksara.nativeapp.feature.dive

import kotlin.math.abs

/** Pixel geometry, independent of WindowManager so changes can be tested without a phone. */
internal object DiveIslandGeometry {
    internal data class Cutout(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun width() = right - left
        fun height() = bottom - top
        fun centerX() = (left + right) / 2
    }

    // Adapted from Dynamic-Island-Android IslandOverlay.computeGeo(), MIT,
    // pinned f9173d680cf9fda1f604b81a3f12d72ff9cf0075:
    // https://github.com/ajitpal/dynamic-island-android/blob/f9173d680cf9fda1f604b81a3f12d72ff9cf0075/app/src/main/java/com/ajit/dynamicisland/ui/IslandOverlay.kt
    // Aksara uses the cutout only to align a control panel BELOW the system bar.
    // Do not obscure the camera/status bar or recreate the upstream idle hole.
    fun selectPunchHole(rects: List<Cutout>, screenWidth: Int, statusBarHeight: Int): Cutout? =
        rects.filter {
            it.top < statusBarHeight &&
                it.width() in 1 until screenWidth / 4 &&
                it.height() in 1..statusBarHeight * 2
        }.minByOrNull { abs(it.centerX() - screenWidth / 2) }

    data class Position(val centerOffset: Int, val top: Int, val maximumWidth: Int)

    fun position(
        boundsWidth: Int,
        statusBarHeight: Int,
        safeLeft: Int,
        safeRight: Int,
        cutouts: List<Cutout>,
        preferredWidth: Int,
        margin: Int,
    ): Position {
        val left = safeLeft.coerceAtLeast(0) + margin
        val right = boundsWidth - safeRight.coerceAtLeast(0) - margin
        val width = minOf(preferredWidth, (right - left).coerceAtLeast(1))
        val minCenter = left + width / 2
        val maxCenter = (right - width / 2).coerceAtLeast(minCenter)
        val center = (selectPunchHole(cutouts, boundsWidth, statusBarHeight)?.centerX()
            ?: boundsWidth / 2).coerceIn(minCenter, maxCenter)
        val obstruction = cutouts.filter { it.top < statusBarHeight && it.bottom > 0 }
            .maxOfOrNull { it.bottom } ?: 0
        return Position(center - boundsWidth / 2, maxOf(statusBarHeight, obstruction) + margin, width)
    }
}
