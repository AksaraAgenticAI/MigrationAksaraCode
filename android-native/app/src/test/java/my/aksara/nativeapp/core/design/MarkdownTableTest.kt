package my.aksara.nativeapp.core.design

import org.junit.Assert.*
import org.junit.Test

class MarkdownTableTest {
    @Test fun wellFormedTablesAreExtractedBetweenProse() {
        val blocks=MarkdownTable.split("Intro\n\n| Name | Size |\n|:---|---:|\n| `a|b` | 1 |\n| c \\| d | 22 |\n\nOutro")
        assertEquals(3,blocks.size)
        val grid=(blocks[1] as MarkdownTable.Block.Grid).table
        assertEquals(listOf("Name","Size"),grid.header)
        assertEquals(listOf(MarkdownTable.Align.START,MarkdownTable.Align.END),grid.align)
        assertEquals(listOf(listOf("`a|b`","1"),listOf("c | d","22")),grid.rows)
        assertEquals("Intro",(blocks[0] as MarkdownTable.Block.Text).text)
        assertTrue((blocks[2] as MarkdownTable.Block.Text).text.contains("Outro"))
    }
    @Test fun malformedTablesStayText() {
        for(source in listOf("a | b\nnot a delimiter","| a | b |\n|---|\n| 1 | 2 |","plain text","| a |\n|--|"))
            assertTrue(source,MarkdownTable.split(source).none{it is MarkdownTable.Block.Grid})
    }
    @Test fun shortRowsArePaddedAndWideTablesKeepEveryColumn() {
        val header=(1..12).joinToString("|","|","|"){"c$it"}
        val delimiter=(1..12).joinToString("|","|","|"){"---"}
        val grid=(MarkdownTable.split("$header\n$delimiter\n| x |").single() as MarkdownTable.Block.Grid).table
        assertEquals(12,grid.header.size)
        assertEquals(12,grid.rows.single().size)
        assertEquals("x",grid.rows.single()[0])
    }
    @Test fun proseWithoutPipesPreservesWhitespaceLikeTheTableScanner() {
        for((source,expected) in listOf(
            "" to "", "\n\n" to "\n\n", " \n\t\r\n" to " \n\t\r\n",
            "\nIntro\n\nOutro\n\n" to "\nIntro\n\nOutro", "Title\r\nBody\r\n" to "Title\r\nBody\r",
            "Intro\n \n" to "Intro\n ", "**tebal** \uD83C\uDF37" to "**tebal** \uD83C\uDF37"
        )) assertEquals(source, listOf(MarkdownTable.Block.Text(expected)), MarkdownTable.split(source))
    }
    @Test fun aPipeFreeLineBeforeAValidTableDoesNotHideIt() {
        val source="Intro\n| a | b |\n|---|---|\n| 1 | 2 |\nOutro\n"
        val blocks=MarkdownTable.split(source)
        assertEquals(MarkdownTable.Block.Text("Intro"),blocks.first())
        assertEquals(listOf(listOf("1","2")),(blocks[1] as MarkdownTable.Block.Grid).table.rows)
        assertEquals(MarkdownTable.Block.Text("Outro"),blocks.last())
    }
    @Test fun inlineCodeAndBoldAreStyledWithoutMarkers() {
        val text=MarkdownTable.inline("**ok** `npm test`",androidx.compose.ui.text.SpanStyle())
        assertEquals("ok npm test",text.text)
    }
}
