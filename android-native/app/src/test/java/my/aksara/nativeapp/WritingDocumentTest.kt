package my.aksara.nativeapp

import java.io.File
import java.io.IOException
import java.nio.file.Files
import my.aksara.nativeapp.feature.writing.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class WritingDocumentTest {
    private val folder=Files.createTempDirectory("writing").toFile()
    private var now=1_000L
    private val store=WritingStore(File(folder,"drafts")){now}
    @After fun clean(){folder.deleteRecursively()}

    @Test fun documentSurvivesSaveAndLoadExactly(){
        val made=store.create().copy(title="Surat",paper=PaperStyle.CARBON,ink=InkStyle.VIOLET,face=TypeFace.SERIF,size=21,
            sheets=listOf(WritingSheet("Helo\n“dunia” 你好 \uD83D\uDE42",listOf(Strike(0,4)),true),WritingSheet("dua")))
        store.save(made)
        assertEquals(made,store.load(made.id))
        assertEquals(listOf(made.id),store.list().documents.map{it.id})
    }
    @Test fun aPoemStaysAPoemAndOlderDraftsStayDrafts(){
        val draft=store.create();val poem=store.create(poem=true).copy(title="Hujan",sheets=listOf(WritingSheet("Hujan turun\n\nperlahan")))
        assertFalse(WritingCodec.encode(draft).contains("shelf"))
        assertFalse(WritingCodec.decode(WritingCodec.encode(draft),draft.id).poem)
        store.save(poem);val copy=store.duplicate(poem.id,"Hujan lagi")
        assertEquals(poem,store.load(poem.id));assertTrue(copy.poem)
    }
    @Test fun saveReplacesTheWholeFileAndLeavesNoTemporary(){
        val made=store.create();store.save(made.copy(sheets=listOf(WritingSheet("x".repeat(5000)))));store.save(made.copy(sheets=listOf(WritingSheet("short"))))
        assertEquals("short",store.load(made.id).sheets.single().text)
        assertEquals(listOf(made.id+".json"),File(folder,"drafts").list()!!.toList())
    }
    @Test fun failedSaveKeepsThePreviousText(){
        val made=store.create().copy(sheets=listOf(WritingSheet("kept")));store.save(made)
        // A directory in the way of the temporary file makes the write fail before anything is replaced.
        File(File(folder,"drafts"),made.id+".part").apply{mkdirs();File(this,"blocker").writeText("x")}
        assertThrows(IOException::class.java){store.save(made.copy(sheets=listOf(WritingSheet("lost"))))}
        assertEquals("kept",store.load(made.id).sheets.single().text)
    }
    @Test fun unreadableFileIsReportedAndNotTouched(){
        val made=store.create();store.save(made)
        val broken=File(File(folder,"drafts"),"11111111-1111-1111-1111-111111111111.json").apply{writeText("{half")}
        val shelf=store.list()
        assertEquals(1,shelf.unreadable);assertEquals(1,shelf.documents.size);assertEquals("{half",broken.readText())
    }
    @Test fun duplicateIsIndependentAndDeleteRemovesOnlyItsOwn(){
        val made=store.create().copy(title="A",sheets=listOf(WritingSheet("isi")));store.save(made);now=2_000L
        val copy=store.duplicate(made.id,"A copy")
        assertNotEquals(made.id,copy.id);assertEquals("isi",store.load(copy.id).sheets.single().text)
        assertEquals(listOf(copy.id,made.id),store.list().documents.map{it.id})
        store.delete(made.id)
        assertEquals(listOf(copy.id),store.list().documents.map{it.id})
        assertThrows(IllegalArgumentException::class.java){store.load("../secret")}
    }
    @Test fun longPasteIsSplitWithoutLosingACharacter(){
        val text=(1..9000).joinToString(" "){"kata$it"}
        val place=WritingSheets.settle(listOf(WritingSheet("before"),WritingSheet(text),WritingSheet("after")),1,text.length)
        assertTrue(place.sheets.all{it.text.length<=WritingSheets.CAPACITY})
        assertEquals("before\n"+text+"\nafter",WritingText.plain(place.sheets))
        assertEquals(place.sheets.size-2,place.index)
        assertEquals(place.sheets[place.index].text.length,place.caret)
    }
    @Test fun splitKeepsStrikesAndCaretOnTheirOwnSheet(){
        val parts=WritingSheets.settle(listOf(WritingSheet("aaaa bbbb cccc",listOf(Strike(3,7)))),0,2,capacity=6)
        assertEquals(listOf("aaaa ","bbbb ","cccc"),parts.sheets.map{it.text})
        assertEquals(listOf(Strike(3,5)),parts.sheets[0].strikes);assertEquals(listOf(Strike(0,2)),parts.sheets[1].strikes)
        assertEquals(0 to 2,parts.index to parts.caret)
        assertEquals("aaabb cccc",WritingText.plain(parts.sheets))
    }
    @Test fun surrogatePairIsNeverCut(){
        val parts=WritingSheets.split(WritingSheet("\uD83D\uDE42".repeat(5)),capacity=5)
        assertTrue(parts.none{it.text.first().isLowSurrogate()||it.text.last().isHighSurrogate()})
    }
    @Test fun wordsAreCountedInSeveralScripts(){
        assertEquals(0,WritingText.words(" \n— …"))
        assertEquals(4,WritingText.words("Don't re-read ‘kata’ 2026"))
        assertEquals(3,WritingText.words("你好 dunia"))
        assertEquals(1,WritingText.words(listOf(WritingSheet("teh the",listOf(Strike(0,3))))))
    }
    @Test fun exportNameIsSafe(){
        assertEquals("a b c.pdf",exportFileName("a/b:c",WritingFormat.PDF))
        assertEquals("Aksara.txt",exportFileName(" ..\n ",WritingFormat.TEXT))
    }
}
