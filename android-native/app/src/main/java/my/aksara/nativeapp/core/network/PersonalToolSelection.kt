package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/** Provider-native selection in the existing typed native preflight.
 * A result is only a typed suggestion; the native planner retains authority.
 * No tool, URL, shell command or schema supplied by a model is executed.
 */
internal object PersonalToolSelection {
    internal const val MCP_NAME="aksara_mcp_decision"
    // Same existing function wire shapes for typed actions, calculator and MCP.
    // Eligibility still requires the selected model's tool capability.
    private val transports=setOf("openrouter","anthropic","gemini","openai","deepseek","groq","mistral")
    // Conservative, documented chat-completions models; capability metadata may extend Mistral.
    internal fun documentedMcpSupport(provider:String,model:String):Boolean=when(provider){
        "openai"->model in setOf("gpt-4.1","gpt-5")
        "deepseek"->model in setOf("deepseek-flash","deepseek-v4-pro")
        "groq"->model in setOf("llama-3.1-8b-instant","llama-3.30-70b-versatile","qwen/qwen3.8-27b")
        "mistral"->model=="mistral-small-2506"
        else->false
    }
    // Exact documented model IDs, intersected with the user's observed catalogue.
    // Unknown models still chat and use the existing local router. This is not
    // a chat-model allowlist or a claim that live inference has been verified.
    private val documentedClaude=setOf("claude-fable-5-2","claude-opus-5-5","claude-sonnet-5-5","claude-haiku-5-5","claude-sonnet-4-6")
    private val documentedGemini=setOf("gemini-3.6-flash","gemini-3.5-flash-lite")
    fun documentedSupport(provider:String,model:String,methods:Set<String>):Boolean = when(provider){
        "anthropic"->model in documentedClaude
        "gemini"->model in documentedGemini&&"generateContent" in methods
        else->false
    }
    fun calculatorEligible(profile:PersonalProviderVault.Profile,access:PersonalProviderVault.Access)=
        profile.provider in transports&&profile.toolCalling&&access.maxCalls>=1&&
            minOf(access.outputBudget,profile.outputTokens?:access.outputBudget)>=256
    fun applyCalculator(body:JSONObject,provider:String)=applyFunction(body,provider,CalculatorFunctionContract.NAME,
        "Calculate only the exact arithmetic expression requested by the user.",CalculatorFunctionContract.schema(),true)
    internal fun mcpEligible(profile:PersonalProviderVault.Profile,access:PersonalProviderVault.Access):Boolean =
        profile.provider in transports && profile.toolCalling && access.maxCalls >= 2 &&
            minOf(access.outputBudget,profile.outputTokens?:access.outputBudget)>=256

    internal fun applyMcp(body:JSONObject,provider:String,allowTools:Boolean=true){
        val fields=JSONObject()
            .put("decision",JSONObject().put("type","string").put("enum",JSONArray(listOf("call","answer"))))
            .put("index",JSONObject().put("type","integer"))
            .put("arguments_json",JSONObject().put("type","string"))
            .put("answer",JSONObject().put("type","string"))
        val schema=JSONObject().put("type","object").put("properties",fields)
            .put("required",JSONArray(listOf("decision","index","arguments_json","answer"))).put("additionalProperties",false)
        applyFunction(body,provider,MCP_NAME,"Choose exactly one listed tool or answer from verified observations. For call, use its index, JSON object arguments and an empty answer. For answer, use index -1, arguments_json {} and the answer text. This does not execute a tool.",schema,true)
        if(!allowTools)when(provider){
            "gemini"->body.put("toolConfig",JSONObject().put("functionCallingConfig",JSONObject().put("mode","NONE")))
            "anthropic"->body.put("tool_choice",JSONObject().put("type","none"))
            else->body.put("tool_choice","none")
        }
    }

    internal fun parseMcp(data:JSONObject,provider:String):JSONObject?{
        val args=arguments(data,provider,MCP_NAME)?:return null
        if(args.keys().asSequence().toSet()!=setOf("decision","index","arguments_json","answer"))return null
        val index=args.opt("index") as? Number?:return null
        if(!index.toDouble().isFinite()||index.toDouble()!=index.toInt().toDouble())return null
        val raw=args.opt("arguments_json") as? String?:return null
        val answer=args.opt("answer") as? String?:return null
        val parameters=runCatching{JSONObject(raw)}.getOrNull()?:return null
        return when(args.optString("decision")){
            "call"->if(index.toInt()>=0&&answer.isEmpty())JSONObject().put("index",index.toInt()).put("arguments",parameters)else null
            "answer"->if(index.toInt()==-1&&parameters.length()==0&&answer.isNotBlank())JSONObject().put("answer",answer)else null
            else->null
        }
    }

    /**
     * Eligible for provider-native typed actions in the ordinary chat request (no separate selection call).
     * Beyond the observed/documented [PersonalProviderVault.Profile.toolCalling] flag, chat models of providers whose
     * whole chat family takes function tools are tried natively too: a model that rejects the tools is negotiated
     * down to the compatibility frame for that turn and remembered (see ProviderCompatibility), instead of every
     * undocumented model being limited to the frame protocol up front.
     */
    fun actionsEligible(profile:PersonalProviderVault.Profile)=profile.provider in transports&&
        (profile.toolCalling||chatFamilyTakesTools(profile.provider,profile.model))
    private val nonChat=Regex("(?i)(embed|tts|audio|realtime|transcribe|whisper|dall-e|image|moderation|search|instruct|aqa|imagen|veo|lyria|gemma)")
    internal fun chatFamilyTakesTools(provider:String,model:String):Boolean = !nonChat.containsMatchIn(model)&&when(provider){
        "anthropic"->model.startsWith("claude-")
        "gemini"->model.startsWith("gemini-")
        "openai"->model.startsWith("gpt-")||model.startsWith("chatgpt-")||Regex("^o[1-9]").containsMatchIn(model)
        else->false
    }

    /** One real function per offered action with its own schema; the model decides whether to call any. */
    internal fun applyActions(body:JSONObject,provider:String,actions:Collection<String>,assets:List<Pair<String,String>> = emptyList(),connectors:List<Pair<String,String>> = emptyList()){
        require((provider in transports||provider==PublicProviderCatalog.WIRE)&&actions.isNotEmpty())
        val fns=actions.map{a->JSONObject().put("name",NativeActionSchema.functionName(a))
            .put("description",NativeActionSchema.describe(listOf(a))+". Proposes the action; Aksara validates, may ask the owner, and returns the result.")
            .let{fn->fn to NativeActionSchema.functionSchema(a,if(a=="media.generate")assets else emptyList(),connectors)}}
        when(provider){
            "anthropic"->body.put("tools",JSONArray().also{a->fns.forEach{(fn,schema)->a.put(fn.put("input_schema",schema))}})
                .put("tool_choice",JSONObject().put("type","auto"))
            "gemini"->body.put("tools",JSONArray().put(JSONObject().put("functionDeclarations",JSONArray().also{a->fns.forEach{(fn,schema)->a.put(fn.put("parametersJsonSchema",schema))}})))
                .put("toolConfig",JSONObject().put("functionCallingConfig",JSONObject().put("mode","AUTO")))
            else->{
                body.put("tools",JSONArray().also{a->fns.forEach{(fn,schema)->a.put(JSONObject().put("type","function").put("function",fn.put("parameters",schema)))}})
                    .put("tool_choice","auto")
                if(provider=="openrouter")body.put("provider",(body.optJSONObject("provider")?:JSONObject()).put("require_parameters",true))
            }
        }
    }
    /** Ask the provider to answer in text only (last continuation step). */
    internal fun disableTools(body:JSONObject,provider:String){
        when(provider){
            "gemini"->body.put("toolConfig",JSONObject().put("functionCallingConfig",JSONObject().put("mode","NONE")))
            "anthropic"->body.put("tool_choice",JSONObject().put("type","none"))
            else->body.put("tool_choice","none")
        }
    }

    private fun applyFunction(body:JSONObject,provider:String,name:String,description:String,schema:JSONObject,force:Boolean){
        require(provider in transports)
        val fn=JSONObject().put("name",name).put("description",description)
        when(provider){
            "anthropic"->body.put("tools",JSONArray().put(fn.put("input_schema",schema)))
                .put("tool_choice",if(force)JSONObject().put("type","tool").put("name",name) else JSONObject().put("type","auto"))
            "gemini"->body.put("tools",JSONArray().put(JSONObject().put("functionDeclarations",JSONArray().put(fn.put("parametersJsonSchema",schema)))))
                .put("toolConfig",JSONObject().put("functionCallingConfig",if(force)JSONObject().put("mode","ANY").put("allowedFunctionNames",JSONArray().put(name)) else JSONObject().put("mode","AUTO")))
            else->{
                body.put("tools",JSONArray().put(JSONObject().put("type","function").put("function",fn.put("parameters",schema))))
                    .put("tool_choice",if(provider=="mistral")"any" else JSONObject().put("type","function").put("function",JSONObject().put("name",name)))
                if(provider=="openrouter")body.put("provider",JSONObject().put("require_parameters",true))
                if(provider in setOf("openai","groq","mistral"))body.put("parallel_tool_calls",false)
            }
        }
    }
    private fun arguments(data:JSONObject,provider:String,name:String):JSONObject?{
        if(provider !in transports||data.has("error")||data.optString("type")=="error")return null
        val args:JSONObject
        when(provider){
            "anthropic"->{
                if(data.optString("stop_reason")!="tool_use")return null
                val blocks=data.optJSONArray("content")?:return null
                val calls=(0 until blocks.length()).mapNotNull{blocks.optJSONObject(it)?.takeIf{b->b.optString("type")=="tool_use"}}
                val call=calls.singleOrNull()?:return null
                if(call.optString("name")!=name)return null
                args=call.optJSONObject("input")?:return null
            }
            "gemini"->{
                val candidates=data.optJSONArray("candidates")?:return null
                if(candidates.length()!=1)return null
                val candidate=candidates.optJSONObject(0)?:return null
                if(candidate.optString("finishReason")!="STOP")return null
                val parts=candidate.optJSONObject("content")?.optJSONArray("parts")?:return null
                val calls=(0 until parts.length()).mapNotNull{parts.optJSONObject(it)?.optJSONObject("functionCall")}
                val call=calls.singleOrNull()?:return null
                if(call.optString("name")!=name)return null
                args=call.optJSONObject("args")?:return null
            }
            else->{
                val choices=data.optJSONArray("choices")?:return null
                if(choices.length()!=1)return null
                val choice=choices.optJSONObject(0)?:return null
                if(choice.optString("finish_reason")!="tool_calls")return null
                val calls=choice.optJSONObject("message")?.optJSONArray("tool_calls")?:return null
                if(calls.length()!=1)return null
                val call=calls.optJSONObject(0)?:return null
                if(call.optString("type")!="function")return null
                val fn=call.optJSONObject("function")?:return null
                if(fn.optString("name")!=name)return null
                val raw=fn.opt("arguments") as? String ?:return null
                if(raw.length>6000)return null
                args=try{JSONObject(raw)}catch(_:Exception){return null}
            }
        }
        return args.takeIf{it.toString().length<=6000}
    }
    fun calculatorMatched(data:JSONObject,provider:String,expected:String)=
        CalculatorFunctionContract.matches(arguments(data,provider,CalculatorFunctionContract.NAME),expected)
}
