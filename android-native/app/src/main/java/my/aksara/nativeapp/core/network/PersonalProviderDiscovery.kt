package my.aksara.nativeapp.core.network

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Metadata only. No generation, key persistence or automatic paid probes. */
internal object PersonalProviderDiscovery {
    private val client=my.aksara.nativeapp.core.network.SharedHttp.builder()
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
    /** Exact model metadata and documented wire capability. No paid probe or user bytes.
     * Explicit negative metadata wins; unknown is not a permission to send.
     * Some APIs list IDs but not modality fields; documented exact models remain usable. */
    suspend fun supportsSelectedInput(provider:String,key:String,model:String,modalities:Set<String>):Boolean{
        val base=request(provider,key)
        var next=base
        val seen=mutableSetOf<String>()
        repeat(10){
            val page=json(next)
            val rows=page.optJSONArray(if(provider=="gemini")"models" else "data")?:return false
            if(rows.length()>10000)return false
            for(i in 0 until rows.length()){
                val row=rows.optJSONObject(i)?:continue
                val id=if(provider=="gemini")row.optString("name").removePrefix("models/") else row.optString("id")
                if(id==model)return supportsModelInput(provider,model,row,modalities)
            }
            val cursor=when(provider){
                "gemini"->page.optString("nextPageToken")
                "anthropic"->if(page.optBoolean("has_more"))page.optString("last_id")else ""
                else->""
            }
            if(cursor.isBlank()||cursor.length>2048||!seen.add(cursor))return false
            next=base.newBuilder().url(base.url.newBuilder().setQueryParameter(if(provider=="gemini")"pageToken" else "after_id",cursor).build()).build()
        }
        return false
    }
    internal fun supportsModelInput(provider:String,model:String,row:JSONObject,modalities:Set<String>):Boolean{
        val wire=PersonalProviderCatalog.provider(provider).input
        if(modalities.isEmpty()||!modalities.all{it=="text"||it in wire.modalities})return false
        val architecture=row.optJSONObject("architecture")
        val inputs=architecture?.optJSONArray("input_modalities")?:row.optJSONArray("input_modalities")?:row.optJSONArray("inputModalities")?:row.optJSONArray("supportedInputTypes")
        val outputs=architecture?.optJSONArray("output_modalities")?:row.optJSONArray("output_modalities")?:row.optJSONArray("outputModalities")
        fun types(array:org.json.JSONArray)= (0 until array.length()).mapNotNull{i->
            (array.optJSONObject(i)?.optString("type")?:array.opt(i) as? String)?.lowercase(java.util.Locale.ROOT)
        }.toSet()
        val caps=row.optJSONObject("capabilities")
        if("image" in modalities&&caps?.opt("vision")==false)return false
        if(outputs!=null&&"text" !in types(outputs))return false
        if(inputs!=null)return types(inputs).containsAll(modalities)
        // Existing supported native contracts and current documented exact model IDs.
        // New model metadata can extend this without changing intent or routing.
        val documented=when(wire.protocol){
            "claude_blocks"->setOf("text","image","file") // all active Claude models support PDFs
            "native_parts"->if(model in setOf("gemini-2.5-flash","gemini-2.5-flash-lite","gemini-2.5-pro","gemini-3.1-flash-lite","gemini-3.5-flash-lite")&&row.optJSONArray("supportedGenerationMethods")?.let{a->(0 until a.length()).any{a.optString(it)=="generateContent"}}==true)setOf("text","image","audio","video","file")else emptySet()
            "openai_chat"->when(model){
                "gpt-audio","gpt-audio-mini","gpt-audio-1.5","gpt-4o-audio-preview","gpt-4o-mini-audio-preview"->setOf("text","audio")
                "gpt-6.3-astra","gpt-4o","gpt-4o-mini","gpt-4.1","gpt-4.1-mini","gpt-4.1-nano","o1","o3","o4-mini"->setOf("text","image","file")
                else->emptySet()
            }
            "mistral_parts"->if(model in setOf("voxtral-small-latest","voxtral-small-2507","voxtral-small-25-07"))setOf("text","audio")else if(model=="mistral-small-latest")setOf("text","image","file")else if(caps?.optBoolean("vision")==true)setOf("text","image")else emptySet()
            "chat_parts"->when(model){
                "deepseek-flash","deepseek-v4-flash-vision-exp","qwen/qwen3.8-27b"->setOf("text","image")
                else->emptySet()
            }
            else->emptySet()
        }
        if("image" in modalities&&caps?.has("vision")==true&&!caps.optBoolean("vision"))return false
        return modalities.all{it in documented}
    }
    /** Exact selected chat model capability; no paid probe, no attachment bytes. */
    suspend fun supportsOpenRouterInput(key:String,model:String,modalities:Set<String>):Boolean{
        val req=request("openrouter",key).newBuilder().url("https://openrouter.ai/api/v1/models?output_modalities=text").build()
        return supportsOpenRouterInput(json(req),model,modalities)
    }
    internal fun supportsOpenRouterInput(catalogue:JSONObject,model:String,modalities:Set<String>):Boolean{
        val rows=catalogue.optJSONArray("data")?:return false
        if(rows.length()>10000||modalities.isEmpty()||!PersonalProviderCatalog.validModel(model))return false
        return (0 until rows.length()).any{i->
            val row=rows.optJSONObject(i)?:return@any false
            if(row.optString("id")!=model)return@any false
            val architecture=row.optJSONObject("architecture")?:return@any false
            val inputs=architecture.optJSONArray("input_modalities")?:return@any false
            val outputs=architecture.optJSONArray("output_modalities")?:return@any false
            val advertised=(0 until inputs.length()).map{inputs.optString(it)}.toSet()
            modalities.all{it in advertised}&&(0 until outputs.length()).any{outputs.optString(it)=="text"}
        }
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
