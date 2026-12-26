package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** What a request says about a CSV or TSV file: figures from every row, whole rows only, and never a silent cut. */
class DocumentTableTest {
    private fun request(text: String, name: String = "sales.csv") = runBlocking {
        AttachedDocuments.forRequest(text, name, DocumentTextChunker.WHOLE_CHARS) { part, title, room -> DocumentTextChunker.lexical("total", part, title, room).text }
    }
    private fun figures(text: String, tabs: Boolean = false) = DocumentTable.read(text, tabs)!!.render(Int.MAX_VALUE)

    @Test fun aValueBeyondTheLimitStillCounts() {
        val rows = (1..7_998).map { "$it,1" } + "7999,999999"
        val sent = request("id,amount\n" + rows.joinToString("\n") + "\n")
        assertTrue(sent.length <= DocumentTextChunker.WHOLE_CHARS)
        assertTrue(sent.take(400), sent.contains(": 7999 rows, 2 columns.")); assertTrue(sent.contains("\"amount\": 7999 filled, 0 empty, sum 1007997, "))
        val included = Regex("Only the first (\\d+) rows follow; (\\d+) rows are not included").find(sent)!!.groupValues
        assertEquals(7_999, included[1].toInt() + included[2].toInt())
        assertEquals("As many rows as it says, and the last one is whole", "${included[1]},1", sent.trimEnd().lines().last())
    }
    @Test fun aTableThatFitsIsCompleteAndSaysSo() {
        val table = "name,score\n\"a,b\",2\nc,\nd,4"
        val sent = request(table)
        assertTrue(sent.contains("are complete")); assertTrue(sent.endsWith(table)); assertFalse(sent.contains("Only the first"))
        assertTrue(sent.contains("\"score\": 2 filled, 1 empty, sum 6, mean 3, min 2, max 4")); assertTrue(sent.contains("\"name\": 3 filled, 0 empty\n"))
    }
    @Test fun aRowWithLineBreaksInQuotesIsNeverSplit() {
        val row = "x,\"first line\nsecond line, with a comma\nand a \"\"quote\"\"\",5\r\n"
        val sent = request("id,note,amount\r\n" + row.repeat(1_200))
        assertTrue(sent.contains(": 1200 rows, 3 columns.")); assertTrue(sent.contains("sum 6000"))
        assertTrue("The excerpt ends where a record ends", sent.endsWith(row))
        assertEquals(Regex("Only the first (\\d+)").find(sent)!!.groupValues[1].toInt(), sent.split("first line\n").size - 1)
    }
    @Test fun numbersAreAddedExactly() {
        assertTrue(figures("v,w\n0.1,1\n0.2,1\n0.3,x\n").contains("\"v\": 3 filled, 0 empty, sum 0.6, mean 0.2, min 0.1, max 0.3"))
        assertTrue("A column with words has no total", figures("v,w\n1,1\n2,x\n").contains("\"w\": 2 filled, 0 empty\n"))
        assertTrue(figures("a;b\n1;2,5\n").contains("\"b\": 1 filled, 0 empty\n"))
    }
    @Test fun theFiguresAreNeitherTakenForACardNumberNorRevealOne() {
        val sent = figures("k,v,big,card\n" + (1..7).joinToString("\n") { "$it,${it * it}.1,999999999999,411111111111111$it" })
        assertTrue(sent, sent.contains("\"v\": 7 filled, 0 empty, sum 140.7, mean 20.1,")); assertTrue(sent, sent.contains("sum 6,999,999,999,993, "))
        assertTrue(sent.contains("\"card\": 7 filled, 0 empty\n"))
        val calculated = figures("v,big\n" + listOf(1, 1, 5).joinToString("\n") { "$it,99999999999$it" }).substringBefore("\n\n")
        assertTrue(calculated, calculated.contains("mean 2.333333333333 (rounded),"))
        assertFalse(calculated, my.aksara.nativeapp.core.network.NativeSensitiveInput.protectedMaterial(calculated))
    }
    @Test fun aRoundedFigureSaysSoAndAnExactOneIsNotTouched() {
        val exact = figures("v\n1.123456789\n1.123456789\n")
        assertTrue(exact, exact.contains("sum 2.246913578, mean 1.123456789, min 1.123456789, max 1.123456789\n")); assertFalse(exact.contains("rounded"))
        val long = figures("v\n0.12345678901234567\n")
        assertTrue(long, long.contains("sum 0.123456789012 (rounded), mean 0.123456789012 (rounded), min 0.123456789012 (rounded)"))
        assertTrue(figures("v\n0.00000000000001\n").contains("sum 0 (rounded)")); assertTrue(figures("v\n1\n2\n").contains("mean 1.5,"))
    }
    @Test fun aRecordOfEmptyCellsIsARow() {
        val sent = figures("name,score\nA,2\n,\n\nB,4\n")
        assertTrue(sent, sent.contains(": 3 rows, 2 columns.")); assertTrue(sent, sent.contains(" 1 of the rows have only empty cells."))
        assertTrue(sent.contains("\"name\": 2 filled, 1 empty")); assertTrue(sent.contains("\"score\": 2 filled, 1 empty, sum 6, mean 3,"))
        assertTrue("Without a line break at the end", figures("a,b\n1,2\n,").contains(": 2 rows"))
        assertTrue("One column: quotes make the record, a blank line does not", figures("a\n1\n\n\"\"\n").contains(": 2 rows"))
        assertTrue("Spacing before the names is not data", figures(",\nname,score\nA,2\n").contains("\"score\": 1 filled, 0 empty, sum 2"))
    }
    @Test fun aFileWithoutColumnNamesLosesNoRow() {
        val sent = figures("1\t2\n3\t4\n", tabs = true)
        assertTrue(sent.contains(": 2 rows")); assertTrue(sent.contains("no line of column names")); assertTrue(sent.contains("\"column 2\": 2 filled, 0 empty, sum 6"))
    }
    @Test fun unevenRowsAreCountedAndLeftOut() {
        val sent = figures("a,b\n1,2\n3\n\n4,5\n")
        assertTrue(sent.contains(": 3 rows")); assertTrue(sent.contains("1 rows have a different number of cells")); assertTrue(sent.contains("sum 7"))
    }
    @Test fun aQuoteThatNeverClosesIsNotGuessed() {
        assertNull(DocumentTable.read("a,b\n\"1,2\n3,4", false))
        val sent = request("a,b\n\"" + "1,2\n".repeat(20_000))
        assertTrue(sent.startsWith("[This table could not be calculated")); assertTrue(sent.length <= DocumentTextChunker.WHOLE_CHARS)
    }
    @Test fun attachedFilesKeepTheirMarksAndShareTheRoom() {
        val table = "id,amount\n" + (1..9_000).joinToString("\n") { "$it,2" }
        val note = "Deadline is Friday."
        val sent = request(AttachedDocuments.join(listOf("sales.csv" to table, "note.txt" to note)), "sales.csv, note.txt")
        assertTrue(sent.length <= DocumentTextChunker.WHOLE_CHARS); assertTrue(sent.contains("sum 18000"))
        assertTrue("A long table does not push out the other file", sent.endsWith("[DOKUMEN: note.txt]\n$note\n[TAMAT DOKUMEN]"))
        val alone = request(AttachedDocuments.join(listOf("sales.csv" to table)))
        assertTrue(alone.startsWith("[DOKUMEN: sales.csv]\n[Table calculated on the phone")); assertTrue(alone.endsWith("\n[TAMAT DOKUMEN]"))
    }
    @Test fun otherDocumentsAreUntouched() {
        val text = AttachedDocuments.join(listOf("a.txt" to "one", "b.md" to "two")); assertEquals(text, request(text, "a.txt, b.md"))
        assertTrue(request("word ".repeat(20_000), "long.txt").startsWith("[Excerpts: "))
        assertEquals("", request("", ""))
    }
    @Test fun roomIsSharedFairly() {
        assertEquals(listOf(10, 45, 45), AttachedDocuments.shares(listOf(10, 500, 500), 100)); assertEquals(listOf(5, 7), AttachedDocuments.shares(listOf(5, 7), 100))
    }
}
