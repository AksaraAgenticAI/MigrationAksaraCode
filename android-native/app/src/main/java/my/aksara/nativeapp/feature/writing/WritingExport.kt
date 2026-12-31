package my.aksara.nativeapp.feature.writing

import my.aksara.nativeapp.core.platform.DocxWriter
import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.R

internal enum class WritingFormat(val mime:String,val extension:String) { TEXT("text/plain","txt"),PDF("application/pdf","pdf"),DOCX(DocxWriter.MIME,"docx") }

/** A name every file system and mail client accepts; the document's own title is kept wherever possible. */
internal fun exportFileName(title:String,format:WritingFormat):String =
    title.map{if(it.isISOControl()||it in "\\/:*?\"<>|")' ' else it}.joinToString("").trim().trim('.').replace(Regex("\\s+")," ").take(60).trim().ifBlank{"Aksara"}+"."+format.extension

internal object WritingExport {
    private const val PAGE_WIDTH=595
    private const val PAGE_HEIGHT=842
    private const val MARGIN=64f

    suspend fun write(context:Context,document:WritingDocument,format:WritingFormat,out:OutputStream)=withContext(Dispatchers.IO){
        when(format){
            WritingFormat.TEXT->out.write(WritingText.plain(document.sheets).toByteArray(Charsets.UTF_8))
            WritingFormat.DOCX->DocxWriter.writeText(out,WritingText.plain(document.sheets)){ensureActive()}
            WritingFormat.PDF->pdf(context,document,out){ensureActive()}
        }
        out.flush()
    }
    suspend fun save(context:Context,document:WritingDocument,format:WritingFormat,target:Uri) =
        withContext(Dispatchers.IO){(context.contentResolver.openOutputStream(target,"wt")?:throw IOException("Destination unavailable")).use{write(context,document,format,it)}}

    /** Copies live in the cache, one export at a time, and are readable only through the grant in this intent. */
    suspend fun share(context:Context,document:WritingDocument,format:WritingFormat,title:String):Intent=withContext(Dispatchers.IO){
        val folder=File(context.cacheDir,"writing-share")
        folder.deleteRecursively()
        if(!folder.mkdirs())throw IOException("Storage unavailable")
        val file=File(folder,exportFileName(title,format))
        file.outputStream().use{write(context,document,format,it)}
        val uri=FileProvider.getUriForFile(context,context.packageName+".autonomous.files",file)
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_STREAM,uri).putExtra(Intent.EXTRA_SUBJECT,title)
            .apply{clipData=android.content.ClipData.newRawUri(title,uri)}.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),null)
    }

    internal fun typeface(context:Context,face:TypeFace):Typeface = when(face){
        TypeFace.MONO->my.aksara.nativeapp.core.design.KeptTypefaces.file(context,R.font.jetbrains_mono_regular)
        TypeFace.MONO_BOLD->my.aksara.nativeapp.core.design.KeptTypefaces.file(context,R.font.jetbrains_mono_semibold)
        TypeFace.GROTESK->my.aksara.nativeapp.core.design.KeptTypefaces.file(context,R.font.space_grotesk)
        TypeFace.SANS->my.aksara.nativeapp.core.design.KeptTypefaces.file(context,R.font.dm_sans)
        TypeFace.HUMANIST->my.aksara.nativeapp.core.design.KeptTypefaces.file(context,R.font.manrope_variable)
        TypeFace.SERIF->Typeface.SERIF
    }?:Typeface.MONOSPACE

    private fun pdf(context:Context,document:WritingDocument,out:OutputStream,alive:()->Unit) {
        val paint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{
            typeface=typeface(context,document.face);color=document.inkColor.toInt();textSize=document.size*.7f
        }
        val paper=Paint().apply{color=document.paper.paper.toInt()}
        val rule=Paint().apply{color=document.paper.rule.toInt();strokeWidth=.6f}
        val pdf=PdfDocument()
        try{
            var number=0
            var page:PdfDocument.Page?=null
            var y=MARGIN
            fun begin():PdfDocument.Page {
                alive()
                page?.let(pdf::finishPage)
                val next=pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH,PAGE_HEIGHT,++number).create())
                next.canvas.drawRect(0f,0f,PAGE_WIDTH.toFloat(),PAGE_HEIGHT.toFloat(),paper)
                val step=paint.fontSpacing*1.45f
                if(document.paper==PaperStyle.RULED||document.paper==PaperStyle.GRID){
                    var line=MARGIN+step
                    while(line<PAGE_HEIGHT-MARGIN*.5f){next.canvas.drawLine(0f,line,PAGE_WIDTH.toFloat(),line,rule);line+=step}
                }
                if(document.paper==PaperStyle.GRID){var x=step;while(x<PAGE_WIDTH){next.canvas.drawLine(x,0f,x,PAGE_HEIGHT.toFloat(),rule);x+=step}}
                y=MARGIN;page=next
                return next
            }
            var continues=false
            for(sheet in document.sheets){
                var current=page?.takeIf{continues}?:begin()
                continues=sheet.flows
                if(sheet.text.isEmpty())continue
                val layout=StaticLayout.Builder.obtain(sheet.text,0,sheet.text.length,paint,(PAGE_WIDTH-MARGIN*2).toInt())
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f,1.45f).setIncludePad(false).build()
                for(line in 0 until layout.lineCount){
                    val height=layout.getLineBottom(line)-layout.getLineTop(line)
                    if(y+height>PAGE_HEIGHT-MARGIN)current=begin()
                    val canvas=current.canvas;val top=layout.getLineTop(line)
                    canvas.save()
                    canvas.clipRect(0f,y,PAGE_WIDTH.toFloat(),y+height)
                    canvas.translate(MARGIN,y-top)
                    layout.draw(canvas)
                    val from=layout.getLineStart(line);val to=layout.getLineEnd(line);val base=layout.getLineBaseline(line).toFloat()
                    for(strike in sheet.strikes)for(i in maxOf(from,strike.start) until minOf(to,strike.end))
                        canvas.drawText("x",layout.getPrimaryHorizontal(i),base,paint)
                    canvas.restore()
                    y+=height
                }
            }
            page?.let(pdf::finishPage)
            pdf.writeTo(out)
        }finally{pdf.close()}
    }
}
