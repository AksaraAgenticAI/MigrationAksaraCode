package my.aksara.nativeapp.core.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowingPiecesTest {
    private val reply = """
        # Rancangan

        Perenggan **pertama** dengan `kod`.
        Baris kedua.

        1. Satu

           Sambungan item satu.

        2. Dua
        3. Tiga

        **Tebal** di awal perenggan.

        - titik

        - titik lagi
          - anak

        ```kotlin
        val a = 1

        val b = 2
        ```

        > petikan

        ---

        2026 ialah tahun.

        Penutup.
    """.trimIndent()

    @Test fun nothingIsLostWhateverHasArrivedSoFar() {
        for (n in 0..reply.length) {
            val source = reply.take(n)
            assertEquals(source.filterNot(Char::isWhitespace), growingPieces(source).joinToString("").filterNot(Char::isWhitespace))
        }
    }
    @Test fun aPieceBeforeTheLastNeverChangesAgain() {
        var before = growingPieces("")
        for (n in 1..reply.length) {
            val now = growingPieces(reply.take(n))
            assertTrue("at $n: $before then $now", now.size >= before.size && now.take(before.size - 1) == before.dropLast(1))
            before = now
        }
    }
    @Test fun listsAndCodeStayWhole() {
        val pieces = growingPieces(reply)
        assertTrue(pieces.toString(), pieces.any { it.startsWith("1. Satu") && it.endsWith("3. Tiga") })
        assertTrue(pieces.any { it.startsWith("- titik") && it.endsWith("- anak") })
        assertTrue(pieces.any { it.startsWith("```kotlin") && it.endsWith("```") })
        assertEquals("Penutup.", pieces.last())
        assertEquals(10, pieces.size)
    }
    @Test fun whatReachesOverAnEmptyLineIsNotCut() {
        for (source in listOf("Lihat [sini][1].\n\nLagi.\n\n[1]: https://example.org", "\$\$\na\n\nb\n\$\$\n\nLagi", "<pre>\na\n\nb</pre>\n\nLagi"))
            assertEquals(listOf(source), growingPieces(source))
    }
    @Test fun aLongReplyIsNotReadAgainForEveryWord() {
        val long = (1..60).joinToString("\n\n") { "Perenggan $it " + "perkataan ".repeat(20).trim() }
        var whole = 0L; var tail = 0L
        for (n in 1..long.length step 40) { whole += n; tail += growingPieces(long.take(n)).last().length }
        assertTrue("whole $whole, tail $tail", tail * 40 < whole)
    }
}
