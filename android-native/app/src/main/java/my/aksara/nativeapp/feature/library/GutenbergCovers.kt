package my.aksara.nativeapp.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.network.SharedHttp
import okhttp3.Request

/** Largest power of two that keeps the decoded image at least as large as the space it is drawn in. */
internal fun coverSampleSize(width:Int,height:Int,targetWidth:Int,targetHeight:Int):Int {
    if(width<=0||height<=0||targetWidth<=0||targetHeight<=0)return 1
    var sample=1
    while(width/(sample*2)>=targetWidth&&height/(sample*2)>=targetHeight)sample*=2
    return sample
}

/** Oldest covers first, until the folder is within both limits. */
internal fun coversToEvict(files:List<Triple<String,Long,Long>>,maxFiles:Int,maxBytes:Long):List<String> {
    var count=files.size;var bytes=files.sumOf{it.second}
    return files.sortedBy{it.third}.takeWhile{file->
        (count>maxFiles||bytes>maxBytes).also{if(it){count--;bytes-=file.second}}
    }.map{it.first}
}

/**
 * The cover each ebook is published with, from Project Gutenberg itself. Requests carry the public ebook number only.
 * A cover is fetched when its book is on screen, once, then served from a bounded disk cache; a book without a usable
 * image keeps its generated cover and is not asked for again in this process.
 */
internal object GutenbergCovers {
    private const val MAX_BYTES=2L*1024*1024
    private const val MAX_FILES=96
    private const val MAX_DISK=24L*1024*1024
    private const val RETRY_MS=5L*60_000L
    private val memory=object:LruCache<String,Bitmap>(16*1024*1024){
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    private val refused=ConcurrentHashMap<Int,Long>()
    private val permits=Semaphore(3)
    private val client by lazy{
        SharedHttp.builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS).callTimeout(25,TimeUnit.SECONDS)
            .followRedirects(false).build()
    }
    fun source(id:Int)="https://www.gutenberg.org/cache/epub/$id/pg$id.cover.medium.jpg"
    private fun key(id:Int,width:Int)="$id@$width"
    /** The files stay; only the decoded pictures go. */
    fun forget()=memory.evictAll()
    fun cached(id:Int,width:Int):Bitmap?=memory.get(key(id,width))

    suspend fun load(context:Context,id:Int,width:Int,height:Int):Bitmap? {
        if(id<=0||width<=0||height<=0)return null
        cached(id,width)?.let{return it}
        return withContext(Dispatchers.IO){
            permits.withPermit{
                cached(id,width)?:try{
                    val file=File(File(context.cacheDir,"gutenberg-covers").apply{mkdirs()},"$id.jpg")
                    if(!file.isFile){
                        val last=refused[id]
                        if(last!=null&&System.currentTimeMillis()-last<RETRY_MS)return@withPermit null
                        fetch(id,file)
                    }
                    file.setLastModified(System.currentTimeMillis())
                    val bitmap=decode(file,width,height)
                    if(bitmap==null){file.delete();refused[id]=System.currentTimeMillis()} else memory.put(key(id,width),bitmap)
                    bitmap
                }catch(e:CancellationException){throw e}
                catch(_:Exception){refused[id]=System.currentTimeMillis();null}
            }
        }
    }
    private suspend fun fetch(id:Int,destination:File)=runInterruptible{
        val temporary=File.createTempFile("cover-",".part",destination.parentFile)
        try{
            client.newCall(Request.Builder().url(source(id)).header("Accept","image/jpeg,image/png").build()).execute().use{response->
                val body=response.body
                if(!response.isSuccessful||body==null||body.contentType()?.type!="image")throw IOException("No cover")
                if(body.contentLength()>MAX_BYTES)throw IOException("Cover too large")
                body.byteStream().use{input->temporary.outputStream().use{output->
                    val buffer=ByteArray(8192);var total=0L
                    while(true){
                        val count=input.read(buffer);if(count<0)break
                        total+=count
                        if(total>MAX_BYTES)throw IOException("Cover too large")
                        output.write(buffer,0,count)
                    }
                }}
            }
            if(!temporary.renameTo(destination))throw IOException("Could not keep cover")
            trim(destination.parentFile)
        }finally{temporary.delete()}
    }
    private fun trim(folder:File?){
        val files=folder?.listFiles().orEmpty().filter{it.extension=="jpg"}
        coversToEvict(files.map{Triple(it.name,it.length(),it.lastModified())},MAX_FILES,MAX_DISK).forEach{File(folder,it).delete()}
    }
    private fun decode(file:File,width:Int,height:Int):Bitmap? {
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeFile(file.path,bounds)
        // A tiny file is a placeholder, not a cover.
        if(bounds.outWidth<48||bounds.outHeight<48)return null
        return BitmapFactory.decodeFile(file.path,BitmapFactory.Options().apply{
            inSampleSize=coverSampleSize(bounds.outWidth,bounds.outHeight,width,height)
            inPreferredConfig=Bitmap.Config.RGB_565
        })
    }
}
