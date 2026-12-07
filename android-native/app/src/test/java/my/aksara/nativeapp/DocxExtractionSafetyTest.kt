package my.aksara.nativeapp

import my.aksara.nativeapp.core.platform.DocxTextExtractor
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocxExtractionSafetyTest {
    private fun archive(vararg entries:Pair<String,ByteArray>):ByteArray {
        val bytes=ByteArrayOutputStream()
        ZipOutputStream(bytes).use{zip->
            for((name,data) in entries){
                zip.putNextEntry(ZipEntry(name));zip.write(data);zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }
    private fun document(content:String)=
        ("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p>"+
            content+"</w:p></w:body></w:document>").toByteArray()
    @Test fun ordinaryDocumentWithEarlierPartStillWorks(){
        assertEquals("Aksara",DocxTextExtractor.extract(archive(
            "other.xml" to "small".toByteArray(),"word/document.xml" to document("<w:r><w:t>Aksara</w:t></w:r>"))))
    }
    @Test fun skippedCompressedPartsCannotBypassExpansionLimit(){
        assertThrows(IllegalArgumentException::class.java){
            DocxTextExtractor.extract(archive("large.bin" to ByteArray(16_000_001),
                "word/document.xml" to document("<w:t>Aksara</w:t>")))
        }
    }
    @Test fun nestedParagraphCannotOverflowRecursiveTraversal(){
        assertThrows(IllegalArgumentException::class.java){
            DocxTextExtractor.extract(archive("word/document.xml" to document(
                "<w:r>".repeat(150)+"<w:t>Aksara</w:t>"+"</w:r>".repeat(150))))
        }
    }
}
