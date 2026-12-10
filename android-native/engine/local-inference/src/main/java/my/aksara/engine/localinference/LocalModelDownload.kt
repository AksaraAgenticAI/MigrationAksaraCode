package my.aksara.engine.localinference

import java.io.InputStream
import java.io.IOException
import java.net.URI
import my.aksara.engine.runtime.PinnedModelTransport

/** GGUF-specific adapter over shared immutable transport. */
internal object LocalModelDownload {
    fun isPinnedSource(manifest:LocalModelManifest)=PinnedModelTransport.pinned(manifest.sourceUrl,manifest.immutableRevision,".gguf")
    internal fun allowedRedirect(uri:URI)=PinnedModelTransport.allowedRedirect(uri)
    internal data class Transfer(val stream:InputStream,val offset:Long)
    internal fun acceptedOffset(code:Int,requested:Long,total:Long,range:String?,length:Long)=
        PinnedModelTransport.acceptedOffset(code,requested,total,range,length)
    fun open(manifest:LocalModelManifest):InputStream=openRange(manifest,0L).stream
    fun openRange(manifest:LocalModelManifest,offset:Long):Transfer{
        if(!manifest.valid()||!isPinnedSource(manifest))throw IOException("Invalid model source")
        val transfer=PinnedModelTransport.openRange(manifest.sourceUrl,manifest.immutableRevision,".gguf",manifest.bytes,offset)
        return Transfer(transfer.stream,transfer.offset)
    }
}
