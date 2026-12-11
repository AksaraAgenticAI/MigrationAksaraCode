package my.aksara.nativeapp.core.platform
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Local presentation only; never modifies inference payload or uploads preview data. */
internal object AttachmentPreviewReader {
    suspend fun enrich(context:Context,uri:Uri,mime:String,attachment:Attachment):Attachment=withContext(Dispatchers.IO){
        val base=attachment.copy(previewMime=mime)
        try {
            when {
                mime=="application/pdf" -> {
                    val bitmap=context.contentResolver.openFileDescriptor(uri,"r")?.use { fd ->
                        PdfRenderer(fd).use { renderer ->
                            if(renderer.pageCount==0)null else renderer.openPage(0).use { page ->
                                val scale=384f/maxOf(page.width,page.height).coerceAtLeast(1)
                                Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888).also {
                                    it.eraseColor(Color.WHITE)
                                    page.render(it,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                            }
                        }
                    }
                    base.copy(previewBitmap=bitmap)
                }
                mime.startsWith("video/")||mime.startsWith("audio/")->{
                    val retriever=MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context,uri)
                        val duration=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf{it>0}
                        val frame=if(mime.startsWith("video/"))retriever.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,320,180) else null
                        base.copy(previewBitmap=frame,durationMs=duration)
                    }finally{retriever.release()}
                }
                else->base
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){base}
    }
}
