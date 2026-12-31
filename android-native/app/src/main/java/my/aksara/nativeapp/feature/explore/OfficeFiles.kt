package my.aksara.nativeapp.feature.explore

import my.aksara.nativeapp.core.platform.SafeOfficeXml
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
    private const val packageRel="${ns}package/2006/relationships"
    // Package-wide ZIP entry cap is 4096 already. Give relationship XML its own
    // cardinality bound, independent of how many entries the ZIP contains.
    private const val MAX_RELATIONSHIPS=4096
    private const val MAX_RELATIONSHIP_ID=256
    private const val MAX_SLIDE_TEXT=32_767 // existing OfficeGrid cell / OfficeSlideObject limit
    private const val MAX_SLIDE_TEXT_NODES=65_536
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
    private fun attr(value:String)=xml(value).replace("\"","&quot;")
    fun workbook(out:OutputStream,rows:List<List<String>>,check:()->Unit={})=workbookDraft(out,OfficeDraft.grid(rows),check)
    fun workbookDraft(out:OutputStream,draft:OfficeDraft,check:()->Unit={}){
        val sheets=draft.sheets();OfficeWorkspaceModel.validate(sheets)
        // Style index 0 is default; style table is bounded to the supported native formats.
        val styles=(listOf(OfficeCellStyle())+sheets.flatMap{it.formats.values}).distinct()
        ZipOutputStream(out).use{zip->
            with(Package(zip)){
                val sheetManifest=sheets.mapIndexed{i,s->"""<sheet name="${attr(s.name)}" sheetId="${i+1}" r:id="rId${i+1}"/>"""}.joinToString("")
                part("xl/workbook.xml","""<workbook xmlns="$sheet" xmlns:r="$rel"><sheets>$sheetManifest</sheets></workbook>""","spreadsheetml.sheet.main")
                links("xl/_rels/workbook.xml.rels",sheets.indices.map{"worksheet" to "worksheets/sheet${it+1}.xml"}+listOf("styles" to "styles.xml"))
                val xf=styles.joinToString(""){format->"""<xf numFmtId="0" fontId="${if(format.bold)1 else 0}" fillId="0" borderId="0" xfId="0" applyAlignment="1" applyFont="1"><alignment horizontal="${format.align.name.lowercase()}"/></xf>"""}
                part("xl/styles.xml","""<styleSheet xmlns="$sheet"><fonts count="2"><font><sz val="11"/><name val="Arial"/></font><font><b/><sz val="11"/><name val="Arial"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="${styles.size}">$xf</cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>""","spreadsheetml.styles")
                sheets.forEachIndexed{index,s->
                    part("xl/worksheets/sheet${index+1}.xml",buildString{
                        append("""<worksheet xmlns="$sheet"><sheetData>""")
                        s.rows().forEachIndexed{i,line->
                            check()
                            append("""<row r="${i+1}">""")
                            line.forEachIndexed{j,value->
                                val at=column(j)+(i+1)
                                val style=styles.indexOf(s.formats[at]?:OfficeCellStyle())
                                append("""<c r="$at" s="$style" t="inlineStr"><is><t xml:space="preserve">${xml(value).replace("\r","&#13;")}</t></is></c>""")
                            }
                            append("</row>")
                        }
                        append("</sheetData></worksheet>")
                    },"spreadsheetml.worksheet")
                }
                finish("xl/workbook.xml")
            }
        }
    }
    fun documentXml(draft:OfficeDraft,check:()->Unit={}):String=buildString{
        append("""<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="${ns}wordprocessingml/2006/main"><w:body>""")
        var number=0
        draft.paragraphs().forEachIndexed{i,line->
            check()
            val style=draft.style(i)
            val size=if(style.kind==OfficeParagraphKind.HEADING)36 else 22
            val prefix=when(style.kind){OfficeParagraphKind.BULLET->"• ";OfficeParagraphKind.NUMBERED->"${++number}. ";else->{number=0;""}}
            append("""<w:p><w:pPr><w:jc w:val="${style.align.name.lowercase()}"/><w:spacing w:after="${OfficeParagraphStyle.afterTwips[style.spacing]}" w:line="${(OfficeParagraphStyle.lineScale[style.spacing]*240).toInt()}" w:lineRule="auto"/>""")
            if(style.kind==OfficeParagraphKind.HEADING)append("""<w:outlineLvl w:val="0"/>""")
            append("</w:pPr><w:r><w:rPr>")
            if(style.bold||style.kind==OfficeParagraphKind.HEADING)append("<w:b/>")
            if(style.italic)append("<w:i/>")
            append("""<w:sz w:val="$size"/></w:rPr>""")
            append((prefix+line).split('\t').joinToString("<w:tab/>"){"""<w:t xml:space="preserve">${xml(it)}</w:t>"""})
            append("</w:r></w:p>")
        }
        append("</w:body></w:document>")
    }
    fun documentHtml(draft:OfficeDraft):String=buildString{
        append("<!doctype html><meta charset=utf-8><title>Aksara</title>")
        var number=0
        draft.paragraphs().forEachIndexed{i,line->
            val style=draft.style(i)
            val tag=if(style.kind==OfficeParagraphKind.HEADING)"h1" else "p"
            val prefix=when(style.kind){OfficeParagraphKind.BULLET->"• ";OfficeParagraphKind.NUMBERED->"${++number}. ";else->{number=0;""}}
            append("<$tag style=\"text-align:${style.align.name.lowercase()};line-height:${OfficeParagraphStyle.lineScale[style.spacing]};margin-bottom:${OfficeParagraphStyle.afterTwips[style.spacing]/20}pt;white-space:pre-wrap\">")
            if(style.bold)append("<strong>");if(style.italic)append("<em>")
            append(xml(prefix+line))
            if(style.italic)append("</em>");if(style.bold)append("</strong>")
            append("</$tag>")
        }
    }
    fun lessons(text:String)=text.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.flatMap{
        it.chunked(360).asSequence()
    }.toList().also{require(it.isNotEmpty())}

    fun slides(out:OutputStream,text:String,check:()->Unit={})=slides(out,lessons(text),check)
    fun slides(out:OutputStream,pages:List<String>,check:()->Unit={})=writeSlides(out,pages,emptyList(),check)
    fun slidesDraft(out:OutputStream,draft:OfficeDraft,check:()->Unit={})=writeSlides(out,draft.pages(),draft.slideObjects,check)
    private fun writeSlides(out:OutputStream,pages:List<String>,objects:List<List<OfficeSlideObject>>,check:()->Unit){
        if(objects.isNotEmpty()){OfficeWorkspaceModel.validateSlides(objects);require(objects.size==pages.size)}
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
                    if(objects.isNotEmpty()){
                        val shapes=objects[i].mapIndexed{j,box->
                            val shapeId=j+2
                            val x=12192000L*box.x/1000;val y=6858000L*box.y/1000
                            val w=12192000L*box.width/1000;val h=6858000L*box.height/1000
                            val size=if(box.bold)2400 else 2000
                            """<p:sp><p:nvSpPr><p:cNvPr id="$shapeId" name="Aksara Text Box $shapeId"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="$x" y="$y"/><a:ext cx="$w" cy="$h"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr><p:txBody><a:bodyPr><a:normAutofit/></a:bodyPr><a:lstStyle/><a:p><a:r><a:rPr sz="$size" b="${if(box.bold)1 else 0}"/><a:t>${xml(box.text).replace("\r","&#13;")}</a:t></a:r></a:p></p:txBody></p:sp>"""
                        }.joinToString("")
                        part("ppt/slides/slide$n.xml","""<p:sld $attrs><p:cSld><p:spTree>$group$shapes</p:spTree></p:cSld></p:sld>""","presentationml.slide")
                    }else{
                        part("ppt/slides/slide$n.xml","""<p:sld $attrs><p:cSld><p:spTree>$group<p:sp><p:nvSpPr><p:cNvPr id="2" name="Lesson $n"/><p:cNvSpPr txBox="1"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="800000" y="500000"/><a:ext cx="10592000" cy="5858000"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom><a:noFill/></p:spPr><p:txBody><a:bodyPr anchor="ctr"><a:normAutofit/></a:bodyPr><a:lstStyle/><a:p><a:r><a:rPr sz="1600" b="1"><a:solidFill><a:srgbClr val="166F71"/></a:solidFill></a:rPr><a:t>AKSARA   /   $n</a:t></a:r></a:p><a:p><a:r><a:rPr sz="${if(page.length>150)2200 else 3200}"><a:solidFill><a:srgbClr val="192739"/></a:solidFill></a:rPr><a:t>${xml(page)}</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>""","presentationml.slide")
                    }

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
    /** Read ordered local worksheets or slides; never execute formulas or external relationships. */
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
                val keep=entry.name in setOf("xl/workbook.xml","xl/_rels/workbook.xml.rels","xl/sharedStrings.xml","xl/styles.xml","ppt/presentation.xml","ppt/_rels/presentation.xml.rels")||worksheetPath.matches(entry.name)||slide.matches(entry.name)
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
        fun parse(data:ByteArray)=SafeOfficeXml.parse(data)
        fun org.w3c.dom.Element.elements(ns:String,name:String,limit:Int=Int.MAX_VALUE):List<org.w3c.dom.Element>{
            val nodes=getElementsByTagNameNS(ns,name)
            val size=nodes.length
            require(size<=limit)
            return List(size){nodes.item(it) as org.w3c.dom.Element}
        }
        // Validate cardinality, identities and a one-to-one local manifest before
        // opening a single target. An aliased slide/worksheet must not multiply
        // the bounded compressed package into arbitrary DOM parsing and text.
        fun orderedParts(root:String,rootRels:String,tagNs:String,tag:String,prefix:String,allowed:Regex,limit:Int):List<String>?{
            val manifest=files[root]?:return null
            val entries=parse(manifest).documentElement.elements(tagNs,tag,limit)
            val relationships=parse(requireNotNull(files[rootRels])).documentElement
            require(relationships.namespaceURI==packageRel&&relationships.localName=="Relationships")
            val nodes=relationships.elements(packageRel,"Relationship",MAX_RELATIONSHIPS)
            val byId=HashMap<String,org.w3c.dom.Element>(nodes.size)
            nodes.forEach{node->
                val id=node.getAttribute("Id")
                require(id.isNotBlank()&&id.length<=MAX_RELATIONSHIP_ID&&byId.put(id,node)==null)
            }
            val usedRefs=hashSetOf<String>()
            val usedParts=hashSetOf<String>()
            val intrinsicIds=hashSetOf<String>()
            return entries.map{element->
                val intrinsic=element.getAttribute(if(tag=="sheet")"sheetId" else "id")
                // The simple imported subset can lack numeric intrinsic IDs, but
                // any IDs declared in a manifest must be distinct.
                require(intrinsic.isEmpty()||intrinsic.length<=MAX_RELATIONSHIP_ID&&intrinsicIds.add(intrinsic))
                val id=element.getAttributeNS(rel,"id")
                require(id.isNotBlank()&&id.length<=MAX_RELATIONSHIP_ID&&usedRefs.add(id))
                val link=requireNotNull(byId[id])
                require(link.getAttribute("TargetMode") in setOf("","Internal"))
                val target=link.getAttribute("Target")
                val path=if(target.startsWith("/"))target.removePrefix("/") else prefix+target
                require(allowed.matches(path)&&path in files&&usedParts.add(path))
                path
            }
        }
        fun numberedParts(pattern:Regex,limit:Int):List<String>{
            val names=files.keys.filter(pattern::matches)
            require(names.size<=limit)
            return names.sortedBy{pattern.matchEntire(it)!!.groupValues[1].toInt()}
        }
        val sheetNames=orderedParts("xl/workbook.xml","xl/_rels/workbook.xml.rels",sheet,"sheet","xl/",worksheetPath,OfficeWorkspaceModel.MAX_SHEETS)
            ?:numberedParts(worksheetPath,OfficeWorkspaceModel.MAX_SHEETS)
        if(sheetNames.isEmpty()){
            val names=orderedParts("ppt/presentation.xml","ppt/_rels/presentation.xml.rels",ppt,"sldId","ppt/",slide,OfficeWorkspaceModel.MAX_SLIDES)
                ?:numberedParts(slide,OfficeWorkspaceModel.MAX_SLIDES)
            require(names.isNotEmpty())
            fun appendLimited(out:StringBuilder,text:String,limit:Int){
                require(text.length<=limit-out.length)
                out.append(text)
            }
            fun appendRuns(out:StringBuilder,element:org.w3c.dom.Element,limit:Int){
                val runs=element.getElementsByTagNameNS(drawing,"t")
                val size=runs.length
                require(size<=MAX_SLIDE_TEXT_NODES)
                for(i in 0 until size){
                    val run=runs.item(i) as org.w3c.dom.Element
                    // A real OOXML text run has no descendant text run. Reject
                    // malformed nested a:t, which would repeat descendant text.
                    require(run.getElementsByTagNameNS(drawing,"t").length==0)
                    appendLimited(out,run.textContent,limit)
                }
            }
            fun visible(root:org.w3c.dom.Element,name:String,remaining:Int):String{
                val prefix="AKSARA   /   "+slide.matchEntire(name)!!.groupValues[1]+" "
                val limit=minOf(remaining,MAX_SLIDE_TEXT)
                val withPrefix=limit+prefix.length
                val paragraphs=root.elements(drawing,"p",MAX_SLIDE_TEXT_NODES)
                val out=StringBuilder()
                paragraphs.forEachIndexed{i,p->
                    require(p.getElementsByTagNameNS(drawing,"p").length==0)
                    if(i>0)appendLimited(out," ",withPrefix)
                    appendRuns(out,p,withPrefix)
                }
                return out.toString().removePrefix(prefix).also{require(it.length<=limit)}
            }
            fun ownObjects(root:org.w3c.dom.Element,remaining:Int):List<OfficeSlideObject>?{
                val nodes=root.getElementsByTagNameNS(ppt,"sp")
                val size=nodes.length
                if(size !in 1..OfficeWorkspaceModel.MAX_OBJECTS)return null
                val result=ArrayList<OfficeSlideObject>(size)
                var length=0
                return try{
                    for(i in 0 until size){
                        val sp=nodes.item(i) as org.w3c.dom.Element
                        if(sp.getElementsByTagNameNS(ppt,"sp").length!=0||
                            !(sp.getElementsByTagNameNS(ppt,"cNvPr").item(0) as? org.w3c.dom.Element)?.getAttribute("name").orEmpty().startsWith("Aksara Text Box "))return null
                        val off=sp.getElementsByTagNameNS(drawing,"off").item(0) as org.w3c.dom.Element
                        val ext=sp.getElementsByTagNameNS(drawing,"ext").item(0) as org.w3c.dom.Element
                        fun units(raw:String,scale:Long):Int{
                            val value=raw.toLong()
                            require(value in 0..scale)
                            return ((value*1000+scale/2)/scale).toInt()
                        }
                        if(i>0)length++ // the stored native slide inserts a newline between boxes
                        val out=StringBuilder()
                        appendRuns(out,sp,minOf(remaining,MAX_SLIDE_TEXT)-length)
                        length+=out.length
                        result.add(OfficeSlideObject(out.toString(),
                            units(off.getAttribute("x"),12192000),units(off.getAttribute("y"),6858000),
                            units(ext.getAttribute("cx"),12192000),units(ext.getAttribute("cy"),6858000),
                            (sp.getElementsByTagNameNS(drawing,"rPr").item(0) as? org.w3c.dom.Element)?.getAttribute("b")=="1"))
                    }
                    require(length<=minOf(remaining,MAX_SLIDE_TEXT))
                    result
                }catch(_:Exception){null} // incompatible geometry may still have safe visible text
            }
            // Parse each unique slide only once. Maintain independent budgets for
            // native geometry and legacy visible text until the import format is
            // known. If neither representation fits, fail before the next slide.
            val native=ArrayList<List<OfficeSlideObject>>(names.size)
            val pages=ArrayList<String>(names.size)
            var nativeChars=0
            var pageChars=0
            var nativePossible=true
            var pagesPossible=true
            names.forEach{name->
                val root=parse(files.getValue(name)).documentElement
                if(nativePossible){
                    val objects=ownObjects(root,OfficeGrid.MAX_CHARS-nativeChars)
                    if(objects==null){nativePossible=false;native.clear()}
                    else{
                        nativeChars+=objects.sumOf{it.text.length}+objects.size-1
                        native.add(objects)
                    }
                }
                if(pagesPossible){
                    val page=try{visible(root,name,OfficeGrid.MAX_CHARS-pageChars)}catch(_:IllegalArgumentException){null}
                    if(page==null){pagesPossible=false;pages.clear()}
                    else{pageChars+=page.length;pages.add(page)}
                }
                require(nativePossible||pagesPossible)
            }
            if(nativePossible)return OfficeDraft.arrangedDeck(native)
            require(pagesPossible)
            return OfficeDraft.deck(pages)
        }
        val shared=files["xl/sharedStrings.xml"]?.let{parse(it).documentElement.elements(sheet,"si",OfficeGrid.MAX_CELLS).map{si->
            require(si.getElementsByTagNameNS(sheet,"si").length==0)
            si.textContent
        }}.orEmpty()
        val names=files["xl/workbook.xml"]?.let{parse(it).documentElement.elements(sheet,"sheet",OfficeWorkspaceModel.MAX_SHEETS).map{it.getAttribute("name")}}?:sheetNames.indices.map{if(it==0)"Aksara" else "Sheet ${it+1}"}
        require(sheetNames.size==names.size&&sheetNames.size<=OfficeWorkspaceModel.MAX_SHEETS)
        val styles=files["xl/styles.xml"]?.let{xml->
            val root=parse(xml).documentElement
            val fonts=root.elements(sheet,"fonts").firstOrNull()?.elements(sheet,"font",OfficeGrid.MAX_CELLS).orEmpty()
            root.elements(sheet,"cellXfs").firstOrNull()?.elements(sheet,"xf",OfficeGrid.MAX_CELLS).orEmpty().map{style->
                val font=fonts.getOrNull(style.getAttribute("fontId").toIntOrNull()?:0)
                val bold=font?.elements(sheet,"b")?.firstOrNull()?.getAttribute("val")?.let{it!="0"&&it!="false"}?:false
                val alignment=style.elements(sheet,"alignment").firstOrNull()?.getAttribute("horizontal")
                OfficeCellStyle(bold,when(alignment){"center"->OfficeAlign.CENTER;"right"->OfficeAlign.RIGHT;else->OfficeAlign.LEFT})
            }
        }.orEmpty()
        var count=0
        var chars=0L
        val workbook=sheetNames.mapIndexed{index,path->
            val rows=parse(files.getValue(path)).documentElement.elements(sheet,"row",OfficeGrid.MAX_ROWS)
            val result=mutableListOf<List<String>>()
            val formats=linkedMapOf<String,OfficeCellStyle>()
            rows.forEach{row->
                require(row.getElementsByTagNameNS(sheet,"row").length==0)
                val rn=row.getAttribute("r").takeIf{it.isNotEmpty()}?.toInt()?.minus(1)?:result.size
                require(rn in result.size until OfficeGrid.MAX_ROWS)
                while(result.size<rn){result.add(listOf(""));require(++count<=OfficeGrid.MAX_CELLS)}
                val cells=mutableListOf<String>()
                row.elements(sheet,"c",OfficeGrid.MAX_COLS).forEach{cell->
                    val ref=cell.getAttribute("r")
                    val at=if(ref.isBlank())cells.size else OfficeGrid.address(ref).also{require(it.row==rn)}.column
                    require(at in cells.size until OfficeGrid.MAX_COLS)
                    require(count+at<OfficeGrid.MAX_CELLS)
                    while(cells.size<at)cells.add("")
                    val value=cell.elements(sheet,"v").firstOrNull()?.textContent.orEmpty()
                    val formula=cell.elements(sheet,"f").firstOrNull()?.textContent
                    val text=if(formula!=null)"="+formula else when(cell.getAttribute("t")){
                        "s"->shared[value.toInt()]
                        "inlineStr"->cell.elements(sheet,"t").joinToString(""){it.textContent}
                        else->value
                    }
                    chars+=text.length;require(chars<=OfficeGrid.MAX_CHARS)
                    cells.add(text)
                    styles.getOrNull(cell.getAttribute("s").toIntOrNull()?:0)?.takeIf{it!=OfficeCellStyle()}?.let{formats[column(at)+(rn+1)]=it}
                }
                if(cells.isEmpty())cells.add("")
                count+=cells.size;require(count<=OfficeGrid.MAX_CELLS)
                result.add(cells)
            }
            OfficeSheet(names[index],OfficeGrid.encode(result),formats)
        }
        return OfficeDraft.book(workbook)
    }
}
