package my.aksara.nativeapp.feature.explore

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Write new files only. All spreadsheet cells are literal text, never formulas. */
internal object OfficeFiles {
    private const val ns="http://schemas.openxmlformats.org/"
    private const val rel="${ns}officeDocument/2006/relationships"
    private const val sheet="${ns}spreadsheetml/2006/main"
    private const val ppt="${ns}presentationml/2006/main"
    private const val drawing="${ns}drawingml/2006/main"
    private fun xml(value:String)=value.filter{it>=' '||it in "\n\t\r"}
        .replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
    fun html(text:String)="<!doctype html><meta charset=utf-8><title>Aksara</title><pre>"+xml(text)+"</pre>"
    private fun column(index:Int):String {
        require(index in 0..16383)
        return (if(index>=26)column(index/26-1) else "")+('A'+index%26)
    }
    private class Package(val zip:ZipOutputStream){
        val types=StringBuilder()
        fun part(path:String,body:String,type:String=""){
            if(type.isNotEmpty())types.append("""<Override PartName="/$path" ContentType="application/vnd.openxmlformats-officedocument.$type+xml"/>""")
            zip.putNextEntry(ZipEntry(path))
            zip.write(body.toByteArray())
            zip.closeEntry()
        }
        fun links(path:String,targets:List<Pair<String,String>>){
            part(path,buildString{
                append("""<Relationships xmlns="${ns}package/2006/relationships">""")
                targets.forEachIndexed{i,(kind,target)->append("""<Relationship Id="rId${i+1}" Type="$rel/$kind" Target="$target"/>""")}
                append("</Relationships>")
            })
        }
        fun finish(root:String){
            links("_rels/.rels",listOf("officeDocument" to root))
            part("[Content_Types].xml","""<Types xmlns="${ns}package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>$types</Types>""")
        }
    }
    fun workbook(out:OutputStream,text:String,check:()->Unit={})=workbook(out,OfficeGrid.parse(text,check=check),check)
    fun workbook(out:OutputStream,rows:List<List<String>>,check:()->Unit={}){
        OfficeGrid.validate(rows)
        ZipOutputStream(out).use{zip->
            with(Package(zip)){
                part("xl/workbook.xml","""<workbook xmlns="$sheet" xmlns:r="$rel"><sheets><sheet name="Aksara" sheetId="1" r:id="rId1"/></sheets></workbook>""","spreadsheetml.sheet.main")
                links("xl/_rels/workbook.xml.rels",listOf("worksheet" to "worksheets/sheet1.xml"))
                part("xl/worksheets/sheet1.xml",buildString{
                    append("""<worksheet xmlns="$sheet"><sheetData>""")
                    rows.forEachIndexed{i,line->
                        check()
                        require(i<1048576)
                        append("""<row r="${i+1}">""")
                        line.forEachIndexed{j,value->
                            require(value.length<=32767)
                            append("""<c r="${column(j)}${i+1}" t="inlineStr"><is><t xml:space="preserve">${xml(value).replace("\r","&#13;")}</t></is></c>""")
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                },"spreadsheetml.worksheet")
                finish("xl/workbook.xml")
            }
        }
    }
    fun lessons(text:String)=text.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.flatMap{
        it.chunked(360).asSequence()
    }.toList().also{require(it.isNotEmpty())}

    fun slides(out:OutputStream,text:String,check:()->Unit={})=slides(out,lessons(text),check)
    fun slides(out:OutputStream,pages:List<String>,check:()->Unit={}){
        require(pages.isNotEmpty());OfficeGrid.validate(pages.map{listOf(it)})
        val attrs="""xmlns:p="$ppt" xmlns:a="$drawing" xmlns:r="$rel"""".trim()
        val group="""<p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/>"""
        val empty="""<p:cSld><p:spTree>$group</p:spTree></p:cSld>"""
        ZipOutputStream(out).use{zip->
            with(Package(zip)){
                links("ppt/_rels/presentation.xml.rels",listOf("slideMaster" to "slideMasters/slideMaster1.xml")+pages.indices.map{"slide" to "slides/slide${it+1}.xml"})
                val ids=pages.indices.joinToString(""){"""<p:sldId id="${256+it}" r:id="rId${it+2}"/>"""}
                part("ppt/presentation.xml","""<p:presentation $attrs><p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rId1"/></p:sldMasterIdLst><p:sldIdLst>$ids</p:sldIdLst><p:sldSz cx="12192000" cy="6858000"/><p:notesSz cx="6858000" cy="9144000"/></p:presentation>""","presentationml.presentation.main")
                part("ppt/slideMasters/slideMaster1.xml","""<p:sldMaster $attrs>$empty<p:clrMap bg1="lt1" tx1="dk1" bg2="lt2" tx2="dk2" accent1="accent1" accent2="accent2" accent3="accent3" accent4="accent4" accent5="accent5" accent6="accent6" hlink="hlink" folHlink="folHlink"/><p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst></p:sldMaster>""","presentationml.slideMaster")
                links("ppt/slideMasters/_rels/slideMaster1.xml.rels",listOf("slideLayout" to "../slideLayouts/slideLayout1.xml","theme" to "../theme/theme1.xml"))
                part("ppt/theme/theme1.xml",theme(),"theme")
                part("ppt/slideLayouts/slideLayout1.xml","""<p:sldLayout $attrs type="blank">$empty</p:sldLayout>""","presentationml.slideLayout")
                links("ppt/slideLayouts/_rels/slideLayout1.xml.rels",listOf("slideMaster" to "../slideMasters/slideMaster1.xml"))
                pages.forEachIndexed{i,page->
                    check()
                    val n=i+1
                    part("ppt/slides/slide$n.xml","""<p:sld $attrs><p:cSld><p:spTree>$group<p:sp><p:nvSpPr><p:cNvPr id="2" name="Lesson $n"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="800000" y="500000"/><a:ext cx="10592000" cy="5858000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr><p:txBody><a:bodyPr anchor="ctr"><a:normAutofit/></a:bodyPr><a:lstStyle/><a:p><a:r><a:rPr sz="1600" b="1"><a:solidFill><a:srgbClr val="166F71"/></a:solidFill></a:rPr><a:t>AKSARA   /   $n</a:t></a:r></a:p><a:p><a:r><a:rPr sz="${if(page.length>150)2200 else 3200}"><a:solidFill><a:srgbClr val="192739"/></a:solidFill></a:rPr><a:t>${xml(page)}</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>""","presentationml.slide")
                    links("ppt/slides/_rels/slide$n.xml.rels",listOf("slideLayout" to "../slideLayouts/slideLayout1.xml"))
                }
                finish("ppt/presentation.xml")
            }
        }
    }
    private fun theme():String{
        val colors="dk1 lt1 dk2 lt2 accent1 accent2 accent3 accent4 accent5 accent6 hlink folHlink".split(" ")
            .zip("192739 FFFFFF 166F71 F3F6FA 166F71 305592 583345 266352 153453 373439 12567A 3D4755".split(" "))
            .joinToString(""){(k,v)->"""<a:$k><a:srgbClr val="$v"/></a:$k>"""}
        val fonts=listOf("majorFont","minorFont").joinToString(""){"""<a:$it><a:latin typeface="Arial"/><a:ea typeface=""/><a:cs typeface=""/></a:$it>"""}
        val fill="""<a:solidFill><a:schemeClr val="phClr"/></a:solidFill>"""
        return """<a:theme xmlns:a="$drawing" name="Aksara"><a:themeElements><a:clrScheme name="Aksara">$colors</a:clrScheme><a:fontScheme name="Aksara">$fonts</a:fontScheme><a:fmtScheme name="Aksara"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst><a:lnStyleLst>${"<a:ln>$fill</a:ln>".repeat(3)}</a:lnStyleLst><a:effectStyleLst>${"<a:effectStyle><a:effectLst/></a:effectStyle>".repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"""
    }
    /** Extract visible text from a simple first worksheet or numbered slides. Never evaluate formulas or relationships. */
    fun readTableOrDeck(bytes:ByteArray):String?=readDraft(bytes)?.asText()
    fun readDraft(bytes:ByteArray):OfficeDraft?{
        val slide=Regex("ppt/slides/slide([1-9][0-9]*)\\.xml")
        val worksheetPath=Regex("xl/worksheets/sheet([1-9][0-9]*)\\.xml")
        val files=mutableMapOf<String,ByteArray>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use{zip->
            val buffer=ByteArray(8192)
            var total=0L
            var count=0
            while(true){
                val entry=zip.nextEntry?:break
                require(++count<=4096)
                if(entry.name=="word/document.xml")return null
                val keep=entry.name in setOf("xl/workbook.xml","xl/_rels/workbook.xml.rels","xl/sharedStrings.xml","ppt/presentation.xml","ppt/_rels/presentation.xml.rels")||worksheetPath.matches(entry.name)||slide.matches(entry.name)
                val out=if(keep)java.io.ByteArrayOutputStream() else null
                while(true){
                    val n=zip.read(buffer)
                    if(n<0)break
                    total+=n
                    require(total<=16_000_000)
                    out?.write(buffer,0,n)
                }
                if(out!=null)require(files.put(entry.name,out.toByteArray())==null)
            }
        }
        fun parse(data:ByteArray):org.w3c.dom.Document{
            val raw=data.decodeToString(throwOnInvalidSequence=true)
            require('\u0000' !in raw&&"<!DOCTYPE" !in raw&&"<!ENTITY" !in raw)
            val parser=javax.xml.parsers.DocumentBuilderFactory.newInstance().apply{
                isNamespaceAware=true
                isExpandEntityReferences=false
            }.newDocumentBuilder()
            parser.setEntityResolver{_,_->throw org.xml.sax.SAXException("External entities denied")}
            return parser.parse(org.xml.sax.InputSource(raw.reader()))
        }
        fun org.w3c.dom.Element.elements(ns:String,name:String):List<org.w3c.dom.Element>{
            val nodes=getElementsByTagNameNS(ns,name)
            return List(nodes.length){nodes.item(it) as org.w3c.dom.Element}
        }
        // Only local numbered OOXML parts are read. Relationship targets outside
        // this package or with unknown paths are rejected, never fetched.
        fun orderedParts(root:String,rootRels:String,tagNs:String,tag:String,prefix:String,allowed:Regex):List<String>?{
            val manifest=files[root]?:return null
            val relationships=requireNotNull(files[rootRels])
            val nodes=parse(relationships).documentElement.elements(ns+"package/2006/relationships","Relationship")
            val byId=nodes.associateBy{it.getAttribute("Id")}
            return parse(manifest).documentElement.elements(tagNs,tag).map{element->
                val id=element.getAttributeNS(rel,"id")
                val link=requireNotNull(byId[id])
                require(link.getAttribute("TargetMode")!="External")
                val target=link.getAttribute("Target")
                val path=if(target.startsWith("/"))target.removePrefix("/") else prefix+target
                require(allowed.matches(path)&&path in files)
                path
            }
        }
        val sheetNames=orderedParts("xl/workbook.xml","xl/_rels/workbook.xml.rels",sheet,"sheet","xl/",worksheetPath)
            ?:files.keys.filter(worksheetPath::matches).sortedBy{worksheetPath.matchEntire(it)!!.groupValues[1].toInt()}
        val worksheet=sheetNames.firstOrNull()?.let{files.getValue(it)}
        if(worksheet==null){
            val names=orderedParts("ppt/presentation.xml","ppt/_rels/presentation.xml.rels",ppt,"sldId","ppt/",slide)
                ?:files.keys.filter(slide::matches).sortedBy{slide.matchEntire(it)!!.groupValues[1].toInt()}
            require(names.isNotEmpty())
            return OfficeDraft.deck(names.map{name->
                parse(files.getValue(name)).documentElement.elements(drawing,"p").joinToString(" "){p->
                    p.elements(drawing,"t").joinToString(""){it.textContent}
                }.removePrefix("AKSARA   /   "+slide.matchEntire(name)!!.groupValues[1]+" ")
            })
        }
        val shared=files["xl/sharedStrings.xml"]?.let{parse(it).documentElement.elements(sheet,"si").map{it.textContent}}.orEmpty()
        val rows=parse(worksheet).documentElement.elements(sheet,"row")
        val result=mutableListOf<List<String>>()
        var count=0
        rows.forEach{row->
            val rn=row.getAttribute("r").takeIf{it.isNotEmpty()}?.toInt()?.minus(1)?:result.size
            require(rn in result.size until OfficeGrid.MAX_ROWS)
            while(result.size<rn){result.add(listOf(""));require(++count<=OfficeGrid.MAX_CELLS)}
            val cells=mutableListOf<String>()
            row.elements(sheet,"c").forEach{cell->
                val ref=cell.getAttribute("r")
                val at=if(ref.isBlank())cells.size else OfficeGrid.address(ref).also{require(it.row==rn)}.column
                require(at in cells.size until OfficeGrid.MAX_COLS)
                while(cells.size<at)cells.add("")
                val value=cell.elements(sheet,"v").firstOrNull()?.textContent.orEmpty()
                val formula=cell.elements(sheet,"f").firstOrNull()?.textContent
                cells.add(if(formula!=null)"="+formula else when(cell.getAttribute("t")){
                    "s"->shared[value.toInt()]
                    "inlineStr"->cell.elements(sheet,"t").joinToString(""){it.textContent}
                    else->value
                })
            }
            if(cells.isEmpty())cells.add("")
            count+=cells.size;require(count<=OfficeGrid.MAX_CELLS)
            result.add(cells)
        }
        return OfficeDraft.grid(result)
    }
}
