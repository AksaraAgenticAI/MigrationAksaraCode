package my.aksara.nativeapp.feature.explore

import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import my.aksara.nativeapp.core.platform.DocxTextExtractor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Actual production ContentResolver export/import and atomic local copy.
 * Temporary test destinations are private FileProvider grants, not a mock stream. */
@RunWith(AndroidJUnit4::class)
class OfficeFilesDeviceTest {
    @Test fun docxParserAcceptsUnicodeAndRejectsExternalXmlOnAndroid(){
        fun archive(body:ByteArray):ByteArray=ByteArrayOutputStream().let{out->
            ZipOutputStream(out).use{it.putNextEntry(ZipEntry("word/document.xml"));it.write(body);it.closeEntry()}
            out.toByteArray()
        }
        val opening="""<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body><w:p><w:r><w:t>"""
        val closing="</w:t></w:r></w:p></w:body></w:document>"
        val body=opening+"Aksara &amp; 中文"+closing
        for(encoding in listOf(Charsets.UTF_8,Charsets.UTF_16,Charsets.UTF_16LE,Charsets.UTF_16BE)){
            assertEquals("Aksara & 中文",DocxTextExtractor.extract(archive(body.toByteArray(encoding))))
            val hostile="""<!DOCTYPE w:document [<!ENTITY external SYSTEM "file:///etc/passwd">]>"""+opening+"&external;"+closing
            assertThrows(IllegalArgumentException::class.java){DocxTextExtractor.extract(archive(hostile.toByteArray(encoding)))}
        }
        val include=opening+"ok"+closing.replace("</w:p>","""<xi:include xmlns:xi="http://www.w3.org/2001/XInclude" href="file:///etc/passwd"/></w:p>""")
        assertThrows(IllegalArgumentException::class.java){DocxTextExtractor.extract(archive(include.toByteArray()))}
    }
    @Test fun rejectsNonDocumentUriBeforeOpeningDestination()=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val sentinel=File.createTempFile("office-uri-guard-",".txt",context.cacheDir)
        try{
            sentinel.writeText("unchanged")
            val malformed=listOf(android.net.Uri.fromFile(sentinel),android.net.Uri.parse("https://example.invalid/output"),android.net.Uri.parse("content:///missing"))
            for(uri in malformed){
                assertTrue(runCatching{OfficeTransfer.export(context,uri,OfficeDraft(body="replacement"),"md")}.exceptionOrNull() is IllegalArgumentException)
                assertEquals("unchanged",sentinel.readText())
            }
        }finally{sentinel.delete()}
    }
    @Test fun exportsRealDocumentsAndRestoresExactOfficeModes()=runBlocking{
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val folder=File(context.cacheDir,"writing-share").apply{mkdirs()}
        val prior=ExploreStore.read(context,"office")
        val files=mutableListOf<File>()
        suspend fun write(draft:OfficeDraft,format:String):ByteArray{
            val file=File.createTempFile("office-qa-",".$format",folder).also{files.add(it)}
            val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",file)
            OfficeTransfer.export(context,uri,draft,format)
            return ExploreStore.bytes(requireNotNull(context.contentResolver.openInputStream(uri)),3_600_000)
        }
        try{
            val grid=OfficeDraft.grid(listOf(listOf("ID","Text","Formula"),listOf("007","tab\tnewline\r\nquoted \"text\"","=1+1"),listOf(""),listOf("α","","中文")))
            assertEquals(grid,OfficeFiles.readDraft(write(grid,"xlsx")))
            ExploreStore.save(context,"office",grid.saved())
            assertEquals(grid,OfficeDraft.restore(ExploreStore.read(context,"office")))
            val deck=OfficeDraft.deck(listOf("First\nSecond","Third"))
            assertEquals(deck,OfficeFiles.readDraft(write(deck,"pptx")))
            val doc=OfficeDraft(body="Aksara\nNative Office")
            assertTrue(DocxTextExtractor.extract(write(doc,"docx"),1_000_000).contains("Native Office"))
            assertTrue(write(doc,"pdf").decodeToString().startsWith("%PDF"))
            assertTrue(write(grid,"tsv").decodeToString().contains("'=1+1"))
            assertEquals(doc.body,write(doc,"md").decodeToString())
            assertTrue(write(doc,"html").decodeToString().contains("Native Office"))
            val rich=doc.withStyle(0,OfficeParagraphStyle(OfficeParagraphKind.HEADING,OfficeAlign.CENTER,true))
            assertTrue(DocxTextExtractor.extract(write(rich,"docx")).contains("Aksara"))
            assertTrue(write(rich,"html").decodeToString().contains("text-align:center"))
            val book=OfficeDraft.book(listOf(
                OfficeSheet("Data",grid.body,mapOf("A2" to OfficeCellStyle(true,OfficeAlign.RIGHT))),
                OfficeSheet("Summary",OfficeGrid.encode(listOf(listOf("02"))))))
            assertEquals(book,OfficeFiles.readDraft(write(book,"xlsx")))
            val arranged=OfficeDraft.arrangedDeck(listOf(listOf(OfficeSlideObject("Title",80,60,800,220,true),
                OfficeSlideObject("Body",150,350,700,500))))
            assertEquals(arranged,OfficeFiles.readDraft(write(arranged,"pptx")))

        }finally{
            ExploreStore.save(context,"office",prior)
            files.forEach{it.delete()}
        }
    }
}
