package my.aksara.engine.runtime

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.Locale

/** Shared immutable Hugging Face artifact transport. Format admission remains with each engine. */
object PinnedModelTransport {
    data class Transfer(val stream:InputStream,val offset:Long)
    fun pinned(url:String,revision:String,extension:String):Boolean=runCatching{
        val uri=URI(url)
        val parts=uri.path.split('/').filter{it.isNotEmpty()}
        revision.matches(Regex("[a-fA-F0-9]{40,64}"))&&extension in setOf(".gguf",".bin",".onnx",".json",".txt")&&
            uri.scheme=="https"&&uri.host=="huggingface.co"&&uri.userInfo==null&&uri.port in listOf(-1,443)&&
            uri.query==null&&uri.fragment==null&&uri.normalize()==uri&&parts.size>=5&&
            parts[2]=="resolve"&&parts[3].equals(revision,true)&&parts.last().endsWith(extension,true)
    }.getOrDefault(false)
    fun allowedRedirect(uri:URI):Boolean{
        val host=uri.host?.lowercase(Locale.ROOT)?:return false
        return uri.scheme=="https"&&uri.userInfo==null&&uri.fragment==null&&uri.port in listOf(-1,443)&&
            (host=="huggingface.co"||host.endsWith(".huggingface.co")||host=="hf.co"||host.endsWith(".hf.co"))
    }
    fun acceptedOffset(code:Int,requested:Long,total:Long,range:String?,length:Long):Long{
        if(code==200&&range==null&&(length<0||length==total))return 0L
        if(code==206&&requested in 1 until total&&range=="bytes $requested-${total-1}/$total"&&(length<0||length==total-requested))return requested
        throw IOException("Invalid model response range or length")
    }
    fun openRange(url:String,revision:String,extension:String,total:Long,offset:Long):Transfer{
        require(total in 1..(4L*1024*1024*1024)&&offset in 0 until total&&pinned(url,revision,extension))
        var uri=URI(url)
        repeat(6){hop->
            if(!allowedRedirect(uri))throw IOException("Unapproved model redirect")
            val connection=uri.toURL().openConnection() as HttpURLConnection
            try{
                connection.instanceFollowRedirects=false
                connection.connectTimeout=20_000;connection.readTimeout=20_000;connection.useCaches=false
                connection.requestMethod="GET";connection.setRequestProperty("Accept-Encoding","identity")
                if(offset>0)connection.setRequestProperty("Range","bytes=$offset-")
                val code=connection.responseCode
                if(code in setOf(301,302,303,307,308)){
                    if(hop==5)throw IOException("Too many model redirects")
                    uri=uri.resolve(connection.getHeaderField("Location")?:throw IOException("Missing model redirect"))
                    connection.disconnect()
                }else{
                    val start=acceptedOffset(code,offset,total,connection.getHeaderField("Content-Range"),connection.contentLengthLong)
                    val encoding=connection.getHeaderField("Content-Encoding")
                    if(encoding!=null&&!encoding.equals("identity",true))throw IOException("Unexpected model encoding")
                    return Transfer(object:FilterInputStream(connection.inputStream){
                        override fun close(){try{super.close()}finally{connection.disconnect()}}
                    },start)
                }
            }catch(e:Exception){connection.disconnect();throw IOException("Model download failed",e)}
        }
        throw IOException("Too many model redirects")
    }
}
