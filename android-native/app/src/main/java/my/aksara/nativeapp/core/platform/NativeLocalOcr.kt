package my.aksara.nativeapp.core.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.os.ParcelFileDescriptor
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import my.aksara.nativeapp.core.design.appText

/** Explicit local OCR. Only already-selected workspace files, no cloud inference or auto upload. */
internal object NativeLocalOcr {
    private const val MAX_BYTES=22*1024*1024
    private const val MAX_EDGE=2000
    fun supports(name:String)=name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in setOf("jpg","jpeg","png","webp","bmp","pdf")
    suspend fun read(context:Context,file:File):String=withContext(Dispatchers.IO){
        require(supports(file.name)){"OCR format is not supported."}
        require(Files.isRegularFile(file.toPath(),NOFOLLOW_LINKS)&&file.length() in 1L..MAX_BYTES.toLong()){"OCR needs a regular file of at most 22 MiB."}
        val data=Files.newInputStream(file.toPath(),NOFOLLOW_LINKS).use{it.readNBytes(MAX_BYTES+1)}
        require(data.size in 1..MAX_BYTES){"Had OCR 22 MiB."}
        if(file.extension.equals("pdf",true)){
            val tmp=File.createTempFile("native-ocr-",".pdf",context.cacheDir)
            try{
                tmp.writeBytes(data)
                val descriptor=ParcelFileDescriptor.open(tmp,ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer=try{PdfRenderer(descriptor)}catch(e:Exception){descriptor.close();throw e}
                renderer.use{pdf->
                    val total=pdf.pageCount
                    val count=minOf(total,3)
                    val results=mutableListOf<String>()
                    for(index in 0 until count){
                        val bitmap=pdf.openPage(index).use{page->
                            val scale=MAX_EDGE.toFloat()/maxOf(page.width,page.height).coerceAtLeast(1)
                            val result=Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                            try{result.eraseColor(Color.WHITE);page.render(result,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);result}
                            catch(e:Exception){result.recycle();throw e}
                        }
                        results.add(appText("Page ","Halaman ")+(index+1)+":\n"+recognize(context,bitmap).take(4000).ifBlank{appText("No text was found.","Tiada teks dikesan.")})
                    }
                    appText("Read on this device (Latin) · $count/$total pages\n\n","OCR setempat (Latin) · $count/$total halaman\n\n")+results.joinToString("\n\n")+
                        appText("\n\nCheck the spelling and layout; tables and blurred writing may be wrong.","\n\nSemak ejaan dan susun atur; jadual atau tulisan kabur mungkin tidak tepat.")
                }
            }finally{tmp.delete()}
        }else{
            val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeByteArray(data,0,data.size,bounds)
            require(bounds.outWidth in 1..16000&&bounds.outHeight in 1..16000){"Image dimensions are invalid."}
            var sample=1
            while(maxOf(bounds.outWidth,bounds.outHeight)/sample>MAX_EDGE)sample*=2
            val original=BitmapFactory.decodeByteArray(data,0,data.size,BitmapFactory.Options().apply{inSampleSize=sample})?:error("Image could not be read.")
            val rotation=runCatching{
                when(ExifInterface(java.io.ByteArrayInputStream(data)).getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)){
                    ExifInterface.ORIENTATION_ROTATE_90->90
                    ExifInterface.ORIENTATION_ROTATE_180->180
                    ExifInterface.ORIENTATION_ROTATE_270->270
                    else->0
                }
            }.getOrDefault(0)
            val bitmap=if(rotation==0)original else try{
                Bitmap.createBitmap(original,0,0,original.width,original.height,Matrix().apply{postRotate(rotation.toFloat())},true).also{if(it!==original)original.recycle()}
            }catch(e:Exception){original.recycle();throw e}
            appText("Read on this device (Latin)\n\n","OCR setempat (Latin)\n\n")+recognize(context,bitmap).take(12000).ifBlank{appText("No text was found.","Tiada teks dikesan.")}+appText("\n\nCompare this with the picture.","\n\nSemak hasil secara visual.")
        }
    }
    /** Explicit in-memory image OCR (Dive window fallback). Consumes the owned software bitmap; never writes pixels to disk. */
    internal suspend fun readBitmap(context: Context, bitmap: Bitmap): String = try {
        withContext(Dispatchers.IO) {
            require(bitmap.width in 1..MAX_EDGE && bitmap.height in 1..MAX_EDGE && bitmap.config != Bitmap.Config.HARDWARE)
            recognize(context, bitmap).take(12000)
        }
    } finally {
        // If cancellation happened before entering the IO dispatcher, still consume the caller's owned copy.
        if (!bitmap.isRecycled) bitmap.recycle()
    }
    // Tesseract keeps a native engine per instance; one recognition at a time bounds its memory.
    private val engineLock=Mutex()
    private const val LANGUAGES="eng+msa"
    /** Copies the packaged models once, verifying the digest recorded by the build. */
    private fun modelRoot(context:Context):File {
        val root=File(context.noBackupFilesDir,"ocr-v1")
        val dir=File(root,"tessdata")
        check(dir.isDirectory||dir.mkdirs())
        context.assets.open("tessdata/manifest.tsv").bufferedReader().useLines{lines->lines.filter{it.isNotBlank()}.toList()}.forEach{line->
            val (name,size,sha)=line.split('\t')
            val dest=File(dir,name)
            if(dest.length()==size.toLong())return@forEach
            val tmp=File.createTempFile("ocr-",".partial",dir)
            try{
                val digest=MessageDigest.getInstance("SHA-256")
                context.assets.open("tessdata/$name").use{input->tmp.outputStream().use{output->
                    val buffer=ByteArray(65536)
                    while(true){val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n);output.write(buffer,0,n)}
                }}
                check(digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==sha){"OCR model checksum mismatch"}
                Files.move(tmp.toPath(),dest.toPath(),StandardCopyOption.REPLACE_EXISTING)
            }finally{tmp.delete()}
        }
        return root
    }
    /** Consumes [bitmap]. Runs entirely on-device; the engine has no network code. */
    private suspend fun recognize(context:Context,bitmap:Bitmap):String=try{engineLock.withLock{
        val engine=TessBaseAPI()
        try{
            check(engine.init(modelRoot(context).absolutePath,LANGUAGES)){"OCR engine unavailable."}
            engine.pageSegMode=TessBaseAPI.PageSegMode.PSM_AUTO
            engine.setImage(bitmap)
            engine.utF8Text.orEmpty().trim()
        }catch(e:LinkageError){throw IllegalStateException("OCR engine unavailable.",e)}
        finally{engine.recycle()}
    }}finally{bitmap.recycle()}
}
