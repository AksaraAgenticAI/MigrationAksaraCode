package my.aksara.nativeapp.feature.explore

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.InputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object ExploreStore {
    private fun file(context:Context,id:String):AtomicFile{
        require(id in setOf("office","learning","world","video"))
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
        return if(f.exists())f.readFully().toString(Charsets.UTF_8) else ""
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
    fun snapshot():List<ExploreEngines.Event>{
        val connection=URL("https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/all_day.geojson").openConnection() as HttpsURLConnection
        try{
            connection.instanceFollowRedirects=false
            connection.connectTimeout=10000
            connection.readTimeout=15000
            require(connection.responseCode==200)
            return ExploreEngines.earthquakes(bytes(connection.inputStream,8_000_000).toString(Charsets.UTF_8))
        }finally{connection.disconnect()}
    }
}
