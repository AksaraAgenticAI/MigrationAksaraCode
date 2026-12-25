package my.aksara.nativeapp.feature.card

import java.io.File
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test

class PoemCardsTest {
    /** A stand-in for the real page: so many characters to a line, so many lines to a card. */
    private fun page(columns:Int,rows:Int):(String)->Boolean={text->text.split('\n').sumOf{maxOf(1,(it.length+columns-1)/columns)}<=rows}
    private fun words(text:String)=text.split(Regex("\\s+")).filter{it.isNotEmpty()}

    @Test fun stanzasAreDividedAtBlankLinesOnly() {
        assertEquals(listOf("a\nb","c","d"),PoemCards.stanzas("\n\na\nb\n\nc\n \t\n\nd\n"))
        assertEquals(listOf("a\nb"),PoemCards.stanzas("a\r\nb"))
        assertEquals(emptyList<String>(),PoemCards.stanzas(" \n\n "))
    }
    @Test fun aShortPoemIsOneCardAndKeepsItsShape() {
        assertEquals(listOf("a\nb\n\nc"),PoemCards.pack(listOf("a\nb","c"),fits=page(20,10)))
    }
    @Test fun aStanzaThatFitsACardIsNeverDivided() {
        val stanzas=listOf("1\n2\n3","4\n5\n6","7\n8\n9")
        assertEquals(stanzas,PoemCards.pack(stanzas,fits=page(20,5)))
        assertEquals(listOf("1\n2\n3\n\n4\n5\n6","7\n8\n9"),PoemCards.pack(stanzas,fits=page(20,7)))
    }
    @Test fun aLongStanzaIsDividedBetweenLinesThenBetweenWords() {
        assertEquals(listOf("1\n2","3\n4","5"),PoemCards.pack(listOf("1\n2\n3\n4\n5"),fits=page(20,2)))
        val prose=(1..60).joinToString(" "){"word$it"}
        val cards=PoemCards.pack(listOf(prose),fits=page(20,6))
        assertTrue(cards.size>1);assertEquals(prose,cards.joinToString(" "))
    }
    @Test fun aWordWithoutSpacesStillEndsAndKeepsItsPairs() {
        val text="\uD83D\uDE00".repeat(12)
        val cards=PoemCards.pack(listOf(text),fits={it.length<=9})
        assertEquals(text,cards.joinToString(""))
        cards.forEach{assertFalse(Character.isLowSurrogate(it.first()));assertFalse(Character.isHighSurrogate(it.last()))}
        assertEquals("abc",PoemCards.pack(listOf("abc"),fits={false}).joinToString(""))
    }
    @Test fun aVeryLongDraftStopsOnePastTheMost() {
        val cards=PoemCards.pack(listOf((1..5000).joinToString(" ")),fits=page(20,4))
        assertEquals(PoemCards.MOST+1,cards.size)
    }
    @Test fun everyPoemInAksaraKeepsAllItsWordsInOrder() {
        val poems=JSONArray(File("src/main/assets/karya-index.json").readText())
        assertTrue(poems.length()>30)
        for(i in 0 until poems.length()) {
            val lines=poems.getJSONObject(i).getJSONArray("lines")
            val text=(0 until lines.length()).joinToString("\n"){lines.getString(it)}
            for(rows in listOf(8,13)) {
                val cards=PoemCards.pack(PoemCards.stanzas(text),fits=page(42,rows))
                assertTrue("$i",cards.size<=PoemCards.MOST)
                assertEquals("$i",words(text),words(cards.joinToString("\n")))
            }
        }
    }
}
