package my.aksara.nativeapp.core.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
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
    @Test fun incrementalCursorMatchesLegacyAcrossEveryFragmentBoundaryAndRewrites() {
        val examples = listOf(reply,
            "A\r\n\r\nB\r\n\r\n1. C\n\n- next\n\nZ",
            "Paragraph one.\n\nParagraph two with [ref][later].\n\n[later]: https://example.org",
            "A paragraph.\n\nMore.\n\n\$\$\na+b\n\$\$\n\nMath",
            "A\n\nB\n\n<PRE>\nC\n\nD</PRE>",
            "A\n\n| Head | Other |\n| --- | --- |\n| C | D |\n\n~~~kotlin\ncode\n\nmore\n~~~\n\n最後 😊")
        val cursor=GrowingPiecesCursor()
        for(source in examples){
            for(n in 0..source.length){
                val prefix=source.take(n)
                assertEquals("prefix $n of $source",legacyGrowingPieces(prefix),cursor.split(prefix))
            }
            // A caller changing from table/code segmentation or replacing the response
            // must not retain old paragraphs or a sticky whole-text marker.
            val replacement="Rewritten\n\nAnother paragraph."
            assertEquals(legacyGrowingPieces(replacement),cursor.split(replacement))
            assertEquals(listOf(""),cursor.split(""))
        }
    }

    @Test fun nineToFifteenChapterStreamRetainsEveryBlockAndReducesLineWork() {
        for(chapters in listOf(9,15)){
            val source=(1..chapters).joinToString("\n\n"){ chapter->
                "# Bab $chapter\n\n"+(1..24).joinToString("\n\n"){ paragraph->
                    "Perenggan $paragraph **tebal** dan `kod` dengan isi yang panjang. ".repeat(5).trimEnd()
                }
            }
            val cursor=GrowingPiecesCursor()
            var legacyChars=0L
            var previous:List<String>?=null
            var end=0
            while(end<source.length){
                end=minOf(source.length,end+73)
                val prefix=source.take(end)
                legacyChars+=prefix.length
                val next=cursor.split(prefix)
                assertEquals(legacyGrowingPieces(prefix),next)
                // Confirm actual object reuse for completed blocks, not only value equality.
                previous?.let { old-> for(i in 0 until minOf(old.size-2,next.size-1)) {
                    if(old[i]==next[i]) assertSame(old[i],next[i])
                }}
                previous=next
            }
            assertEquals(legacyGrowingPieces(source),cursor.split(source))
            println("chapters=$chapters chars=${source.length} baselineLineChars=$legacyChars incrementalLineChars=${cursor.scannedChars}")
            assertTrue("baseline=$legacyChars cursor=${cursor.scannedChars}",cursor.scannedChars * 30 < legacyChars)
        }
    }

    @Test fun aLongReplyIsNotReadAgainForEveryWord() {
        val long = (1..60).joinToString("\n\n") { "Perenggan $it " + "perkataan ".repeat(20).trim() }
        var whole = 0L; var tail = 0L
        for (n in 1..long.length step 40) { whole += n; tail += growingPieces(long.take(n)).last().length }
        assertTrue("whole $whole, tail $tail", tail * 40 < whole)
    }
}

// Exact pre-V3 partitioner retained as a test oracle for every streamed prefix.
/** What reaches over an empty line: definitions of links, mathematics, and HTML that does not end there. */
private val legacyReachesFurther=Regex("""(?im)^ {0,3}\[[^\]\n]+]:|<(?:pre|script|style|textarea|!--)""")
private val legacyListMarker=Regex("""^\s*(?:[-+*]|\d{1,9}[.)])(?:\s|$)""")
/** A line that is still being written and may yet become a list. */
private val legacyUndecided=Regex("""^(?:[-+*]{1,2}|\d{1,9}[.)]?)$""")

/**
 * Cuts Markdown that is still growing where one block has certainly ended and the next begins, so that a piece before the
 * last never changes again by what is written after it. Together the pieces are the whole text; only the empty lines
 * between them are left out. Where that is not certain the text stays in one piece.
 */
private fun legacyGrowingPieces(source:String):List<String> {
    if(chatMathCandidate(source)||legacyReachesFurther.containsMatchIn(source))return listOf(source)
    val pieces=ArrayList<String>()
    var start=0;var end=0;var at=0
    var afterEmpty=false;var list=false;var fence:String?=null
    while(at<source.length) {
        val stop=source.indexOf('\n',at).let{if(it<0)source.length else it}
        val line=source.substring(at,stop).removeSuffix("\r")
        val code=fence
        if(line.isBlank()){if(code==null)afterEmpty=true}
        else {
            val body=line.trimStart()
            if(code!=null){if(body.startsWith(code)&&body.trimEnd().all{it==code[0]})fence=null}
            else {
                val marked=legacyListMarker.containsMatchIn(line)
                if(afterEmpty&&end>start&&!line[0].isWhitespace()&&!(marked&&list)&&!(stop==source.length&&legacyUndecided.matches(line.trimEnd()))){
                    pieces+=source.substring(start,end)
                    start=at;list=false
                }
                if(marked)list=true
                if(body.startsWith("```")||body.startsWith("~~~"))fence=body.takeWhile{it==body[0]}
            }
            afterEmpty=false;end=at+line.length
        }
        at=stop+1
    }
    pieces+=source.substring(start)
    return pieces
}
