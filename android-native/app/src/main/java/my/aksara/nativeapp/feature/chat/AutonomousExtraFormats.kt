package my.aksara.nativeapp.feature.chat

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.util.zip.ZipFile

internal object AutonomousExtraFormats {
    private val decl="""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>"""
    private val off="http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val sx="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private val px="http://schemas.openxmlformats.org/presentationml/2006/main"
    private val ax="http://schemas.openxmlformats.org/drawingml/2006/main"
    private fun xml(s:String)=s.filter{it=='\n'||it=='\t'||it=='\r'||it.code>=32}.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")
    private fun clean(s:String):String {
        val fence=96.toChar().toString().repeat(3)
        return s.trim().replace(Regex("^"+fence+"(?:json|csv|html)?\\s*",RegexOption.IGNORE_CASE),"").removeSuffix(fence).trim()
    }
    fun instructions(kind:AutonomousCore.Kind):String=when(kind){
        AutonomousCore.Kind.CSV,AutonomousCore.Kind.XLSX->"Return ONLY JSON {\"rows\":[[\"Column A\",\"Column B\"],[\"label\",123]]}. Equal column counts, actual supplied data or explicitly labeled examples, no invented research data, formulas or macros. "
        AutonomousCore.Kind.PPTX->"Return ONLY JSON {\"slides\":[{\"title\":\"Slide title\",\"bullets\":[\"Point 1\",\"Point 2\"]}]}. Up to 60 slides, at most six concise bullets each. No invented sources. "
        AutonomousCore.Kind.HTML->"Return ONLY JSON {\"title\":\"Page title\",\"sections\":[{\"heading\":\"Heading\",\"body\":\"Content\"}]}. Static HTML report, not executable website. "
        AutonomousCore.Kind.JSON->"Return ONLY the requested valid JSON object or array. "
        else->"Use readable plain text with headings and paragraphs. Do not invent research sources. "
    }
    fun rows(content:String):List<List<Any?>> {
        val a=JSONObject(clean(content)).getJSONArray("rows")
        require(a.length() in 1..5000)
        var columns=0
        return List(a.length()){i->
            val row=a.getJSONArray(i)
            require(row.length() in 1..128)
            if(i==0)columns=row.length() else require(row.length()==columns){"Column count is inconsistent."}
            List(columns){j->when(val v=row.get(j)){
                JSONObject.NULL->null
                is Number->{require(v.toDouble().isFinite());v}
                is Boolean->v
                is String->{require(v.length<=16000);v}
                else->error("Table value is invalid.")
            }}
        }
    }
    private fun csvCell(v:Any?):String {
        var s=v?.toString().orEmpty()
        if(v is String&&(s.trimStart().firstOrNull() in listOf('=','+','-','@')||s.startsWith("\t")||s.startsWith("\r")))s="'"+s
        return "\""+s.replace("\"","\"\"")+"\""
    }
    private fun col(n:Int):String{var v=n+1;var s="";while(v>0){v--;s=('A'+v%26)+s;v/=26};return s}
    private fun zip(output:File,parts:Map<String,String>){
        ZipOutputStream(output.outputStream().buffered()).use{z->parts.forEach{(name,body)->z.putNextEntry(ZipEntry(name));z.write(body.toByteArray(Charsets.UTF_8));z.closeEntry()}}
        ZipFile(output).use{z->parts.keys.forEach{require(z.getEntry(it)!=null)}}
    }
    private fun types(rows:List<Pair<String,String>>)=decl+"<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>"+rows.joinToString(""){(p,t)->"<Override PartName=\"/$p\" ContentType=\"$t\"/>"}+"</Types>"
    private fun rels(vararg rows:Triple<String,String,String>)=decl+"<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"+rows.joinToString(""){(id,t,target)->"<Relationship Id=\"$id\" Type=\"$off/$t\" Target=\"$target\"/>"}+"</Relationships>"
    private fun xlsx(content:String,output:File){
        val sheet=buildString{
            append(decl).append("<worksheet xmlns=\"$sx\"><sheetData>")
            rows(content).forEachIndexed{i,row->
                append("<row r=\"${i+1}\">")
                row.forEachIndexed{j,v->
                    val ref=col(j)+(i+1)
                    when(v){
                        null->append("<c r=\"$ref\"/>")
                        is Number->append("<c r=\"$ref\"><v>$v</v></c>")
                        is Boolean->append("<c r=\"$ref\" t=\"b\"><v>${if(v)1 else 0}</v></c>")
                        else->append("<c r=\"$ref\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xml(v.toString())}</t></is></c>")
                    }
                };append("</row>")
            };append("</sheetData></worksheet>")
        }
        zip(output,linkedMapOf(
            "[Content_Types].xml" to types(listOf("xl/workbook.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml","xl/worksheets/sheet1.xml" to "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml")),
            "_rels/.rels" to rels(Triple("rId1","officeDocument","xl/workbook.xml")),
            "xl/workbook.xml" to decl+"<workbook xmlns=\"$sx\" xmlns:r=\"$off\"><sheets><sheet name=\"Data\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to rels(Triple("rId1","worksheet","worksheets/sheet1.xml")),
            "xl/worksheets/sheet1.xml" to sheet))
    }
    data class Slide(val title:String,val bullets:List<String>)
    fun slides(content:String):List<Slide>{
        val a=JSONObject(clean(content)).getJSONArray("slides")
        require(a.length() in 1..60)
        return List(a.length()){i->val s=a.getJSONObject(i);val b=s.getJSONArray("bullets");require(b.length() in 0..6);val title=s.getString("title");require(title.length in 1..120);Slide(title,List(b.length()){j->b.getString(j).also{require(it.length in 1..240)}})}
    }
    private fun pptx(content:String,output:File){
        val slides=slides(content)
        val base="application/vnd.openxmlformats-officedocument.presentationml."
        val parts=linkedMapOf<String,String>()
        parts["[Content_Types].xml"]=types(listOf("ppt/presentation.xml" to base+"presentation.main+xml","ppt/slideMasters/slideMaster1.xml" to base+"slideMaster+xml","ppt/slideLayouts/slideLayout1.xml" to base+"slideLayout+xml","ppt/theme/theme1.xml" to "application/vnd.openxmlformats-officedocument.theme+xml")+slides.indices.map{"ppt/slides/slide${it+1}.xml" to base+"slide+xml"})
        parts["_rels/.rels"]=rels(Triple("rId1","officeDocument","ppt/presentation.xml"))
        val ns="xmlns:p=\"$px\" xmlns:a=\"$ax\" xmlns:r=\"$off\""
        parts["ppt/presentation.xml"]=decl+"<p:presentation $ns><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>"+slides.indices.joinToString(""){"<p:sldId id=\"${256+it}\" r:id=\"rId${it+2}\"/>"}+"</p:sldIdLst><p:sldSz cx=\"12192000\" cy=\"6858000\" type=\"screen16x9\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>"
        parts["ppt/_rels/presentation.xml.rels"]=rels(*(listOf(Triple("rId1","slideMaster","slideMasters/slideMaster1.xml"))+slides.indices.map{Triple("rId${it+2}","slide","slides/slide${it+1}.xml")}).toTypedArray())
        val group="<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"
        val mapping="<p:clrMap accent1=\"accent1\" accent2=\"accent2\" accent3=\"accent3\" accent4=\"accent4\" accent5=\"accent5\" accent6=\"accent6\" bg1=\"lt1\" bg2=\"lt2\" folHlink=\"folHlink\" hlink=\"hlink\" tx1=\"dk1\" tx2=\"dk2\"/>"
        parts["ppt/slideMasters/slideMaster1.xml"]=decl+"<p:sldMaster $ns><p:cSld><p:spTree>$group</p:spTree></p:cSld>$mapping<p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst><p:txStyles><p:titleStyle/><p:bodyStyle/><p:otherStyle/></p:txStyles></p:sldMaster>"
        parts["ppt/slideMasters/_rels/slideMaster1.xml.rels"]=rels(Triple("rId1","slideLayout","../slideLayouts/slideLayout1.xml"),Triple("rId2","theme","../theme/theme1.xml"))
        parts["ppt/slideLayouts/slideLayout1.xml"]=decl+"<p:sldLayout $ns type=\"blank\" preserve=\"1\"><p:cSld><p:spTree>$group</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>"
        parts["ppt/slideLayouts/_rels/slideLayout1.xml.rels"]=rels(Triple("rId1","slideMaster","../slideMasters/slideMaster1.xml"))
        val colors=listOf("dk1" to "101722","lt1" to "FFFFFF","dk2" to "253145","lt2" to "F2F4F8","accent1" to "B68D40","accent2" to "277A78","accent3" to "657A9D","accent4" to "A35E63","accent5" to "866BA6","accent6" to "64835B","hlink" to "2166B1","folHlink" to "765E9B")
        val fills=(1..3).joinToString(""){"<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"}
        val lines=(1..3).joinToString(""){"<a:ln w=\"12700\"><a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill><a:prstDash val=\"solid\"/></a:ln>"}
        val effects=(1..3).joinToString(""){"<a:effectStyle><a:effectLst/></a:effectStyle>"}
        parts["ppt/theme/theme1.xml"]=decl+"<a:theme xmlns:a=\"$ax\" name=\"Aksara\"><a:themeElements><a:clrScheme name=\"Aksara\">"+colors.joinToString(""){(k,v)->"<a:$k><a:srgbClr val=\"$v\"/></a:$k>"}+"</a:clrScheme><a:fontScheme name=\"Aksara\"><a:majorFont><a:latin typeface=\"Arial\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:majorFont><a:minorFont><a:latin typeface=\"Arial\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:minorFont></a:fontScheme><a:fmtScheme name=\"Aksara\"><a:fillStyleLst>$fills</a:fillStyleLst><a:lnStyleLst>$lines</a:lnStyleLst><a:effectStyleLst>$effects</a:effectStyleLst><a:bgFillStyleLst>$fills</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"
        fun shape(id:Int,x:Int,y:Int,w:Int,h:Int,paragraphs:List<String>,size:Int,color:String,bold:Boolean):String{
            val body=paragraphs.joinToString(""){s->"<a:p><a:r><a:rPr lang=\"ms-MY\" sz=\"$size\" b=\"${if(bold)1 else 0}\"><a:solidFill><a:srgbClr val=\"$color\"/></a:solidFill></a:rPr><a:t>${xml(s)}</a:t></a:r><a:endParaRPr lang=\"ms-MY\" sz=\"$size\"/></a:p>"}
            return "<p:sp><p:nvSpPr><p:cNvPr id=\"$id\" name=\"Text $id\"/><p:cNvSpPr txBox=\"1\"/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x=\"$x\" y=\"$y\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom><a:noFill/><a:ln><a:noFill/></a:ln></p:spPr><p:txBody><a:bodyPr wrap=\"square\"><a:normAutofit/></a:bodyPr><a:lstStyle/>$body</p:txBody></p:sp>"
        }
        slides.forEachIndexed{i,s->
            val title=shape(2,650000,500000,10892000,1200000,listOf(s.title),3500,"EBC77F",true)
            val bullets=shape(3,700000,1900000,10792000,4000000,s.bullets.ifEmpty{listOf("")}.map{if(it.isBlank())it else "•  "+it},2400,"FFFFFF",false)
            val footer=shape(4,700000,6200000,10792000,400000,listOf("AKSARA  ·  ${i+1}/${slides.size}"),1200,"B7C1D0",false)
            parts["ppt/slides/slide${i+1}.xml"]=decl+"<p:sld $ns><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"101722\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree>$group$title$bullets$footer</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>"
            parts["ppt/slides/_rels/slide${i+1}.xml.rels"]=rels(Triple("rId1","slideLayout","../slideLayouts/slideLayout1.xml"))
        }
        zip(output,parts)
    }
    fun write(kind:AutonomousCore.Kind,content:String,output:File){
        when(kind){
            AutonomousCore.Kind.CSV->output.writeText(rows(content).joinToString("\r\n"){row->row.joinToString(","){csvCell(it)}}+"\r\n")
            AutonomousCore.Kind.JSON->{val parser=JSONTokener(clean(content));val v=parser.nextValue();require(v is JSONObject||v is JSONArray);require(parser.nextClean()==0.toChar());output.writeText(if(v is JSONObject)v.toString(2)else (v as JSONArray).toString(2))}
            AutonomousCore.Kind.HTML->{
                val obj=JSONObject(clean(content));val title=xml(obj.getString("title"));val a=obj.getJSONArray("sections");require(a.length() in 1..100)
                output.writeText("<!doctype html><html lang=\"ms\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>$title</title><style>body{font:17px system-ui;max-width:900px;margin:40px auto;padding:20px;color:#182333}h1,h2{color:#805e28}p{white-space:pre-wrap;line-height:1.7}</style></head><body><h1>$title</h1>"+(0 until a.length()).joinToString(""){val s=a.getJSONObject(it);"<section><h2>${xml(s.getString("heading"))}</h2><p>${xml(s.getString("body"))}</p></section>"}+"</body></html>")
            }
            AutonomousCore.Kind.XLSX->xlsx(content,output)
            AutonomousCore.Kind.PPTX->pptx(content,output)
            else->error("Additional format is not supported.")
        }
        require(output.isFile&&output.length()>0)
    }
}
