package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.platform.DocxWriter
import my.aksara.nativeapp.feature.writing.WritingDocument
import my.aksara.nativeapp.feature.writing.WritingExport
import my.aksara.nativeapp.feature.writing.WritingFormat
import my.aksara.nativeapp.feature.writing.WritingSheet
import java.io.File

/** The production CreateDocument path. Complete the new document before opening
 * the provider destination; even cancellation during generation cannot truncate it. */
internal object OfficeTransfer {
    suspend fun export(context:Context,uri:Uri,draft:OfficeDraft,format:String)=withContext(Dispatchers.IO){
        ExploreStore.requireDocumentUri(uri)
        val file=File.createTempFile("office-export-", ".$format",context.cacheDir)
        try{
            file.outputStream().use{out->
                val body=draft.asText()
                when(format){
                    "pdf"->WritingExport.write(context,WritingDocument("office",sheets=listOf(WritingSheet(body))),WritingFormat.PDF,out)
                    "xlsx"->OfficeFiles.workbookDraft(out,draft.switch(OfficeMode.SPREADSHEET)){ensureActive()}
                    "pptx"->OfficeFiles.slidesDraft(out,draft.switch(OfficeMode.PRESENTATION)){ensureActive()}
                    "md"->out.write(body.toByteArray())
                    "html"->out.write((if(draft.mode==OfficeMode.DOCUMENT&&draft.paragraphStyles.isNotEmpty())OfficeFiles.documentHtml(draft) else OfficeFiles.html(body)).toByteArray())
                    "docx"->if(draft.mode==OfficeMode.DOCUMENT&&draft.paragraphStyles.isNotEmpty())DocxWriter.write(out,OfficeFiles.documentXml(draft){ensureActive()}) else DocxWriter.writeText(out,body){ensureActive()}
                    "tsv"->out.write(ExploreEngines.table(draft.switch(OfficeMode.SPREADSHEET).rows()).toByteArray())
                    else->error("Unknown Office export format")
                }
            }
            require(file.length()>0);ensureActive()
            requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use{out->
                file.inputStream().use{input->
                    val buffer=ByteArray(16_384)
                    while(true){ensureActive();val n=input.read(buffer);if(n<0)break;out.write(buffer,0,n)}
                }
            }
        }finally{file.delete()}
    }
}
