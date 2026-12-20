package my.aksara.nativeapp.core.network

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Negotiated provider features, remembered without a preflight. A request uses a feature optimistically; when
 * the provider rejects the request before inference (HTTP 400) and the same turn succeeds without the feature,
 * that provider/model is remembered as incompatible for a week, on this device. Unrelated 400s never disable a
 * feature because nothing is recorded unless the degraded retry succeeds.
 */
internal object ProviderCompatibility {
    private const val RETRY_AFTER_MS=7L*24*60*60*1000
    private const val PREFS="aksara-provider-capabilities"
    private val unsupported=ConcurrentHashMap<String,Long>()
    @Volatile private var prefs:android.content.SharedPreferences?=null
    fun init(context:Context){
        if(prefs!=null)return
        val p=context.applicationContext.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
        val now=System.currentTimeMillis()
        p.all.forEach{(k,v)->if(v is Long&&v>now)unsupported[k]=v}
        prefs=p
    }
    private fun key(feature:String,provider:String,model:String)=feature+":"+provider+":"+model
    fun available(feature:String,provider:String,model:String,now:Long=System.currentTimeMillis())=
        unsupported[key(feature,provider,model)]?.let{it<=now}?:true
    fun markUnsupported(feature:String,provider:String,model:String,now:Long=System.currentTimeMillis()){
        val until=now+RETRY_AFTER_MS
        unsupported[key(feature,provider,model)]=until
        prefs?.edit()?.putLong(key(feature,provider,model),until)?.apply()
    }
    internal fun resetForTest(){unsupported.clear()}
}

/**
 * Provider-hosted web search on the owner's personal (BYOK) route: the selected provider runs the search with
 * its own engine and grounds its answer, and Android only reads the citations it returns. Nothing is executed
 * locally and no query passes through Aksara.
 *
 * Eligibility is the owner's own settings (Web Search on and Public Research granted for this personal access)
 * plus the provider's documented wire shape. Support is negotiated without a preflight: a request carries the
 * hosted tool optimistically, and a pre-admission rejection (HTTP 400) is retried once without it. Only when
 * that retry succeeds is the provider/model remembered as incompatible, so an unrelated 400 never disables
 * search. The memory expires, so a model that gains support is tried again.
 */
internal object ProviderHostedSearch {
    const val ANTHROPIC_TOOL="web_search_20250305"
    /** Upper bound of searches per Anthropic request; each search is billed to the owner's key. */
    const val ANTHROPIC_MAX_USES=5
    const val FEATURE="hosted_search"

    /** The provider's documented hosted search shape for this model, if any. */
    fun wireSupported(provider:String,model:String):Boolean=when(provider){
        "anthropic","gemini"->true
        // Chat Completions exposes web search only on OpenAI's search models.
        "openai"->model.contains("search")
        else->false
    }
    fun available(provider:String,model:String,now:Long=System.currentTimeMillis()):Boolean =
        wireSupported(provider,model)&&ProviderCompatibility.available(FEATURE,provider,model,now)

    /** Add the hosted tool next to any function tools already on [body]. */
    fun apply(body:JSONObject,provider:String,model:String){
        when(provider){
            "anthropic"->body.put("tools",(body.optJSONArray("tools")?:JSONArray()).put(JSONObject()
                .put("type",ANTHROPIC_TOOL).put("name","web_search").put("max_uses",ANTHROPIC_MAX_USES)))
            "gemini"->body.put("tools",(body.optJSONArray("tools")?:JSONArray()).put(JSONObject().put("google_search",JSONObject())))
            "openai"->{
                // Search models do not take function tools; the hosted option replaces them for this request.
                require(model.contains("search"))
                body.remove("tools");body.remove("tool_choice");body.remove("parallel_tool_calls")
                body.put("web_search_options",JSONObject())
            }
            else->throw IllegalArgumentException("No hosted search for "+provider)
        }
    }
    /** Tool id reported in toolsUsed; drives the evidence label of the cited links. */
    fun toolId(provider:String)=when(provider){
        "gemini"->"google_search"
        "anthropic"->"anthropic_web_search"
        else->"openai_web_search"
    }

    /** Collects https citations from complete responses and stream events of each provider. */
    class Citations {
        private val rows=LinkedHashMap<String,String>()
        val sources:List<Pair<String,String>> get()=rows.entries.map{it.value to it.key}
        val searched:Boolean get()=rows.isNotEmpty()||queries.isNotEmpty()
        val queries=LinkedHashSet<String>()
        fun add(url:String?,title:String?){
            if(url.isNullOrBlank()||rows.size>=40)return
            val ok=runCatching{val u=java.net.URI(url);u.scheme=="https"&&!u.host.isNullOrBlank()&&u.userInfo==null}.getOrDefault(false)
            if(ok)rows.putIfAbsent(url,title?.takeIf{it.isNotBlank()}?.take(180)?:url)
        }
        /** Anthropic `web_search_tool_result` blocks and text `citations`. */
        fun anthropicBlock(block:JSONObject){
            when(block.optString("type")){
                "web_search_tool_result"->block.optJSONArray("content")?.let{c->for(i in 0 until c.length())c.optJSONObject(i)?.let{r->add(r.optString("url"),r.optString("title"))}}
                "server_tool_use"->block.optJSONObject("input")?.optString("query")?.takeIf{it.isNotBlank()}?.let{queries+=it.take(200)}
                "text"->block.optJSONArray("citations")?.let{c->for(i in 0 until c.length())c.optJSONObject(i)?.let{r->add(r.optString("url"),r.optString("title"))}}
            }
        }
        fun anthropicDelta(delta:JSONObject){
            if(delta.optString("type")=="citations_delta")delta.optJSONObject("citation")?.let{add(it.optString("url"),it.optString("title"))}
        }
        /** Gemini `groundingMetadata` of a candidate. */
        fun gemini(candidate:JSONObject?){
            val meta=candidate?.optJSONObject("groundingMetadata")?:return
            meta.optJSONArray("groundingChunks")?.let{c->for(i in 0 until c.length())c.optJSONObject(i)?.optJSONObject("web")?.let{w->add(w.optString("uri"),w.optString("title"))}}
            meta.optJSONArray("webSearchQueries")?.let{q->for(i in 0 until q.length())q.optString(i).takeIf{it.isNotBlank()}?.let{queries+=it.take(200)}}
        }
        /** OpenAI `url_citation` annotations (message or stream delta). */
        fun openAi(annotations:JSONArray?){
            if(annotations==null)return
            for(i in 0 until annotations.length())annotations.optJSONObject(i)?.takeIf{it.optString("type")=="url_citation"}
                ?.let{a->(a.optJSONObject("url_citation")?:a).let{c->add(c.optString("url"),c.optString("title"))}}
        }
        fun response(provider:String,data:JSONObject){
            when(provider){
                "anthropic"->data.optJSONArray("content")?.let{b->for(i in 0 until b.length())b.optJSONObject(i)?.let{anthropicBlock(it)}}
                "gemini"->gemini(data.optJSONArray("candidates")?.optJSONObject(0))
                else->openAi(data.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optJSONArray("annotations"))
            }
        }
        /**
         * Google's grounding terms ask that the search queries behind a grounded answer stay visible to the user;
         * they are listed as Google Search links next to the cited pages.
         */
        fun withQueries(provider:String):List<Pair<String,String>> = sources+if(provider!="gemini")emptyList() else
            queries.take(4).map{("Google Search: "+it) to ("https://www.google.com/search?q="+java.net.URLEncoder.encode(it,"UTF-8"))}
    }
}
