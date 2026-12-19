package my.aksara.nativeapp.feature.chat

import org.junit.Assert.*
import org.junit.Test

class LoveQuotationTest {
    private val row=PhilosophyQuote("key","Jane Austen","Persuasion","Kau menusuk jiwaku.",
        "https://www.gutenberg.org/ebooks/105","Philosophy of Love","You pierce my soul.","Chapter 23","Public domain (US)")

    @Test fun loveReceiptContainsOnlyTranslationAndPlainCredit(){
        assertEquals("Kau menusuk jiwaku.\n\nJane Austen · Persuasion",row.answer)
        assertEquals("Jane Austen · Persuasion",loveAttribution(compactPhilosophyAttribution(row.answer)))
        assertFalse(row.answer.contains(row.url))
        assertFalse(row.answer.contains(row.original))
    }
    @Test fun otherCategoriesAndLegacyLinksStayClickable(){
        val other=row.copy(category="Stoicism")
        assertEquals("“"+row.translation+"”\n\nJane Austen • [Source]("+row.url+")",other.answer)
        assertNull(loveAttribution(other.answer))
        val old="Quote\n\nJane Austen · Persuasion · [Source]("+row.url+")"
        assertNull(loveAttribution(compactPhilosophyAttribution(old)))
    }
}
