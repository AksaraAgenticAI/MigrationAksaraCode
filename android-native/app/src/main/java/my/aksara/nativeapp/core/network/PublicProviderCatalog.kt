package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * Public endpoints Android talks to itself, without a key of the owner's and without the Native Gateway.
 *
 * Every entry is one logical provider: an alternate address shares its identity, quota and health. Published
 * limits are facts about the endpoint, not preferences; nothing here ranks one provider above another.
 */
internal object PublicProviderCatalog {
    /** How the endpoint identifies a caller. Neither class is an Aksara credential. */
    enum class Access{IP_BASED,ANONYMOUS}
    /** Whether a number is the endpoint's own published allowance, or only the pace this device keeps to. */
    enum class Basis{DOCUMENTED,LOCAL_PACING}
    /** A request allowance. [perModel] limits apply to each model separately. What the endpoint answers always wins. */
    data class Limit(val requests:Int,val windowMs:Long,val perModel:Boolean=false,val basis:Basis=Basis.DOCUMENTED)

    data class Provider(
        val id:String,val name:String,val base:String,val access:Access,
        /** Documented public placeholder, identical for every caller. Not a secret. */
        val publicBearer:String?=null,
        /** Second address of the same service, used only when the first cannot be reached at all. */
        val alternateBase:String?=null,
        /** False when prompts reach volunteers or further operators: such routes get standalone questions only. */
        val conversationContext:Boolean=true,
        val limits:List<Limit> = emptyList(),
        /** Requests per UTC day. */
        val dailyRequests:Int?=null,
        val concurrency:Int=2,
        val maxInputTokens:Int?=null,
        val maxOutputTokens:Int?=null,
        val maxBodyBytes:Int=2_000_000,
        val catalogTtlMs:Long=6L*HOUR,
        /** Usable before the live catalogue has been read. */
        val seeds:List<Model> = emptyList(),
        val headers:Map<String,String> = emptyMap()
    ){
        /** Enough requests for work of many steps or for a check that is not the owner's own question. */
        val sustained:Boolean get()=(dailyRequests?:Int.MAX_VALUE)>=SUSTAINED_PER_DAY&&limits.none{it.perModel}
    }

    /** Provider-reported metadata. Null means unreported, never "no". */
    data class Model(
        val id:String,val contextTokens:Int?=null,val outputTokens:Int?=null,
        val tools:Boolean?=null,val vision:Boolean=false,val reasoning:Boolean?=null,
        /** Waiting work ahead of a new request, where the endpoint reports a queue. */
        val queued:Int?=null,
        /** The endpoint said the model was full when the list was read. That changes within minutes. */
        val busy:Boolean=false
    ){
        fun toJson():JSONObject=JSONObject().put("id",id).also{o->
            contextTokens?.let{o.put("context",it)};outputTokens?.let{o.put("output",it)}
            tools?.let{o.put("tools",it)};if(vision)o.put("vision",true)
            reasoning?.let{o.put("reasoning",it)};queued?.let{o.put("queued",it)};if(busy)o.put("busy",true)
        }
        companion object {
            fun fromJson(o:JSONObject):Model?{
                val id=o.optString("id")
                if(!PersonalProviderCatalog.validModel(id))return null
                return Model(id,positive(o,"context"),positive(o,"output"),flag(o,"tools"),o.optBoolean("vision"),flag(o,"reasoning"),
                    (o.opt("queued") as? Number)?.toInt()?.takeIf{it>=0},o.optBoolean("busy"))
            }
            private fun flag(o:JSONObject,key:String)=o.opt(key) as? Boolean
        }
    }

    /** Wire dialect name understood by the shared OpenAI-compatible codec. */
    const val WIRE="openai_compatible"
    private const val MINUTE=60_000L
    private const val HOUR=60*MINUTE
    private const val SUSTAINED_PER_DAY=500

    val providers:List<Provider> = listOf(
        Provider("apisfreellm","ApisFree LLM","https://api.apisfreellm.com/v1",Access.IP_BASED,
            alternateBase="https://api.freeapillm.com/v1",
            limits=listOf(Limit(1,1_000L)),dailyRequests=10_000,concurrency=2,
            seeds=listOf(Model("free-ai",32_000,16_000))),
        Provider("llmfaucet","Faucet LLM","https://api.llmfaucet.dev/v1",Access.IP_BASED,publicBearer="free",
            // Limits are counted per address for callers without a key, and reset at midnight UTC.
            conversationContext=false,dailyRequests=20,concurrency=1,seeds=listOf(Model("auto"))),
        Provider("kilo","Kilo","https://ai-gateway.kilo.ai/api/v1",Access.IP_BASED,
            // Documented as "per IP address" without a number; the number was given in the endpoint's own repository.
            limits=listOf(Limit(100,HOUR,basis=Basis.LOCAL_PACING)),maxBodyBytes=5_000_000,seeds=listOf(Model("kilo-auto/free"))),
        Provider("ai_horde","Horde","https://oai.aihorde.net/v1",Access.ANONYMOUS,publicBearer="0000000000",
            conversationContext=false,concurrency=1,maxInputTokens=4_096,maxOutputTokens=1_024,catalogTtlMs=10*MINUTE,
            headers=mapOf("X-Title" to "Aksara")),
        Provider("ovhcloud","OVH Cloud","https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",Access.IP_BASED,
            limits=listOf(Limit(2,MINUTE,perModel=true)),
            // The catalogue does not say which models read images. These did, with a synthetic picture.
            seeds=listOf(Model("gpt-oss-20b",tools=true,reasoning=true),Model("qwen3-vl-30b-a3b",vision=true),
                Model("nemotron3-omni-30b",vision=true,reasoning=true),Model("gemma-4-26b-a4b",vision=true))),
        Provider("blockrun","Block Run","https://blockrun.ai/api/v1",Access.IP_BASED,
            // The endpoint publishes no numbers for free models; it answers 429 when a model is busy.
            limits=listOf(Limit(10,MINUTE,basis=Basis.LOCAL_PACING),Limit(100,HOUR,basis=Basis.LOCAL_PACING)),maxOutputTokens=4_096,catalogTtlMs=10*MINUTE)
    )
    val ids:Set<String> = providers.mapTo(LinkedHashSet()){it.id}
    /** The only entry already named in the owner's existing Adaptive approval. */
    val previouslyApproved:Set<String> = setOf("apisfreellm")
    fun provider(id:String):Provider=providers.first{it.id==id}
    /** Prompts of this endpoint reach volunteers or further operators. */
    fun standaloneOnly(id:String)=providers.firstOrNull{it.id==id}?.conversationContext==false
    /** Names under which the endpoint picks a different model each time, so a task could not resume on the same one. */
    fun fixedModel(id:String)=id !in setOf("auto","free-ai","kilo-auto/free","openrouter/free")

    /**
     * Free, text-answering models of a live catalogue. A model whose price is missing where the endpoint also
     * sells models is not assumed to be free: it is left out.
     */
    fun parse(provider:Provider,response:Any?):List<Model>{
        val rows=when(response){
            is JSONArray->response
            is JSONObject->response.optJSONArray("data")?:response.optJSONArray("models")
            else->null
        }?:return emptyList()
        return (0 until minOf(rows.length(),5_000)).asSequence().mapNotNull{rows.optJSONObject(it)}
            .filter{free(provider.id,it)&&answersText(it)}.mapNotNull{model(it)}.distinctBy{it.id}.take(MAX_MODELS).toList()
    }
    private fun free(provider:String,row:JSONObject):Boolean{
        val id=row.optString("id")
        val pricing=row.optJSONObject("pricing")
        val priced=pricing!=null&&pricing.keys().asSequence().any{key->
            pricing.opt(key).let{it as? Number}?.toDouble()?.let{it!=0.0}?:(pricing.opt(key) as? String)?.toDoubleOrNull()?.let{it!=0.0}?:false}
        // OVHcloud publishes the price of its authenticated service; without an account nothing can be billed.
        if(priced&&provider!="ovhcloud"||row.opt("available")==false&&provider!="blockrun")return false
        return when(provider){
            "kilo"->(row.opt("isFree") as? Boolean)?:(id=="kilo-auto/free"||id.endsWith(":free"))
            "blockrun"->row.optString("billing_mode")=="free"
            "ai_horde"->(row.optJSONObject("x_horde")?.optInt("workers")?:0)>0
            else->true
        }
    }
    /** Catalogues also list embeddings, speech, image and safety classifiers, which cannot hold a conversation. */
    private fun answersText(row:JSONObject):Boolean{
        // A catalogue that reports an output allowance of zero describes a model that writes no text.
        if((row.opt("max_completion_tokens") as? Number)?.toInt()==0)return false
        val words=row.optString("id").lowercase(java.util.Locale.ROOT).split(Regex("[^a-z0-9]+"))
        // Volunteers also publish test builds and models with their safety training removed. Nobody chose those here.
        if(words.any{it in setOf("debug","uncensored","abliterated","heretic")})return false
        // Single-purpose models accept a chat request but translate, summarise or only emit function calls.
        if(words.any{it in setOf("translate","translation","summarise","summarize","toolcall")})return false
        val outputs=strings(row.optJSONObject("architecture")?.optJSONArray("output_modalities")?:row.optJSONArray("output_modalities"))
        if(outputs.isNotEmpty())return "text" in outputs
        val capabilities=capabilities(row)
        if(capabilities.any{it in setOf("chat","text","completion","chat_completion","chat_completions","text_generation")})return true
        return words.none{word->nonChat.any{word==it||it.length>4&&word.startsWith(it)}||word.endsWith("guard")||word.contains("guard")&&word.startsWith("qwen")}
    }
    private val nonChat=listOf("embed","embedding","embeddings","bge","rerank","reranker","whisper","tts","asr","stt","diffusion","sdxl","flux","image","imagen","video","audio","guard","moderation","transcribe")

    private fun model(row:JSONObject):Model?{
        val id=row.optString("id")
        if(!PersonalProviderCatalog.validModel(id))return null
        val top=row.optJSONObject("top_provider")
        val parameters=strings(row.optJSONArray("supported_parameters"))
        val capabilities=capabilities(row)
        val inputs=strings(row.optJSONObject("architecture")?.optJSONArray("input_modalities")?:row.optJSONArray("input_modalities"))
        val reported=parameters.isNotEmpty()||capabilities.isNotEmpty()
        val all=parameters+capabilities
        // An explicit null in a capability table means the endpoint does not know.
        fun unknown(key:String)=row.optJSONObject("capabilities")?.let{it.has(key)&&it.isNull(key)}==true
        return Model(id,
            contextTokens=listOf("context_length","context","context_window","max_model_len","max_context_length").firstNotNullOfOrNull{positive(row,it)}?:top?.let{positive(it,"context_length")},
            outputTokens=top?.let{positive(it,"max_completion_tokens")}?:listOf("max_completion_tokens","max_output_tokens","max_output").firstNotNullOfOrNull{positive(row,it)},
            tools=if(reported&&!unknown("tools"))all.any{it in setOf("tools","tool","tool_calling","tool_calls","function_calling","functions","function_call")} else null,
            vision="image" in inputs||capabilities.any{it in setOf("vision","image","image_input")},
            reasoning=if(reported&&!unknown("reasoning"))all.any{it in setOf("reasoning","include_reasoning","thinking","reasoning_effort")} else null,
            queued=(row.optJSONObject("x_horde")?.opt("queued") as? Number)?.toDouble()?.takeIf{it>=0}?.toInt(),
            busy=row.opt("available")==false)
    }
    private fun capabilities(row:JSONObject):Set<String> = when(val value=row.opt("capabilities")){
        is JSONArray->strings(value)
        is JSONObject->value.keys().asSequence().filter{value.optBoolean(it)}.map{it.lowercase(java.util.Locale.ROOT)}.toSet()
        else->emptySet()
    }
    private fun strings(rows:JSONArray?):Set<String> =
        rows?.let{(0 until minOf(it.length(),64)).map{i->it.optString(i).lowercase(java.util.Locale.ROOT)}.toSet()}.orEmpty()
    private fun positive(row:JSONObject,key:String):Int?=(row.opt(key) as? Number)?.toLong()?.takeIf{it in 1..100_000_000}?.toInt()
    const val MAX_MODELS=60
}
