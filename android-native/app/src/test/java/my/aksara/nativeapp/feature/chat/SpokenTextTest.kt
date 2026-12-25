package my.aksara.nativeapp.feature.chat

import java.util.Locale
import my.aksara.nativeapp.feature.library.*
import org.junit.Assert.*
import org.junit.Test

class SpokenTextTest {
    private val en=Locale.US;private val ms=Locale("ms","MY")
    private fun said(text:String,locale:Locale=en)=SpokenText.pieces(text,locale).map{it.text}

    @Test fun aTitleOrAnInitialDoesNotEndASentence() {
        assertEquals(listOf("Mr. Darcy met Mrs. Bennet.","\"Hello!\" said J. Smith."),said("Mr. Darcy met Mrs. Bennet. \"Hello!\" said J. Smith."))
        assertEquals(listOf("Saya suka kopi.","Awak pula?","Dr. Aminah tak minum."),said("Saya suka kopi. Awak pula? Dr. Aminah tak minum.",ms))
        assertEquals(listOf("It is I.","He left."),said("It is I. He left."))
    }
    @Test fun sentencesKeepTheirPlaceInTheText() {
        val text="  First one.  Second one!\nThird _word_ here."
        for(piece in SpokenText.pieces(text,en))assertEquals(piece.text,SpokenText.spoken(text.substring(piece.from,piece.to)))
    }
    @Test fun aVeryLongSentenceIsDividedWithoutLosingAWord() {
        for(text in listOf("word ".repeat(400)+"end.","part one, and more; ".repeat(90)+"end.","x".repeat(1500),"\uD83D\uDE00".repeat(700))){
            val ranges=SpokenText.sentences(text,en)
            assertEquals(text,ranges.joinToString(""){text.substring(it.first,it.last+1)})
            assertTrue(ranges.all{it.last-it.first+1<=SpokenText.MAX_SENTENCE})
        }
    }
    @Test fun breathsFollowTheText() {
        assertEquals(listOf(SpokenText.SENTENCE_PAUSE,SpokenText.PARAGRAPH_PAUSE),SpokenText.pieces("One. Two.",en).map{it.pauseMs})
        assertEquals(SpokenText.HEADING_PAUSE,SpokenText.pieces("CHAPTER I.",en,heading=true).last().pauseMs)
        assertEquals(listOf("Hujan turun","di hujung malam"),SpokenText.pieces("Hujan turun\n  di hujung malam",ms,verse=true).map{it.text})
        assertTrue(SpokenText.pieces("* * *",en).isEmpty())
    }
    @Test fun aReplyIsReadWithoutItsCodeAndMarks() {
        val reply="## Tajuk\n**Salam** dunia. Apa khabar?\n```python\nprint(1). x\n```\n- satu\n- dua\n\n| a | b |\n|---|---|\n"
        assertEquals(listOf("Tajuk","Salam dunia.","Apa khabar?","satu","dua","a, b"),SpokenText.reply(reply,ms).map{it.text})
        assertTrue(SpokenText.reply("```\nsecret\n```",ms).isEmpty())
    }
    @Test fun itemsFollowCloselyAndKeepTheirNumber() {
        val pieces=SpokenText.reply("Tiga perkara:\n1. Panaskan minyak.\n2. Tumis bawang.\n\nSiap \uD83D\uDE0B sekarang. Lihat https://www.contoh.my/a/b?c=1 dulu.",ms)
        assertEquals(listOf("Tiga perkara:","1, Panaskan minyak.","2, Tumis bawang.","Siap sekarang.","Lihat contoh.my dulu."),pieces.map{it.text})
        assertEquals(listOf(SpokenText.ITEM_PAUSE,SpokenText.ITEM_PAUSE,SpokenText.PARAGRAPH_PAUSE,SpokenText.SENTENCE_PAUSE,SpokenText.PARAGRAPH_PAUSE),pieces.map{it.pauseMs})
    }
    @Test fun aReplyIsReadWhileItIsWrittenAndNothingIsSaidTwice() {
        val reply="## Rendang\nApi kecil dulu. **Kacau** selalu, jangan tinggal. Santan 3.5 cawan cukup.\n\n- Daging **empuk. Betul.**\n- Kuah pekat\n```\nkod. x\n```\nSiap. Jemput makan."
        val whole=SpokenText.reply(reply,ms).map{it.text}
        var before=0
        for(end in 0..reply.length){
            val now=SpokenText.soFar(reply.substring(0,end),ms).map{it.text}
            assertEquals("$end",whole.take(now.size),now);assertTrue(now.size>=before);before=now.size
        }
        assertTrue(before>=whole.size-1)
        assertEquals(SpokenText.SENTENCE_PAUSE,SpokenText.soFar("Satu. Dua",ms).single().pauseMs)
        assertTrue(SpokenText.soFar("Belum habis",ms).isEmpty())
    }
    @Test fun aSentenceIsFoundWhereTheScreenShowsIt() {
        val pieces=SpokenText.reply("## Tajuk\nYa. Saya **suka** kopi! Ya.\n1. Ya",ms)
        val shown="Tajuk\nYa. Saya suka kopi! Ya.\n1. Ya"
        assertEquals(listOf("Tajuk","Ya.","Saya suka kopi!","Ya.","1. Ya"),SpokenText.places(shown,pieces).map{it?.let{range->shown.substring(range.first,range.last+1)}})
        assertEquals(listOf(null),SpokenText.places("Saya",SpokenText.pieces("Ya",ms)));assertEquals(listOf(null),SpokenText.places("",SpokenText.pieces("Ya",ms)))
    }
    @Test fun theLanguageComesFromTheText() {
        assertEquals("ms",SpokenLanguage.ofCommonWords("Saya akan pergi ke kedai dengan kawan saya esok"))
        assertEquals("en",SpokenLanguage.ofCommonWords("It is a truth that a man in possession of a good fortune must be in want of a wife"))
        assertNull(SpokenLanguage.ofCommonWords("Bonjour tout le monde"));assertNull(SpokenLanguage.ofCommonWords("12345"))
        assertEquals(Locale.UK,SpokenLanguage.locale("en",Locale.UK));assertEquals(Locale.US,SpokenLanguage.locale("en",ms));assertEquals(ms,SpokenLanguage.locale("id",en))
    }
    @Test fun theBestInstalledVoiceOfTheLanguageReads() {
        val voices=listOf(ListenVoice("net",en,500,true),ListenVoice("missing",en,500,false,installed=false),ListenVoice("plain",en,300,false),ListenVoice("uk",Locale.UK,400,false),ListenVoice("us",en,400,false),ListenVoice("ms",ms,500,false))
        assertEquals("us",bestListenVoice(voices,en,"plain")?.name);assertEquals("uk",bestListenVoice(voices,Locale.UK,null)?.name)
        assertEquals("b",bestListenVoice(listOf(ListenVoice("a",en,400,false),ListenVoice("b",en,400,false)),en,"b")?.name)
        assertNull(bestListenVoice(voices,Locale.FRANCE,null))
    }

    private val book="CHAPTER I\n\nIt was the _best_ of times. It was the worst.\n\nCHAPTER II\n\nMr. Lorry came. He sat down."
    @Test fun aBookIsHeardFromThePlaceWhereItIsOpen() {
        val blocks=readingBlocks(book);val pieces=bookPieces(blocks,en)
        assertEquals(listOf("CHAPTER I","It was the best of times.","It was the worst.","CHAPTER II","Mr. Lorry came.","He sat down."),pieces.map{it.text})
        pieces.indices.forEach{assertEquals(it,bookPieceAt(blocks,pieces,bookPosition(blocks,pieces[it])))}
        assertEquals(0,bookPieceAt(blocks,pieces,0));assertEquals(5,bookPieceAt(blocks,pieces,book.length));assertEquals(0,bookPieceAt(blocks,emptyList(),9))
        val listening=BookListener.Listening(1,"T","A",blocks,pieces)
        assertEquals("CHAPTER I",listening.chapter(2));assertEquals("CHAPTER II",listening.chapter(5));assertEquals("",listening.chapter(99))
    }
    @Test fun aWholeBookIsPreparedQuickly() {
        val blocks=readingBlocks((1..12_000).joinToString("\n\n"){"Paragraph $it of this long book. It has a second sentence, too."})
        val started=System.nanoTime();val pieces=bookPieces(blocks,en)
        assertEquals(24_000,pieces.size);assertTrue((System.nanoTime()-started)/1_000_000<8_000)
    }
}
