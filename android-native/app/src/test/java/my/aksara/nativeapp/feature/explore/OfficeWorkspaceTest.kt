package my.aksara.nativeapp.feature.explore

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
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

    private val rel="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val pkg="http://schemas.openxmlformats.org/package/2006/relationships"
    private val ppt="http://schemas.openxmlformats.org/presentationml/2006/main"
    private val text="http://schemas.openxmlformats.org/drawingml/2006/main"
    private val xlsx="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private fun zip(parts:Map<String,String>):ByteArray=ByteArrayOutputStream().let{out->
        ZipOutputStream(out).use{z->parts.forEach{(path,xml)->
            z.putNextEntry(ZipEntry(path));z.write(xml.toByteArray());z.closeEntry()
        }}
        out.toByteArray()
    }
    private fun presentation(ids:List<Pair<Int,String>>)="""<p:presentation xmlns:p="$ppt" xmlns:r="$rel"><p:sldIdLst>"""+
        ids.joinToString(""){(id,reference)->"""<p:sldId id="$id" r:id="$reference"/>"""}+"</p:sldIdLst></p:presentation>"
    private fun relationships(items:List<Pair<String,String>>,type:String="slide")="""<Relationships xmlns="$pkg">"""+
        items.joinToString(""){(id,path)->"""<Relationship Id="$id" Type="$rel/$type" Target="$path"/>"""}+"</Relationships>"
    private fun visibleSlide(value:String)="""<p:sld xmlns:p="$ppt" xmlns:a="$text"><a:p><a:r><a:t>$value</a:t></a:r></a:p></p:sld>"""
    private fun deck(ids:List<Pair<Int,String>>,links:List<Pair<String,String>>,parts:Map<String,String>)=
        zip(mapOf("ppt/presentation.xml" to presentation(ids),"ppt/_rels/presentation.xml.rels" to relationships(links))+parts)

    @Test fun manifestsCannotAliasSlidePartsOrDuplicateIdentities(){
        val slides=mapOf("ppt/slides/slide1.xml" to visibleSlide("One"),"ppt/slides/slide2.xml" to visibleSlide("Two"))
        val valid=listOf("r1" to "slides/slide1.xml","r2" to "slides/slide2.xml")
        // The actual OOXML manifest (not filename order) remains authoritative.
        assertEquals(listOf("Two","One"),OfficeFiles.readDraft(deck(listOf(257 to "r2",256 to "r1"),valid,slides))!!.pages())
        for((ids,links) in listOf(
            listOf(256 to "r1") to listOf("r1" to "slides/slide1.xml","r1" to "slides/slide2.xml"),
            listOf(256 to "r1",257 to "r1") to valid,
            listOf(256 to "r1",256 to "r2") to valid,
            listOf(256 to "r1",257 to "r2") to listOf("r1" to "slides/slide1.xml","r2" to "/ppt/slides/slide1.xml")
        )){
            assertThrows(IllegalArgumentException::class.java){OfficeFiles.readDraft(deck(ids,links,slides))}
        }
    }

    @Test fun slideAndSheetCardinalityIsRejectedBeforeAnyTargetOrSharedTableParsing(){
        val many=List(OfficeWorkspaceModel.MAX_SLIDES+1){256+it to "r$it"}
        val links=many.map{(_,id)->id to "slides/slide1.xml"}
        // If a target were parsed before manifest bounds, its deliberately invalid XML
        // would throw SAXParseException rather than the cardinality IllegalArgumentException.
        assertThrows(IllegalArgumentException::class.java){
            OfficeFiles.readDraft(deck(many,links,mapOf("ppt/slides/slide1.xml" to "<invalid")))
        }
        val numbered=(1..OfficeWorkspaceModel.MAX_SLIDES+1).associate{"ppt/slides/slide$it.xml" to "<invalid"}
        assertThrows(IllegalArgumentException::class.java){OfficeFiles.readDraft(zip(numbered))}
        val sheets=(1..OfficeWorkspaceModel.MAX_SHEETS+1).joinToString(""){"""<sheet name="Sheet$it" sheetId="$it" r:id="r$it"/>"""}
        val workbook="""<workbook xmlns="$xlsx" xmlns:r="$rel"><sheets>$sheets</sheets></workbook>"""
        val sheetLinks=(1..OfficeWorkspaceModel.MAX_SHEETS+1).map{"r$it" to "worksheets/sheet1.xml"}
        assertThrows(IllegalArgumentException::class.java){OfficeFiles.readDraft(zip(mapOf(
            "xl/workbook.xml" to workbook,"xl/_rels/workbook.xml.rels" to relationships(sheetLinks,"worksheet"),
            "xl/sharedStrings.xml" to "<invalid","xl/worksheets/sheet1.xml" to "<invalid"
        )))}
    }

    @Test fun relationshipCountHasIndependentBoundEvenWhenZipHasFewEntries(){
        val links=listOf("r1" to "slides/slide1.xml")+(2..4097).map{"r$it" to "slides/slide1.xml"}
        assertThrows(IllegalArgumentException::class.java){
            OfficeFiles.readDraft(deck(listOf(256 to "r1"),links,mapOf("ppt/slides/slide1.xml" to visibleSlide("data"))))
        }
    }

    @Test fun slideTextBudgetFailsIncrementallyWithoutParsingRemainingTargets(){
        val maxPage="x".repeat(32_760)
        val pages=OfficeGrid.MAX_CHARS/maxPage.length+1
        // Each early slide is valid and individually below the cell limit. The
        // aggregate exceeds the native bound before the final malformed XML.
        val parts=(1..pages).associate{"ppt/slides/slide$it.xml" to visibleSlide(maxPage)}+
            ("ppt/slides/slide${pages+1}.xml" to "<invalid")
        assertThrows(IllegalArgumentException::class.java){OfficeFiles.readDraft(zip(parts))}
        val nested="""<p:sld xmlns:p="$ppt" xmlns:a="$text"><a:p><a:p><a:t>duplicate</a:t></a:p></a:p></p:sld>"""
        assertThrows(IllegalArgumentException::class.java){OfficeFiles.readDraft(zip(mapOf("ppt/slides/slide1.xml" to nested)))}
        assertEquals(listOf(maxPage),OfficeFiles.readDraft(zip(mapOf("ppt/slides/slide1.xml" to visibleSlide(maxPage))))!!.pages())
    }
}
