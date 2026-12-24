package my.aksara.nativeapp.core.design

import org.junit.Assert.*
import org.junit.Test

class MarkdownSegmentsTest {
    private val table="| Perkara | Nilai |\n| --- | --- |\n| Satu | 1 |\n"
    private val reply="Pengenalan\n\n$table\nAyat.\n\n```kotlin\nval satu = 1\n```\n\nPenutup\n\n$table\nTamat"

    @Test fun findsCodeAndTablesInOrder() {
        val parts=markdownSegments(reply)
        assertEquals(listOf(null,"kotlin",null),parts.map{it.language})
        assertEquals("val satu = 1\n",parts[1].text)
        assertEquals(listOf(true,false,true),parts[0].blocks.map{it is MarkdownTable.Block.Text})
        assertEquals(listOf(true,false,true),parts[2].blocks.map{it is MarkdownTable.Block.Text})
        assertTrue(parts[1].blocks.isEmpty())
    }

    @Test fun anEmptyOrUnclosedReplyStaysText() {
        for(source in listOf("","Satu","```kotlin\nval satu = 1")) {
            val part=markdownSegments(source).single()
            assertNull(part.language)
            assertEquals(source,part.text)
        }
    }

    /** Every prefix of a reply, as it arrives, must show exactly what reading it from the start would show. */
    @Test fun readingOnFromWhatIsShownChangesNothing() {
        var shown=emptyList<MarkdownSegment>()
        for(length in 0..reply.length) {
            shown=markdownSegments(reply.take(length),shown)
            val fresh=markdownSegments(reply.take(length))
            assertEquals(fresh.map{Triple(it.text,it.language,it.blocks)},shown.map{Triple(it.text,it.language,it.blocks)})
        }
    }

    @Test fun whatDidNotChangeKeepsItsInstance() {
        val shown=markdownSegments(reply)
        val next=markdownSegments("$reply bersambung",shown)
        assertSame(shown[0],next[0])
        assertSame(shown[1],next[1])
        assertNotSame(shown[2],next[2])
        assertSame(shown[2].blocks[1],next[2].blocks[1])
    }
}
