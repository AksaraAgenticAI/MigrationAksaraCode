package my.aksara.nativeapp.core.design

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.feature.chat.StreamingMessageList
import my.aksara.nativeapp.feature.chat.appendStreamingText
import org.junit.Assert.*
import org.junit.Test

class StreamingMarkdownBlocksTest {
    private fun initial()=listOf(Message("u","user","test",1),Message("a","assistant","",2,incomplete=true))
    private fun append(messages:List<Message>,slice:String)=appendStreamingText(messages,messages.lastIndex,slice) as StreamingMessageList
    private fun plainSource(raw:String)=if(raw.isBlank())raw else raw.trimEnd('\n')
    private val paragraph="## Tajuk bab\nPerenggan **penting**: hujan turun, kucing oren tidur. ".repeat(6)+"\n\n"
    @Test fun everyEligibleFrameMatchesTheExistingFullSourcePartitioner() {
        val input=paragraph+"- butiran satu\n\n- butiran dua\n\n  sambungan\n\n"+"## Bab kedua\r\n"+"Teks biasa. ".repeat(80)+"\n\n> Petikan\n\n"+"_Akhir_"
        for(step in listOf(1,7,31,256)){
            var messages=initial()
            val cursor=StreamingMarkdownBlocks();val reference=GrowingPiecesCursor()
            val raw=StringBuilder();var optimized=0
            input.chunked(step).forEach{delta->
                raw.append(delta);messages=append(messages,delta)
                val expected=reference.split(plainSource(raw.toString()))
                cursor.pieces(messages as StreamingMessageList)?.let{actual->
                    assertEquals("step=$step at=${raw.length}",expected,actual);optimized++
                }
            }
            assertTrue("must exercise optimized path",optimized>0)
            assertEquals(input,messages.last().text)
        }
    }
    @Test fun complexSyntaxSwitchesToFullRendererAndReplacementResets() {
        for(sentinel in listOf("[reference]: url","<pre>","| a | b |","```kotlin","~~~","$"+"x","\\(x\\)","[Memori semantik setempat")){
            var messages:List<Message> = initial()
            val cursor=StreamingMarkdownBlocks()
            messages=append(messages,paragraph+paragraph+"## Next\nParagraph\n")
            assertNotNull(cursor.pieces(messages as StreamingMessageList))
            sentinel.forEach{ch->messages=append(messages,ch.toString());cursor.pieces(messages as StreamingMessageList)}
            assertNull(cursor.pieces(messages as StreamingMessageList))
            val reset=StreamingMessageList.replacingTail(messages,Message("a","assistant",paragraph+paragraph+"## New\nFresh",2,incomplete=true))
            assertNotNull(cursor.pieces(reset))
            assertEquals(paragraph+paragraph+"## New\nFresh",reset.last().text)
        }
    }
    @Test fun plainAndShortMessagesKeepTheirExistingNativePath() {
        val cursor=StreamingMarkdownBlocks()
        val plain=append(initial(),"plain prose. ".repeat(100)+"\n\nsecond paragraph")
        assertNull(cursor.pieces(plain))
        assertEquals(0,cursor.retainedTailChars)
        var huge:List<Message> = initial()
        repeat(1000){
            huge=append(huge,"**formatted single paragraph** ")
            assertNull(cursor.pieces(huge as StreamingMessageList))
            assertEquals(0,cursor.retainedTailChars)
        }
        val short=append(initial(),"# Short\n\n**brief**")
        assertNull(cursor.pieces(short))
    }
}
