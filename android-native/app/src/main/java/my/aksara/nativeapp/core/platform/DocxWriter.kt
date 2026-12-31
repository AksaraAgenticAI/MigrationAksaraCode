package my.aksara.nativeapp.core.platform

import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Editable plain-text paragraphs shared by Typewriter and Chat artifacts. */
internal object DocxWriter {
    const val MIME="application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    private fun xml(s:String)=s.filter{it=='\t'||it=='\n'||it=='\r'||it.code in 32..0xfffd}.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")
    private const val START="""<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>"""
    private const val END="</w:body></w:document>"

    private fun paragraphs(text:String)=text.lineSequence().map { line ->
        "<w:p><w:r>"+line.split('\t').joinToString("<w:tab/>") {
            """<w:t xml:space="preserve">"""+xml(it)+"</w:t>"
        }+"</w:r></w:p>"
    }

    fun documentXml(text:String)=paragraphs(text).joinToString("",START,END)
    fun write(out:OutputStream,documentXml:String)=pack(out){emit->emit(documentXml)}

    // Long drafts are streamed paragraph by paragraph. The caller owns the destination.
    fun writeText(out:OutputStream,text:String,checkActive:()->Unit={})=pack(out){emit->
        emit(START)
        for(paragraph in paragraphs(text)){
            checkActive()
            emit(paragraph)
        }
        emit(END)
    }

    private fun pack(out:OutputStream,body:((String)->Unit)->Unit) {
        val destination=object:FilterOutputStream(out){
            override fun close()=flush()
            override fun write(bytes:ByteArray,offset:Int,length:Int)=out.write(bytes,offset,length)
        }
        ZipOutputStream(destination).use{zip->
            fun emit(text:String)=zip.write(text.toByteArray(Charsets.UTF_8))
            fun entry(name:String,text:String){
                zip.putNextEntry(ZipEntry(name))
                emit(text)
                zip.closeEntry()
            }
            entry("[Content_Types].xml","""<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
            entry("_rels/.rels","""<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            zip.putNextEntry(ZipEntry("word/document.xml"))
            body(::emit)
            zip.closeEntry()
        }
    }
}
