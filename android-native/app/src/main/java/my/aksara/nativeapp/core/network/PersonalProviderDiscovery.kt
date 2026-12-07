package my.aksara.nativeapp.core.network

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Metadata only. No generation, key persistence or automatic paid probes. */
internal object PersonalProviderDiscovery {
    private val client=OkHttpClient.Builder()
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS)
        .callTimeout(20,TimeUnit.SECONDS).retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).build()
    internal fun request(providerId:String,key:String):Request{
        require(PersonalProviderCatalog.validKey(key))
        val provider=PersonalProviderCatalog.provider(providerId)
        return Request.Builder().url(provider.modelsUrl).header("Accept","application/json")
            .apply{when(provider.auth){
                "gemini"->header("x-goog-api-key",key)
                "anthropic"->{header("x-api-key",key);header("anthropic-version","2023-06-01")}
                else->header("Authorization","Bearer "+key)
            }}.get().build()
    }
    suspend fun models(provider:String,key:String):List<PersonalProviderCatalog.Model> = suspendCancellableCoroutine{continuation->
        val call=client.newCall(request(provider,key))
        continuation.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){
                if(continuation.isActive)continuation.resumeWith(Result.failure(IOException("Provider connection failed")))
            }
            override fun onResponse(call:Call,response:Response){
                val result=runCatching{
                    response.use{r->
                        if(!r.isSuccessful)throw IOException(when(r.code){
                            401,403->"Authentication rejected"
                            402->"Billing required"
                            429->"Rate limit"
                            in 300..399->"Redirect refused"
                            else->"Catalogue unavailable"
                        })
                        val body=r.body?:throw IOException("Catalogue unavailable")
                        val source=body.source()
                        val limit=4L*1024*1024
                        if(source.request(limit+1))throw IOException("Catalogue exceeds response limit")
                        PersonalProviderCatalog.parse(provider,JSONObject(source.readUtf8()))
                    }
                }
                // Never expose a raw upstream body, URL, key, JSON parse error or exception cause.
                val safe=result.fold({Result.success(it)},{Result.failure(IOException(if(it is IOException&&it.message in setOf("Authentication rejected","Billing required","Rate limit","Redirect refused","Catalogue unavailable","Catalogue exceeds response limit"))it.message else "Invalid or unavailable catalogue"))})
                if(continuation.isActive)continuation.resumeWith(safe)
            }
        })
    }
}
