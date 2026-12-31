package my.aksara.nativeapp.feature.explore

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import my.aksara.nativeapp.core.platform.SafeOfficeXml

class OfficeWorkspaceTest {
    @Test fun namedWorksheetOrderSelectionStylesAndOtherSheetSurviveAiEdit(){
        val first=OfficeSheet("Data & sales",OfficeGrid.encode(listOf(listOf("SKU","Value"),listOf("007","10"))),mapOf("A2" to OfficeCellStyle(true,OfficeAlign.RIGHT)))
        val other=OfficeSheet("Notes",OfficeGrid.encode(listOf(listOf("separate"))))
        val draft=OfficeDraft.book(listOf(first,other))
        val moved=draft.moveSheet(1)
        assertEquals(listOf("Notes","Data & sales"),moved.sheets().map{it.name})
        assertEquals(1,moved.activeSheet)
        assertEquals(moved,OfficeDraft.restore(moved.saved()))
        val r=OfficeEditPlan.request(moved)
        val edited=OfficeEditPlan.parse("""{"token":"${r.token}","cells":[{"address":"B2","value":"=2+2"}]}""",r,moved)
        assertEquals(other,edited.sheets()[0])
        assertEquals(first.formats,edited.sheets()[1].formats)
        val out=ByteArrayOutputStream();OfficeFiles.workbookDraft(out,edited)
        val imported=OfficeFiles.readDraft(out.toByteArray())!!
        assertEquals(edited.sheets(),imported.sheets())
        assertEquals("=2+2",imported.selectSheet(1).rows()[1][1])
        val inserted=imported.selectSheet(1).insertSheet()
        assertEquals(3,inserted.sheets().size)
        assertEquals(listOf("Notes","Sheet 1","Data & sales"),inserted.sheets().map{it.name})
        assertEquals(edited.sheets(),inserted.removeSheet().sheets())
        assertThrows(IllegalArgumentException::class.java){edited.renameSheet("NOTES")}
    }
    @Test fun paragraphFormattingIsPersistedAndActuallyExported(){
        val original=OfficeDraft(body="Intro\nHello & <world>")
        val draft=original.withStyle(0,OfficeParagraphStyle(OfficeParagraphKind.HEADING,OfficeAlign.CENTER,true,false,3))
            .withStyle(1,OfficeParagraphStyle(OfficeParagraphKind.BULLET,OfficeAlign.RIGHT,false,true,5))
        val edited=draft.withParagraph(0,"Intro\nNew line")
        assertEquals(OfficeParagraphKind.BULLET,edited.style(2).kind)
        assertEquals(edited,OfficeDraft.restore(edited.saved()))
        val xml=OfficeFiles.documentXml(edited)
        SafeOfficeXml.parse(xml.toByteArray())
        assertTrue(xml.contains("""w:outlineLvl w:val="0""""))
        assertTrue(xml.contains("""w:jc w:val="center""""))
        assertTrue(xml.contains("<w:i/>"))
        assertTrue(xml.contains("Hello &amp; &lt;world&gt;"))
        val html=OfficeFiles.documentHtml(edited)
        assertTrue(html.contains("<h1"))
        assertTrue(html.contains("text-align:right"))
        assertTrue(html.contains("Hello &amp; &lt;world&gt;"))
    }
    @Test fun slideBoxGeometryAndOrderRoundTripAndLegacyUnchanged(){
        val title=OfficeSlideObject("Title",72,64,700,200,true)
        val box=OfficeSlideObject("Body\nsecond",140,320,700,440).shift(35,35).resize(-40,40)
        val draft=OfficeDraft.arrangedDeck(listOf(listOf(title,box),listOf(OfficeSlideObject("Another"))))
        assertEquals(draft,OfficeDraft.restore(draft.saved()))
        val out=ByteArrayOutputStream();OfficeFiles.slidesDraft(out,draft)
        assertEquals(draft,OfficeFiles.readDraft(out.toByteArray()))
        assertEquals(box,OfficeFiles.readDraft(out.toByteArray())!!.slides()[0][1])
        assertEquals("Another",OfficeDraft.arrangedDeck(OfficeWorkspaceModel.move(draft.slides(),1,0)).pages()[0])
        val legacy=OfficeDraft.deck(listOf("one\ntwo"))
        val old=ByteArrayOutputStream();OfficeFiles.slidesDraft(old,legacy)
        assertEquals(legacy,OfficeFiles.readDraft(old.toByteArray()))
    }
    @Test fun explicitNumericPreviewSupportsMoreBoundedFunctionsAndRejectsExternalOrChainedFormulas(){
        val rows=listOf(listOf("2","5"),listOf("4","7"),listOf("=1+2",""))
        assertEquals("4.5",OfficeCalculation.calculate("=MEDIAN(A1:B2)",rows))
        assertEquals("280",OfficeCalculation.calculate("=PRODUCT(A1:B2)",rows))
        assertEquals("2.56",OfficeCalculation.calculate("=ROUND(ABS(-2.556),2)",rows))
        assertThrows(IllegalArgumentException::class.java){OfficeCalculation.calculate("=A3",rows)}
        assertThrows(IllegalArgumentException::class.java){OfficeCalculation.calculate("=WEBSERVICE(A1)",rows)}
    }
    @Test fun stableSortMovesCellStylesWithTheirRows(){
        val sheet=OfficeSheet("Order",OfficeGrid.encode(listOf(listOf("H"),listOf("B"),listOf("A"))),mapOf("A2" to OfficeCellStyle(true)))
        val draft=OfficeDraft.book(listOf(sheet)).sortedSheet(0,true,true)
        assertEquals(listOf("H","A","B"),draft.rows().map{it.single()})
        assertEquals(mapOf("A3" to OfficeCellStyle(true)),draft.sheets()[0].formats)
    }
}
