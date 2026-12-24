package my.aksara.nativeapp

import kotlin.math.abs
import my.aksara.nativeapp.feature.writing.*
import org.junit.Assert.*
import org.junit.Test

class TypewriterEditingTest {
    private fun edit(old:String,new:String,caret:Int,strikes:List<Strike> = emptyList(),strict:Boolean=true,composing:IntRange?=null)=
        typeOnPage(old,strikes,new,caret,caret,strict,composing)

    @Test fun ordinaryModeAcceptsEveryEdit(){
        val back=edit("teh","te",2,strict=false)
        assertEquals("te" to false,back.text to back.altered);assertEquals(TypeKey.BACK,back.key)
        assertEquals(TypeKey.KEY,edit("te","tea",3,strict=false).key)
        assertEquals(TypeKey.SPACE,edit("te","te ",3,strict=false).key)
        assertEquals(TypeKey.RETURN,edit("te","te\n",3,strict=false).key)
        assertEquals(TypeKey.NONE,edit("te","te",1,strict=false).key)
    }
    @Test fun backspaceStrikesAndStepsBackThenTypingContinuesAfterTheRun(){
        var page=edit("a teh","a te",4)
        assertEquals("a teh",page.text);assertEquals(listOf(Strike(4,5)),page.strikes);assertEquals(4,page.selectionEnd);assertTrue(page.altered)
        page=edit(page.text,"a th",3,page.strikes)
        assertEquals("a teh",page.text);assertEquals(listOf(Strike(3,5)),page.strikes);assertEquals(3,page.selectionEnd)
        page=edit(page.text,"a txeh",4,page.strikes)
        assertEquals("a tehx",page.text);assertEquals(listOf(Strike(3,5)),page.strikes);assertEquals(6,page.selectionEnd)
    }
    @Test fun backspaceOverStruckLetterOnlyMovesTheCarriage(){
        val page=edit("abc","ac",1,listOf(Strike(1,2)))
        assertEquals("abc",page.text);assertEquals(listOf(Strike(1,2)),page.strikes);assertEquals(1,page.selectionEnd)
    }
    @Test fun equalNeighboursUseTheCaretToFindTheRemovedLetter(){
        assertEquals(listOf(Strike(0,1)),edit("aaa","aa",0).strikes)
        assertEquals(listOf(Strike(2,3)),edit("aaa","aa",2).strikes)
    }
    @Test fun replacementKeepsBothWords(){
        val page=edit("teh end","the end",3)
        assertEquals("tehhe end",page.text.replace("  "," "));assertEquals(listOf(Strike(1,3)),page.strikes)
    }
    @Test fun composingTextIsNotOnPaperYet(){
        val page=edit("ni","你",1,composing=0..1)
        assertEquals("你",page.text);assertTrue(page.strikes.isEmpty());assertFalse(page.altered)
        assertTrue(composesCharacters("ja-JP"));assertTrue(composesCharacters(null));assertFalse(composesCharacters("ms-MY"))
    }
    @Test fun strikesFollowEditsAroundThem(){
        assertEquals(listOf(Strike(5,7)),edit("abcd","xyzabcd",3,listOf(Strike(2,4)),strict=false).strikes)
        assertEquals(listOf(Strike(1,2),Strike(3,4)),edit("abcd","ab_cd",3,listOf(Strike(1,3)),strict=false).strikes)
        assertTrue(edit("abcd","ad",1,listOf(Strike(1,3)),strict=false).strikes.isEmpty())
    }
    @Test fun bellRingsOncePerLineAndOnlyWhenTyping(){
        val bell=MarginBell()
        assertFalse(bell.reached(0,50f,100f,20f,true));assertTrue(bell.reached(0,85f,100f,20f,true));assertFalse(bell.reached(0,95f,100f,20f,true))
        assertFalse(bell.reached(1,5f,100f,20f,true));assertTrue(bell.reached(1,81f,100f,20f,true))
        assertFalse(bell.reached(2,90f,100f,20f,false));assertFalse(MarginBell().reached(0,5f,10f,20f,true))
    }
    @Test fun everySoundIsBoundedAudibleAndRepeatable(){
        MachineSound.entries.forEach{sound->
            val samples=TypewriterPcm.render(sound);val peak=samples.maxOf{abs(it.toInt())}
            assertTrue(sound.name,peak in 15_000..28_000);assertEquals(0,samples.last().toInt())
            assertTrue(sound.name,samples.size<=TypewriterPcm.RATE*1.2)
            assertArrayEquals(samples,TypewriterPcm.render(sound))
        }
        assertFalse(TypewriterPcm.render(MachineSound.KEY_A).contentEquals(TypewriterPcm.render(MachineSound.KEY_B)))
    }
    @Test fun wavHeaderDescribesItsData(){
        val bytes=TypewriterPcm.wav(shortArrayOf(1,-2,300))
        assertEquals("RIFF",String(bytes,0,4));assertEquals(50,bytes.size);assertEquals(6,bytes[40].toInt());assertEquals(-2,bytes[46].toInt())
    }
}
