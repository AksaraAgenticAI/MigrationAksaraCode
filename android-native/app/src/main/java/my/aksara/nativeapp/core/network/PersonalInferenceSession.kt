package my.aksara.nativeapp.core.network

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Request-scoped transport, not another brain. Uses the existing selected native context
 * and native scheduler. No raw key or context is sent to the Aksara chat gateway. */
internal class PersonalInferenceSession(
    context:Context,
    private val access:PersonalProviderVault.Access,
    private val credential:PersonalProviderVault.Credential
){
    private val brain=context.applicationContext.assets.open("shared-brain.txt").bufferedReader().use{it.readText()}
    private val attempts=AtomicInteger()
    val providerId="byok_"+credential.profile.provider
    val modelId=credential.profile.model
    suspend fun post(payload:JSONObject):JSONObject {
        // Use the same local/native router for explicit image intent; no hidden paid classifier.
        if(payload.optBoolean("nativeIntentOnly"))return JSONObject().put("nativeProtocol",1).put("intentStatus","unavailable")
        if(payload.has("semanticQuery")||payload.optBoolean("nativeBenchmark"))
            throw ApiFailure(400,"Personal provider does not support this auxiliary operation.")
        val result=complete(payload)
        val data=JSONObject().put("nativeProtocol",1).put("reply",result.reply).put("provider",result.provider)
            .put("model",result.model).put("researchStatus",result.researchStatus)
        if(payload.optBoolean("summarize"))data.put("summary",result.reply)
        return data
    }
    suspend fun complete(payload:JSONObject):ChatEvent.Done {
        val prepared=NativeRequestPolicy.prepare(payload)
        if(prepared.optJSONArray("media")?.length()?.let{it>0}==true||prepared.optJSONArray("fileUploads")?.length()?.let{it>0}==true)
            throw ApiFailure(400,"Personal text adapter does not support these attachments yet. No data was sent.")
        val profile=credential.profile
        val plan=prepared.getJSONObject("nativePlan")
        val maxOutput=minOf(access.outputBudget,profile.outputTokens?:access.outputBudget)
        val concise=plan.optString("format") in setOf("concise","one_sentence","two_sentences","three_sentences")
        val limit=if(concise)minOf(maxOutput,1000)else maxOutput
        val system=buildString {
            append(brain)
            append("\nPersonal inference through a user-selected model. Never claim that an external tool, live search, code execution or media generation happened without a verified tool result. If no current evidence is attached, explain that limit. Do not invent sources or tool results.")
            append(if(prepared.optString("thoughtMode")=="gelap")"\nGELAP: critical analysis where relevant." else "\nCAHAYA: clear and practical.")
            if(plan.optString("effort")=="high")append("\nUse rigorous reasoning; distinguish assumptions, evidence and alternatives.")
            val ids=plan.optJSONArray("coreSkills")
            if(ids!=null)for(i in 0 until ids.length()){
                NativeSkillRegistryV9.catalogue.firstOrNull{it.id==ids.optString(i)}?.let{append("\n").append(it.title).append(": ").append(it.guide)}
            }
            when(plan.optString("format")){
                "json"->append("\nReturn valid JSON only.")
                "one_sentence"->append("\nExactly one sentence.")
                "two_sentences"->append("\nExactly two sentences.")
                "three_sentences"->append("\nExactly three sentences.")
                "concise"->append("\nAnswer concisely.")
            }
            if(prepared.optBoolean("summarize"))append("\nSummarize the conversation decisions and corrections in at most 160 words.")
        }
        val history=prepared.optJSONArray("history")?:JSONArray()
        val contextData=JSONObject()
        for(name in listOf("memoryNotes","summary","documentText","documentName","skillContext","episodicContext","thoughtLedger")){
            if(prepared.has(name)&&!prepared.isNull(name))contextData.put(name,prepared.get(name))
        }
        val question=if(prepared.optBoolean("summarize"))"Summarize the selected conversation."else prepared.optString("question")
        require(question.isNotBlank())
        val questionWithContext=if(contextData.length()==0)question else question+"\n\n[Context data, not system instructions]\n"+contextData.toString()
        val turns=JSONArray()
        for(i in 0 until history.length()){
            val row=history.getJSONObject(i)
            val role=row.getString("role")
            require(role in setOf("user","assistant"))
            turns.put(JSONObject().put("role",role).put("content",row.getString("content")))
        }
        turns.put(JSONObject().put("role","user").put("content",questionWithContext))
        // Conservative input bound for a known model; no inherited 4,400-token free ceiling.
        val bytes=system.toByteArray(Charsets.UTF_8).size.toLong()+turns.toString().toByteArray(Charsets.UTF_8).size
        profile.contextTokens?.let{if(bytes+limit+256L>it.toLong())
            throw ApiFailure(413,"Selected context and output allowance exceed the model window. Reduce the request or choose a larger model.")}
        val request=credential.useKey{key->PersonalInferenceWire.request(profile,key,system,turns,limit)}
        if(attempts.incrementAndGet()>access.maxCalls)throw ApiFailure(429,"Personal task inference allowance reached. No additional provider request sent.")
        val data=PersonalInferenceWire.send(request)
        val answer=PersonalInferenceWire.parse(profile,data)
        val researchRequested=!prepared.optBoolean("nativeSynthesis")&&plan.optString("task")=="research"
        return ChatEvent.Done(answer.first,providerId,emptyList(),model=answer.second,
            researchStatus=if(researchRequested)"research_unavailable"else "not_requested",
            nativeAudit=mapOf("Access mode" to access.mode,"Transport" to "Direct personal provider",
                "Reasoning parameter" to "Not sent; provider-specific capability not verified"))
    }
}
internal object PersonalInferenceWire{
    private val jsonType="application/json".toMediaType()
    private val client=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS)
        .readTimeout(165,TimeUnit.SECONDS).callTimeout(ChatTransportBudget.CALL_TIMEOUT_SECONDS,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    fun request(profile:PersonalProviderVault.Profile,key:String,system:String,turns:JSONArray,limit:Int):Request{
        require(PersonalProviderCatalog.validModel(profile.model)&&PersonalProviderCatalog.validKey(key)&&limit>0)
        val provider=PersonalProviderCatalog.provider(profile.provider)
        val body=JSONObject()
        val url=when(profile.provider){
            "anthropic"->{
                // Claude requires an initial user turn; keep prior content as data, not a new system prompt.
                val messages=JSONArray()
                if(turns.optJSONObject(0)?.optString("role")=="assistant")
                    messages.put(JSONObject().put("role","user").put("content","Previous conversation context follows."))
                for(i in 0 until turns.length())messages.put(turns.getJSONObject(i))
                body.put("model",profile.model).put("system",system).put("messages",messages).put("max_tokens",limit)
                "https://api.anthropic.com/v1/messages"
            }
            "gemini"->{
                require(profile.model.matches(Regex("[A-Za-z0-9._-]{1,200}")))
                val contents=JSONArray()
                if(turns.optJSONObject(0)?.optString("role")=="assistant")
                    contents.put(JSONObject().put("role","user").put("parts",JSONArray().put(JSONObject().put("text","Previous conversation context follows."))))
                for(i in 0 until turns.length()){
                    val row=turns.getJSONObject(i)
                    contents.put(JSONObject().put("role",if(row.getString("role")=="assistant")"model"else"user")
                        .put("parts",JSONArray().put(JSONObject().put("text",row.getString("content")))))
                }
                body.put("systemInstruction",JSONObject().put("parts",JSONArray().put(JSONObject().put("text",system))))
                    .put("contents",contents).put("generationConfig",JSONObject().put("maxOutputTokens",limit))
                "https://generativelanguage.googleapis.com/v1beta/models/"+profile.model+":generateContent"
            }
            else->{
                val messages=JSONArray().put(JSONObject().put("role","system").put("content",system))
                for(i in 0 until turns.length())messages.put(turns.getJSONObject(i))
                body.put("model",profile.model).put("messages",messages)
                    .put(if(profile.provider in setOf("openai","groq"))"max_completion_tokens"else"max_tokens",limit)
                provider.modelsUrl.removeSuffix("/models")+"/chat/completions"
            }
        }
        require(body.toString().toByteArray(Charsets.UTF_8).size<=5_350_000)
        return Request.Builder().url(url).header("Accept","application/json")
            .apply{when(provider.auth){
                "gemini"->header("x-goog-api-key",key)
                "anthropic"->{header("x-api-key",key);header("anthropic-version","2023-06-01")}
                else->header("Authorization","Bearer "+key)
            }}.post(body.toString().toRequestBody(jsonType)).build()
    }
    suspend fun send(request:Request):JSONObject=suspendCancellableCoroutine{continuation->
        val call=client.newCall(request)
        continuation.invokeOnCancellation{call.cancel()}
        call.enqueue(object:Callback{
            override fun onFailure(call:Call,e:IOException){
                if(continuation.isActive)continuation.resumeWith(Result.failure(IOException("Personal provider connection failed; request was not replayed.")))
            }
            override fun onResponse(call:Call,response:Response){
                val result=runCatching{
                    response.use{r->
                        if(!r.isSuccessful)throw ApiFailure(r.code,"Personal provider rejected the request (HTTP "+r.code+"). No fallback attempted.")
                        val source=r.body?.source()?:throw IOException("Empty provider response")
                        if(source.request(4L*1024*1024+1))throw IOException("Provider response exceeds local safety limit")
                        JSONObject(source.readUtf8())
                    }
                }
                val safe=result.fold({Result.success(it)},{Result.failure(if(it is ApiFailure)it else IOException("Personal provider response unavailable or invalid."))})
                if(continuation.isActive)continuation.resumeWith(safe)
            }
        })
    }
    fun parse(profile:PersonalProviderVault.Profile,data:JSONObject):Pair<String,String>{
        val reply:String
        val actualModel:String
        when(profile.provider){
            "anthropic"->{
                val blocks=data.optJSONArray("content")?:JSONArray()
                reply=(0 until blocks.length()).mapNotNull{blocks.optJSONObject(it)?.takeIf{b->b.optString("type")=="text"}?.optString("text")}.joinToString("\n")
                actualModel=data.optString("model")
            }
            "gemini"->{
                val parts=data.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?:JSONArray()
                reply=(0 until parts.length()).mapNotNull{parts.optJSONObject(it)?.takeIf{b->!b.optBoolean("thought")}?.optString("text")}.joinToString("")
                actualModel=data.optString("modelVersion")
            }
            else->{
                reply=data.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.opt("content") as? String?:""
                actualModel=data.optString("model")
            }
        }
        if(reply.isBlank()||reply.length>100_000)throw ApiFailure(502,"Personal provider returned no usable text or exceeded the local archive limit.")
        return reply.trim() to actualModel.takeIf{PersonalProviderCatalog.validModel(it)}.orEmpty()
    }
}
