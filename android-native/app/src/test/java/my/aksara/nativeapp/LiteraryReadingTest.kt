package my.aksara.nativeapp

import my.aksara.nativeapp.feature.chat.quoteOfDay
import my.aksara.nativeapp.feature.library.*
import org.junit.Assert.*
import org.junit.Test

class LiteraryReadingTest {
    @Test fun wrappedProseIsJoinedAndVerseKeepsItsLines(){
        val prose="It is a truth universally acknowledged, that a single man in possession\r\nof a good fortune, must be in want of a wife.\r\n"
        val text="CHAPTER I\r\n\r\n"+prose+"\r\n  Tiger, tiger,\r\n  burning bright\r\n"
        val blocks=readingBlocks(text)
        assertEquals(3,blocks.size)
        assertTrue(blocks[0].heading);assertFalse(blocks[1].heading)
        assertEquals("It is a truth universally acknowledged, that a single man in possession of a good fortune, must be in want of a wife.",blocks[1].text)
        assertTrue(blocks[2].verse);assertTrue(blocks[2].text.contains('\n'))
    }
    @Test fun noWordIsLostAndOffsetsAreOrdered(){
        val text=(1..400).joinToString("\n\n"){p->(1..(p%90+1)).joinToString(if(p%3==0)"\n" else " "){"word$p-$it"}}+" "+"z".repeat(6000)
        val blocks=readingBlocks(text)
        fun words(value:String)=value.split(Regex("\\s+")).filter(String::isNotBlank)
        assertEquals(words(text).joinToString(""),words(blocks.joinToString(" "){it.text}).joinToString(""))
        blocks.zipWithNext().forEach{(a,b)->assertTrue(a.end<=b.start+1&&a.start<=b.start)}
        assertTrue(readingBlocks("").isEmpty())
    }
    @Test fun positionRoundTripsAndProgressIsMeasured(){
        val blocks=listOf(ReadingBlock("a",0,100),ReadingBlock("b",102,302),ReadingBlock("c",304,404))
        assertEquals(1,readingBlockAt(blocks,202));assertEquals(1,readingBlockAt(blocks,303));assertEquals(0,readingBlockAt(blocks,-5));assertEquals(2,readingBlockAt(blocks,9999))
        assertEquals(202,readingPosition(blocks,1,.5f));assertEquals(0,readingPosition(blocks,9,.5f))
        assertEquals(.5f,readingProgress(202,404,false),0f);assertEquals(1f,readingProgress(390,404,true),0f);assertEquals(0f,readingProgress(0,0,true),0f)
    }
    @Test fun italicsMarkersAreRenderedNotLost(){
        assertEquals("He said no to snake_case_name and _open",readingItalics("He said _no_ to snake_case_name and _open").text)
        assertEquals(1,readingItalics("_a b_").spanStyles.size)
    }
    @Test fun generatedCoverIsStableAndCarriesOnlyTheBooksOwnWords(){
        val cover=generatedCover(2680," Meditations ","Marcus Aurelius")
        assertEquals(cover,generatedCover(2680," Meditations ","Marcus Aurelius"));assertEquals("Meditations",cover.title)
        assertEquals("#77",generatedCover(77,"","").title)
        assertTrue((1..200).map{generatedCover(it,"T$it","").let{c->c.cloth to c.motif}}.distinct().size>20)
    }
    @Test fun everyPoemKeepsItsOwnDrawnCover(){
        assertEquals(poemCover(4),poemCover(4));assertEquals(PoemMotif.MOON,poemCover(4).motif)
        // Neighbours on the shelf never share both picture and colour, and a poem added later still gets a cover.
        val covers=(1..33).map(::poemCover)
        assertEquals(33,covers.distinct().size);covers.zipWithNext().forEach{(a,b)->assertNotEquals(a.motif,b.motif)}
        assertEquals("No two poems have the same colour",33,covers.map{it.top}.distinct().size)
        // Warm, green or grey: a blue or purple cover would have more blue than green or be led by blue.
        for(colour in poemColours){val r=colour shr 16 and 0xFF;val g=colour shr 8 and 0xFF;val b=colour and 0xFF
            assertTrue(colour.toString(16),b<=maxOf(r,g)&&(b<=g+34)&&!(b>r&&b>g))}
        val own="3f0c8f5e-77a1-4c55-9d0e-2f1f5f1c0a11"
        assertEquals(ownPoemCovers(listOf(own)),ownPoemCovers(listOf(String(own.toCharArray()))))
        val mine=ownPoemCovers((1..15).map{"poem-$it"})
        assertEquals("Poems of one's own differ from each other and from the collection",48,(covers+mine.values.map(::poemCover)).map{it.top}.distinct().size)
        assertEquals("A new poem leaves the older covers alone",mine.filterKeys{it!="poem-15"},ownPoemCovers((1..14).map{"poem-$it"}))
        assertEquals("More poems than colours",40,ownPoemCovers((1..40).map{"poem-$it"}).size)
        assertTrue("Never the cover number of a poem of the collection",ownPoemCovers(listOf(own)).getValue(own)>=1_000)
        assertTrue(poemCover(900).motif in PoemMotif.entries)
        assertEquals("Yang Tinggal Hanya Masa",poemCoverTitle("YANG TINGGAL HANYA MASA"));assertEquals("Antara Dosa dan Taubat",poemCoverTitle("ANTARA DOSA DAN TAUBAT"))
    }
    @Test fun coversAreDownsampledAndTheDiskCacheIsBounded(){
        assertEquals(4,coverSampleSize(1600,2400,360,540));assertEquals(1,coverSampleSize(200,300,360,540));assertEquals(1,coverSampleSize(0,0,10,10))
        val files=listOf(Triple("new",10L,3L),Triple("old",10L,1L),Triple("mid",10L,2L))
        assertEquals(listOf("old"),coversToEvict(files,2,1000));assertEquals(listOf("old","mid"),coversToEvict(files,9,10));assertTrue(coversToEvict(files,3,30).isEmpty())
    }
    @Test fun layoutsAdaptToTheWindow(){
        assertEquals(3,bookshelfColumns(328f));assertEquals(3,bookshelfColumns(480f));assertEquals(5,bookshelfColumns(860f));assertEquals(8,bookshelfColumns(4000f));assertEquals(2,bookshelfColumns(220f))
        assertEquals(1,readingColumns(400f));assertEquals(2,readingColumns(800f));assertTrue(editorialHeroHeight(800f,330f)<=.46f*330f+.01f)
    }
    @Test fun quoteOfTheDayIsAlwaysARealIndex(){
        assertEquals(-1,quoteOfDay(0,5));(0L..2000L).forEach{assertTrue(quoteOfDay(780,it) in 0..779)}
        assertNotEquals(quoteOfDay(780,1),quoteOfDay(780,2))
    }
}
