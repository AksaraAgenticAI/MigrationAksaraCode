package my.aksara.nativeapp.feature.chat

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** User-requested export only. Publish a new MediaStore entry; never overwrite a user file. */
internal object AutonomousDownload {
    fun requested(objective:String):Boolean {
        val q=objective.substringBefore("\n\n[PROJECT_CONTEXT]\n").substringBefore("\n\nUser-provided document data").lowercase()
        return Regex("""\b(?:simpan(?:kan)?|save|export|eksport)\s+(?:(?:fail|hasil|file|output|it)\s+)?(?:ke|dalam|di|to|in|into)\s+(?:folder\s+)?downloads?\b""").containsMatchIn(q)&&
            !Regex("""\b(?:jangan|don't|do not|tanpa|without)\s+(?:simpan(?:kan)?|save|export|eksport)\b""").containsMatchIn(q)
    }

    suspend fun save(context:Context,id:String,file:File):String=withContext(Dispatchers.IO){
        require(UUID.fromString(id).toString()==id)
        val artifact=requireNotNull(AutonomousArtifacts.lookup(context,id))
        require(artifact.file==file)
        val name="Aksara_"+id.take(8)+"_"+file.name
        val resolver=context.contentResolver
        val values=ContentValues().apply{
            put(MediaStore.MediaColumns.DISPLAY_NAME,name)
            put(MediaStore.MediaColumns.MIME_TYPE,artifact.kind.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/")
            put(MediaStore.MediaColumns.IS_PENDING,1)
        }
        val uri=requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)){"Downloads is unavailable."}
        var published=false
        try{
            val expected=file.length()
            var written=0L
            resolver.openOutputStream(uri,"w")?.use{out->
                file.inputStream().buffered().use{input->
                    val buffer=ByteArray(65536)
                    while(true){
                        currentCoroutineContext().ensureActive()
                        val n=input.read(buffer)
                        if(n<0)break
                        out.write(buffer,0,n);written+=n
                    }
                }
            }?:error("Download could not be written.")
            require(written==expected&&expected>0)
            currentCoroutineContext().ensureActive()
            require(resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)==1)
            published=true
            name
        }finally{if(!published)runCatching{resolver.delete(uri,null,null)}}
    }
}
