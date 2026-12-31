package my.aksara.nativeapp.core.platform

import org.w3c.dom.Document
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory

/** OOXML only. Security checks do not depend on optional desktop JAXP features
 * (Android's DOM factory throws even for setXIncludeAware(false)).
 * Decode once, reject DTDs before parsing, and pass a character stream, so
 * an encoding declaration cannot make the parser reinterpret checked bytes. */
internal object SafeOfficeXml {
    fun parse(data:ByteArray):Document {
        require(data.isNotEmpty() && data.size<=16_000_000)
        val encoding=when{
            data.size>=2 && data[0]==0xFE.toByte() && data[1]==0xFF.toByte() -> StandardCharsets.UTF_16
            data.size>=2 && data[0]==0xFF.toByte() && data[1]==0xFE.toByte() -> StandardCharsets.UTF_16
            data.size>=2 && data[0]==0.toByte() && data[1]==0x3C.toByte() -> StandardCharsets.UTF_16BE
            data.size>=2 && data[0]==0x3C.toByte() && data[1]==0.toByte() -> StandardCharsets.UTF_16LE
            else -> StandardCharsets.UTF_8
        }
        val raw=encoding.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(data)).toString().removePrefix("\uFEFF")
        require('\u0000' !in raw && "<!DOCTYPE" !in raw && "<!ENTITY" !in raw) {
            "OOXML document type and entity declarations are not allowed."
        }
        // DOM factories default to XInclude disabled and no schema/validation.
        // Never enable them; some Android implementations cannot set/get XInclude.
        val builder=DocumentBuilderFactory.newInstance().apply{
            isNamespaceAware=true
            isValidating=false
            isExpandEntityReferences=false
        }.newDocumentBuilder()
        builder.setEntityResolver{_,_->throw SAXException("External entities denied")}
        val doc=builder.parse(InputSource(raw.reader()))
        require(doc.doctype==null && doc.getElementsByTagNameNS("http://www.w3.org/2001/XInclude","*").length==0){
            "OOXML external inclusions are not allowed."
        }
        return doc
    }
}
