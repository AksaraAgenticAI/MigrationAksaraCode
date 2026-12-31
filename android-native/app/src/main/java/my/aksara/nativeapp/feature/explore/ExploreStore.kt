package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object ExploreStore {
    /** Only Android document-provider results, never arbitrary filesystem or remote URLs. */
    fun requireDocumentUri(uri:Uri):Uri {
        require(uri.scheme=="content"&&!uri.authority.isNullOrBlank()){"Expected an Android document provider URI"}
        return uri
    }
    private fun file(context:Context,id:String):AtomicFile{
        require(id in setOf("office","learning","world","video","lesson","timeline","events","attempt","video-plan","office-plan","classroom","inquiry","thermal"))
        return AtomicFile(File(context.noBackupFilesDir,"explore-$id.txt"))
    }
    @Synchronized fun save(context:Context,id:String,text:String){
        val f=file(context,id)
        val output=f.startWrite()
        try{output.write(text.toByteArray());f.finishWrite(output)}
        catch(e:Throwable){f.failWrite(output);throw e}
    }
    @Synchronized fun read(context:Context,id:String):String{
        val f=file(context,id)
        return try{f.readFully().toString(Charsets.UTF_8)}catch(_:java.io.FileNotFoundException){""}
    }
    fun bytes(input:InputStream,limit:Int):ByteArray=input.use{
        val output=java.io.ByteArrayOutputStream()
        val buffer=ByteArray(16384)
        while(true){
            val n=it.read(buffer)
            if(n<0)break
            require(n<=limit-output.size())
            output.write(buffer,0,n)
        }
        output.toByteArray()
    }
    fun snapshot(days:Int=1):String{
        val connection=URL("https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/"+WorldSnapshot.feed(days)).openConnection() as HttpsURLConnection
        try{
            connection.instanceFollowRedirects=false
            connection.connectTimeout=10000
            connection.readTimeout=15000
            require(connection.responseCode==200)
            return bytes(connection.inputStream,8_000_000).toString(Charsets.UTF_8)
        }finally{connection.disconnect()}
    }
}
