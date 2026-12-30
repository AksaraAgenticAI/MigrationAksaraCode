/* SPDX-License-Identifier: GPL-3.0-or-later */
package my.aksara.look

/** The canonical ordinary UI mapping, shared by Compose and native Android Views. */
fun aksaraDrawnWeight(requested: Int, glass: Boolean): Int {
    val base = when (requested) {
        400 -> 500
        450 -> 550
        500 -> 600
        550 -> 650
        600, 650 -> 700
        else -> requested.coerceIn(1, 1000)
    }
    return if (glass && requested in 400..650) minOf(base + 50, 700) else base
}
