package my.aksara.nativeapp.feature.explore

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

class OfficeGridTest {
    @Test fun quoteStateRowsAndLiteralValuesRoundTrip(){
        val rows=listOf(listOf("name","007","=2+2"),listOf("a,b","two\tcols","a\r\nb"),listOf("quoted \"word\"","","𐐷 Melayu 中文"),listOf(""))
        assertEquals(rows,OfficeGrid.parse(OfficeGrid.encode(rows)))
        val header=listOf(listOf("sep=,"),listOf("literal"))
        assertEquals(header,OfficeGrid.parse(OfficeGrid.encode(header)))
        assertEquals(listOf(listOf("x","line\nline","007"),listOf("y","a,b","\"quote\"")),
            OfficeGrid.csv("x,\"line\nline\",007\r\ny,\"a,b\",\"\"\"quote\"\"\""))

        assertEquals(listOf(listOf("A","B"),listOf("1","2")),OfficeGrid.csv("sep=;\r\nA;B\r\n1;2"))
        assertThrows(IllegalArgumentException::class.java){OfficeGrid.parse("\"unfinished")}
    }

    @Test fun sparseRowsAndFormulaStayLiteralInWorkbook(){
        val rows=listOf(listOf("A","007","=SUM(A1:B1)"),listOf(""),listOf("","a\tb","line\r\nbreak","\"quote\""))
        val out=ByteArrayOutputStream()
        OfficeFiles.workbook(out,rows)
        assertEquals(rows,OfficeFiles.readDraft(out.toByteArray())!!.rows())
        val sparse=ByteArrayOutputStream()
        ZipOutputStream(sparse).use{zip->
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="3"><c r="C3"><f>1+2</f><v>3</v></c></row></sheetData></worksheet>""".toByteArray())
        }
        assertEquals(listOf(listOf(""),listOf(""),listOf("","","=1+2")),OfficeFiles.readDraft(sparse.toByteArray())!!.rows())
    }

    @Test fun selectedCellStableSortAndStoredModes(){
        val rows=listOf(listOf("Name","Number"),listOf("A","3"),listOf("B",""),listOf("C","3"),listOf("D","10"))
        assertEquals(OfficeGrid.Cell(10,26),OfficeGrid.address("\$AA\$11"))
        assertEquals("AA",OfficeGrid.columnLabel(26))
        assertEquals(listOf("Name","D","A","C","B"),OfficeGrid.sort(rows,1,false,true).map{it[0]})
        assertEquals(listOf("Name","A","C","D","B"),OfficeGrid.sort(rows,1,true,true).map{it[0]})
        val edited=OfficeGrid.edit(rows,OfficeGrid.address("C7"),"new")
        assertEquals(listOf("","","new"),edited[6])
        val draft=OfficeDraft.grid(edited)
        assertEquals(draft,OfficeDraft.restore(draft.saved()))
        val deck=OfficeDraft.deck(listOf("A\nB","quoted \"slide\""))
        assertEquals(deck,OfficeDraft.restore(deck.saved()))
        val out=ByteArrayOutputStream()
        OfficeFiles.slides(out,deck.pages())
        assertEquals(deck.pages(),OfficeFiles.readDraft(out.toByteArray())!!.pages())
        assertEquals("legacy",OfficeDraft.restore("legacy").body)
    }
    @Test fun reviewedAiProposalRejectsStaleOrUnrelatedReplies(){
        val original=OfficeDraft.grid(listOf(listOf("ID","Value"),listOf("007","keep")))
        val request=OfficeEditPlan.request(original)
        val restored=OfficeEditPlan.restore(request.save())
        assertEquals(request,restored)
        val json="""{"token":"${request.token}","cells":[{"address":"B2","value":"=2+2"}]}"""
        val changed=OfficeEditPlan.parse(json,restored,original)
        assertEquals(listOf(listOf("ID","Value"),listOf("007","=2+2")),changed.rows())
        assertThrows(IllegalArgumentException::class.java){OfficeEditPlan.parse(json,request,changed)}
        assertThrows(IllegalArgumentException::class.java){OfficeEditPlan.parse(json.replace(request.token,"wrong"),request,original)}
        assertThrows(IllegalArgumentException::class.java){OfficeEditPlan.parse(json.replace("\"address\"","\"path\""),request,original)}
        assertThrows(IllegalArgumentException::class.java){OfficeEditPlan.parse(json+" trailing",request,original)}
    }
}
