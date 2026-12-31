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

/** Actual production ContentResolver export/import and atomic local copy.
 * Temporary test destinations are private FileProvider grants, not a mock stream. */
@RunWith(AndroidJUnit4::class)
class OfficeFilesDeviceTest {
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
        }finally{
            ExploreStore.save(context,"office",prior)
            files.forEach{it.delete()}
        }
    }
}
