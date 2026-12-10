package my.aksara.engine.runtime

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shared content-addressed artifact transfer; engine supplies format-specific validation. */
object PinnedModelStore {
    private val lock=Mutex()
    data class Artifact(val url:String,val revision:String,val extension:String,val sha256:String,val bytes:Long){
        fun valid()=sha256.matches(Regex("[a-f0-9]{64}"))&&bytes in 1..(4L*1024*1024*1024)&&PinnedModelTransport.pinned(url,revision,extension)
    }
    enum class Status { INSTALLED, INVALID, NO_SPACE, INTERRUPTED }
    suspend fun verify(file:File,artifact:Artifact):Boolean=withContext(Dispatchers.IO){
        if(!artifact.valid()||file.canonicalFile!=file.absoluteFile||!file.isFile||file.length()!=artifact.bytes)return@withContext false
        val modified=file.lastModified()
        val hash=MessageDigest.getInstance("SHA-256")
        var total=0L
        file.inputStream().use{input->
            val buffer=ByteArray(128*1024)
            while(true){
                ensureActive()
                val count=input.read(buffer)
                if(count<0)break
                if(count==0||count.toLong()>artifact.bytes-total)return@withContext false
                hash.update(buffer,0,count);total+=count
            }
        }
        total==artifact.bytes&&file.length()==artifact.bytes&&file.lastModified()==modified&&file.canonicalFile==file.absoluteFile&&hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==artifact.sha256
    }
    fun file(root:File,artifact:Artifact):File{
        require(artifact.valid())
        return File(root.canonicalFile,artifact.sha256+artifact.extension)
    }
    suspend fun install(root:File,artifact:Artifact,onProgress:(Long,Long)->Unit={_,_->},
        formatValid:suspend (File)->Boolean={true},
        open:(Long)->PinnedModelTransport.Transfer={offset->PinnedModelTransport.openRange(artifact.url,artifact.revision,artifact.extension,artifact.bytes,offset)}):Status=lock.withLock{
        withContext(Dispatchers.IO){
            if(!artifact.valid())return@withContext Status.INVALID
            val directory=root.canonicalFile
            if(!directory.isDirectory&&!directory.mkdirs())return@withContext Status.INTERRUPTED
            val target=file(directory,artifact)
            val partial=File(directory,".partial-"+target.name)
            fun invalid():Status{partial.delete();return Status.INVALID}
            try{
                if(target.canonicalFile!=target.absoluteFile||partial.canonicalFile!=partial.absoluteFile||
                    partial.exists()&&!partial.isFile)return@withContext Status.INVALID
                if(target.exists()){
                    if(!verify(target,artifact)||!formatValid(target))return@withContext Status.INVALID
                    partial.delete();onProgress(artifact.bytes,artifact.bytes);return@withContext Status.INSTALLED
                }
                var count=partial.length()
                if(count>artifact.bytes)return@withContext invalid()
                if(directory.usableSpace<artifact.bytes-count+128L*1024*1024)return@withContext Status.NO_SPACE
                onProgress(count,artifact.bytes)
                if(count<artifact.bytes){
                    val transfer=open(count)
                    transfer.stream.use{input->
                        require(transfer.offset==0L||transfer.offset==count)
                        if(transfer.offset==0L)count=0L
                        if(directory.usableSpace<artifact.bytes-count+128L*1024*1024)return@withContext Status.NO_SPACE
                        FileOutputStream(partial,transfer.offset>0).use{out->
                            val buffer=ByteArray(128*1024);var reported=count
                            onProgress(count,artifact.bytes)
                            while(true){
                                ensureActive()
                                val n=input.read(buffer)
                                if(n<0)break
                                if(n==0||n.toLong()>artifact.bytes-count)return@withContext invalid()
                                out.write(buffer,0,n);count+=n
                                if(count-reported>=1024*1024||count==artifact.bytes){onProgress(count,artifact.bytes);reported=count}
                            }
                            out.fd.sync()
                        }
                    }
                }
                if(count!=artifact.bytes)return@withContext Status.INTERRUPTED
                if(!verify(partial,artifact)||!formatValid(partial))return@withContext invalid()
                ensureActive()
                if(target.exists())return@withContext invalid()
                Files.move(partial.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE)
                Status.INSTALLED
            }catch(e:CancellationException){partial.delete();throw e}
            catch(_:IOException){try{ensureActive()}catch(e:CancellationException){partial.delete();throw e};Status.INTERRUPTED}
            catch(_:SecurityException){invalid()}
            catch(_:IllegalArgumentException){invalid()}
        }
    }
    suspend fun remove(root:File,artifact:Artifact):Boolean=lock.withLock{
        withContext(Dispatchers.IO){
            if(!artifact.valid())return@withContext false
            val target=file(root,artifact)
            val partial=File(target.parentFile,".partial-"+target.name)
            listOf(target,partial).all{it.canonicalFile==it.absoluteFile&&(!it.exists()||it.isFile&&it.delete())}
        }
    }
}
