package my.aksara.nativeapp.core.storage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** Read-only, bounded artifact rendering shared by Cortex and Autonomous. */
internal object ArtifactReadPreview {
    private const val MAX_TEXT=256*1024
    private val textExtensions=setOf("py","sh","bash","js","mjs","cjs","ts","kt","java","c","cpp","h","rs","go","html","css","svg","json","csv","txt","md","log","xml","yaml","yml","toml","sql","htm","tsx","jsx","hpp","kts","ipynb","ini","gradle","r","obj","stl")
    fun isText(name:String)=name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in textExtensions
    fun readText(file:File):String=Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS).use{
        val bytes=it.readNBytes(MAX_TEXT+1)
        String(bytes.copyOf(minOf(bytes.size,MAX_TEXT)),Charsets.UTF_8)+(if(bytes.size>MAX_TEXT)"\n[Preview limited to 256 KiB]" else "")
    }
    fun image(file:File):Bitmap?{
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS).use{BitmapFactory.decodeStream(it,null,bounds)}
        if(bounds.outWidth<=0||bounds.outHeight<=0)return null
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600)sample*=2
        return Files.newInputStream(file.toPath(),LinkOption.NOFOLLOW_LINKS).use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}
    }
    fun archive(file:File):String {
        require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS)&&file.length()<=256L*1024*1024)
        return java.util.zip.ZipFile(file).use { z ->
            val rows=z.entries().asSequence().take(501).toList()
            rows.take(500).joinToString("\n"){e->
                val name=e.name.take(512).map{if(Character.isISOControl(it))' ' else it}.joinToString("")
                name+(if(e.isDirectory)"/" else " · "+e.size+" bytes")
            }+(if(rows.size>500)"\n[First 500 entries; no extraction]" else "")
        }
    }
    fun structured(name:String,value:String):String {
        if((name.endsWith(".json",true)||name.endsWith(".ipynb",true))&&value.length<=MAX_TEXT){
            return runCatching{
                val parser=org.json.JSONTokener(value)
                val v=parser.nextValue()
                require(parser.nextClean()==0.toChar())
                when(v){is org.json.JSONObject->v.toString(2);is org.json.JSONArray->v.toString(2);else->value}
            }.getOrDefault(value).take(MAX_TEXT)
        }
        return value
    }
    data class PdfPreview(val bitmap:Bitmap,val count:Int)
    fun pdf(file:File,index:Int):PdfPreview{
        require(Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS))
        val fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
        renderer.use{
            require(index in 0 until it.pageCount)
            it.openPage(index).use{page->
                val scale=minOf(1600f/maxOf(page.width,page.height),2f)
                val bitmap=Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return PdfPreview(bitmap,it.pageCount)
            }
        }
    }
}
