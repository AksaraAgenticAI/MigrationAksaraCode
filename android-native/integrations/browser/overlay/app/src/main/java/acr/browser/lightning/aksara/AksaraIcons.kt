/*
 * SPDX-License-Identifier: MPL-2.0
 */
package acr.browser.lightning.aksara

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Aksara's line icons: its 24-unit grid, 1.5-unit stroke and, where it has the same icon, its geometry. */
internal object AksaraIcons {
    val Back = icon("M19 12H5m7-7-7 7 7 7")
    val Forward = icon("M5 12h14m-7-7 7 7-7 7")
    val Search = icon("M10.5 3.5a7 7 0 1 0 0 14a7 7 0 1 0 0-14Zm5.5 12.5 5 5")
    val Lock = icon("M5 10h14v11H5ZM8 10V6a4 4 0 0 1 8 0v4M12 14v3")
    val Unlocked = icon("M5 10h14v11H5ZM8 10V6a4 4 0 0 1 7.6-1.8M12 14v3")
    val Refresh = icon("M20 7a8 8 0 1 0 0 10M20 3v5h-5")
    val Close = icon("m6 6 12 12M6 18 18 6")
    val Add = icon("M12 5v14M5 12h14")
    val Menu = icon("M5 9h14M5 15h14")
    val Star = icon("M7 4h10v16l-5-4-5 4Z")
    val StarFilled = icon("M7 4h10v16l-5-4-5 4Z", filled = true)
    val Clock = icon("M12 3a9 9 0 1 1 0 18a9 9 0 1 1 0-18ZM12 7v5l3 2")
    val Download = icon("M12 3v12m-5-5 5 5 5-5M4 17v4h16v-4")
    val Share = icon(
        "M6 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6ZM18 8a3 3 0 1 0 0-6 3 3 0 0 0 0 6ZM18 22a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z" +
            "M8.5 10.5l7-5M8.5 13.5l7 5"
    )
    val Home = icon("m3 10 9-7 9 7M5 9v12h14V9M9 21v-8h6v8")
    val Copy = icon("M8 8h12v13H8ZM16 8V4H4v13h4")
    val Settings = icon(
        "M12 3l2 3 4-1 2 4-3 3 3 3-2 4-4-1-2 3-2-3-4 1-2-4 3-3-3-3 2-4 4 1zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6Z"
    )
    val Private = icon(
        "M3.5 11h17M6.5 11 8 5h8l1.5 6M7.5 14a2.7 2.7 0 1 0 0 5.4 2.7 2.7 0 1 0 0-5.4ZM16.5 14a2.7 2.7 0 1 0 0 5.4 " +
            "2.7 2.7 0 1 0 0-5.4ZM10.2 16.4h3.6"
    )
    val Shield = icon("M12 2 4 5v6c0 5.4 3.6 9.4 8 11 4.4-1.6 8-5.6 8-11V5l-8-3Zm-3 10 2 2 4-4")
    val Desktop = icon("M3 4h18v12H3ZM9 20h6M12 16v4")
    val Tab = icon("M8 4h8a4 4 0 0 1 4 4v8a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4V8a4 4 0 0 1 4-4Z")
    val AddHome = icon("M6 3h12v18H6ZM12 9v6M9 12h6")
    val Page = icon("M12 2a10 10 0 1 0 0 20a10 10 0 0 0 0-20ZM2 12h20M12 2c-3 3-3 17 0 20M12 2c3 3 3 17 0 20")

    private fun icon(path: String, filled: Boolean = false): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                fill = if (filled) SolidColor(Color.Black) else null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.5f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ).build()
}
