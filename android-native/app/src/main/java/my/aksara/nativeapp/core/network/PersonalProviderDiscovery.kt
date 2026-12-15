package my.aksara.nativeapp.core.network

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    suspend fun models(provider:String,key:String,preserveMediaVariants:Boolean=false):List<PersonalProviderCatalog.Model>{
        val catalogue=request(provider,key)
        // OpenRouter's public model catalogue alone does not prove the key is valid.
        if(provider=="openrouter"){
            val info=json(catalogue.newBuilder().url("https://openrouter.ai/api/v1/key").build())
                .optJSONObject("data")?:throw IOException("Key verification unavailable")
            if(info.optBoolean("is_management_key")||info.optBoolean("is_provisioning_key"))
                throw IOException("Use an inference API key")
        }
        val rows=mutableListOf<PersonalProviderCatalog.Model>()
        var next=catalogue
        val seen=mutableSetOf<String>()
        repeat(10){
            val response=json(next)
            rows+=PersonalProviderCatalog.parse(provider,response)
            require(rows.size<=10000)
            val token=when(provider){
                "gemini"->response.optString("nextPageToken")
                "anthropic"->if(response.optBoolean("has_more"))response.optString("last_id") else ""
                else->""
            }
            if(token.isBlank()){
                val chat=rows.distinctBy{it.id}.sortedBy{it.id}
                if(provider!="openrouter")return chat
                // Metadata-only discovery. A failed optional media catalogue
                // must not invalidate an otherwise working text connection.
                val images=try{PersonalProviderCatalog.openRouterImages(json(catalogue.newBuilder()
                    .url("https://openrouter.ai/api/v1/images/models").build()))}
                catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
                val videos=try{PersonalProviderCatalog.openRouterVideos(json(catalogue.newBuilder()
                    .url("https://openrouter.ai/api/v1/videos/models").build()))}
                catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
                val speech=try{PersonalProviderCatalog.openRouterSpeech(json(catalogue.newBuilder()
                    .url("https://openrouter.ai/api/v1/audio/speech/models").build()))}
                catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
                val transcription=try{PersonalProviderCatalog.openRouterTranscriptions(json(catalogue.newBuilder()
                    .url("https://openrouter.ai/api/v1/audio/transcriptions/models").build()))}
                catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
                // The unfiltered /models catalogue defaults to text output.
                val music=try{PersonalProviderCatalog.parse("openrouter",json(catalogue.newBuilder()
                    .url("https://openrouter.ai/api/v1/models?output_modalities=audio").build()))
                    .filter{it.mediaAdapter=="openrouter_music"&&"audio" in it.outputModalities}}
                catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){emptyList()}
                if(preserveMediaVariants)return (music+images+videos+speech+transcription+chat).distinctBy{it.id to it.mediaAdapter}
                return PersonalProviderCatalog.mergeImageCatalogue(PersonalProviderCatalog.mergeImageCatalogue(
                    PersonalProviderCatalog.mergeImageCatalogue(PersonalProviderCatalog.mergeImageCatalogue(chat,images),videos),speech),transcription).let{PersonalProviderCatalog.mergeImageCatalogue(it,music)}
            }
            require(token.length<=2048&&seen.add(token))
            next=catalogue.newBuilder().url(catalogue.url.newBuilder()
                .setQueryParameter(if(provider=="gemini")"pageToken" else "after_id",token).build()).build()
        }
        throw IOException("Catalogue pagination exceeds safe limit")
    }
    /** Optional, read-only quotes for the actual compatible image candidates.
     * Metadata timeout leaves unquoted candidates available; never runs a paid probe. */
    suspend fun quoteImageCandidates(models:List<PersonalProviderCatalog.Model>,key:String,question:String,
        referenceImage:Boolean,referenceAudio:Boolean):List<PersonalProviderCatalog.Model>{
        val candidates=models.filter{it.mediaAdapter=="openrouter_image"&&
            PersonalMediaRequest.selectDiscoveredProfile("openrouter",listOf(it),question,referenceImage,referenceAudio)!=null}
        if(candidates.size<2)return models
        val quotes=java.util.concurrent.ConcurrentHashMap<String,Double>()
        val permits=Semaphore(6)
        val origin=request("openrouter",key)
        withTimeoutOrNull(8000L){
            coroutineScope{
                candidates.map{model->async{
                    permits.withPermit{
                        val segments=model.id.split('/')
                        if(segments.size==2){
                            val url=origin.url.newBuilder().encodedPath("/api/v1/images/models")
                                .addPathSegment(segments[0]).addPathSegment(segments[1]).addPathSegment("endpoints").build()
                            try{
                                val price=PersonalProviderCatalog.flatImagePrice(json(origin.newBuilder().url(url).build()))
                                if(price!=null)quotes[model.id]=price
                            }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){}
                        }
                    }
                }}.awaitAll()
            }
        }
        return models.map{if(it.mediaAdapter=="openrouter_image")it.copy(flatImagePriceUsd=quotes[it.id]) else it}
    }
    private suspend fun json(request:Request):JSONObject = suspendCancellableCoroutine{continuation->
        val call=client.newCall(request)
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
                        JSONObject(source.readUtf8())
                    }
                }
                // Never expose a raw upstream body, URL, key, JSON parse error or exception cause.
                val safe=result.fold({Result.success(it)},{Result.failure(IOException(if(it is IOException&&it.message in setOf("Authentication rejected","Billing required","Rate limit","Redirect refused","Catalogue unavailable","Catalogue exceeds response limit"))it.message else "Invalid or unavailable catalogue"))})
                if(continuation.isActive)continuation.resumeWith(safe)
            }
        })
    }
}
