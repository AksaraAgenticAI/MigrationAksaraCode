package my.aksara.nativeapp.core.linux

import android.os.SystemClock
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class CortexProviderEvidence(val operation:String,val verified:Boolean,val exit:Int,val elapsedMs:Long,val events:Int,val textEvents:Int,val toolResults:Int,val diagnostic:String)
internal data class CortexModelProbe(val http:Int?,val elapsedMs:Long,val status:String,val count:Int=0,val modelObserved:Boolean=false)

/** Explicit catalog observation only; never follows redirects, sends prompts or persists a key. */
internal object CortexProviderCatalog {
    fun check(info:CortexProfileInfo,key:String):CortexModelProbe {
        val start=SystemClock.elapsedRealtime()
        var connection:HttpsURLConnection?=null
        var http:Int?=null
        fun report(status:String,count:Int=0,found:Boolean=false)=CortexModelProbe(http,SystemClock.elapsedRealtime()-start,status,count,found)
        return try{
            val base=when(info.provider){
                "openrouter"->"https://openrouter.ai/api/v1"
                "openai"->"https://api.openai.com/v1"
                "anthropic"->"https://api.anthropic.com/v1"
                else->error("Unsupported provider")
            }
            connection=URL(base+"/models").openConnection() as HttpsURLConnection
            connection.instanceFollowRedirects=false
            connection.connectTimeout=10000;connection.readTimeout=15000
            connection.requestMethod="GET";connection.setRequestProperty("Accept","application/json")
            if(info.provider=="anthropic"){
                connection.setRequestProperty("x-api-key",key);connection.setRequestProperty("anthropic-version","2023-06-01")
            }else connection.setRequestProperty("Authorization","Bearer "+key)
            val code=connection.responseCode
            http=code
            if(code!=200)report(when(code){401,403->"Authentication rejected";429->"Rate limit";402->"Billing required";in 300..399->"Redirect refused";else->"Catalog unavailable"})
            else {
                val limit=2*1024*1024
                val raw=connection.inputStream.use{it.readNBytes(limit+1)}
                require(raw.size<=limit)
                val rows=JSONObject(String(raw,Charsets.UTF_8)).getJSONArray("data")
                val selected=if(info.provider=="openrouter"&&info.model.startsWith("openrouter/"))info.model.removePrefix("openrouter/") else if(info.provider=="anthropic")info.model.removePrefix("anthropic/") else info.model
                val found=(0 until rows.length()).any{rows.optJSONObject(it)?.optString("id")==selected}
                report("Catalog observed · inference not tested",rows.length(),found)
            }
        }catch(_:Exception){report("Catalog unavailable / invalid response")}
        finally{connection?.disconnect()}
    }
}
