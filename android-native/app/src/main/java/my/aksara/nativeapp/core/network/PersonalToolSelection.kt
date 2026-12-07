package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/** Optional provider-native selection in the existing Studio preflight.
 * The result is a typed suggestion, never execution or permission.
 * No tools, URLs, shell commands or arbitrary schemas supplied by the model are executed.
 */
internal object PersonalToolSelection {
    private const val NAME="aksara_select_action"
    fun eligible(profile:PersonalProviderVault.Profile,access:PersonalProviderVault.Access,question:String):Boolean =
        profile.provider=="openrouter"&&profile.toolCalling&&access.maxCalls>=2&&
            access.outputBudget>=256&&(profile.outputTokens?:access.outputBudget)>=256&&
            question.isNotBlank()&&question.length<=1200&&!question.trimStart().startsWith("/")
    fun apply(body:JSONObject){
        val fields=JSONObject()
            .put("action",JSONObject().put("type","string").put("enum",JSONArray(listOf("chat","studio.generate"))))
            .put("prompt",JSONObject().put("type","string").put("maxLength",850))
        val schema=JSONObject().put("type","object").put("properties",fields)
            .put("required",JSONArray(listOf("action","prompt"))).put("additionalProperties",false)
        val fn=JSONObject().put("name",NAME)
            .put("description","Select studio.generate only for an explicit image creation request. Otherwise select chat with an empty prompt. Never execute anything.")
            .put("parameters",schema)
        body.put("tools",JSONArray().put(JSONObject().put("type","function").put("function",fn)))
            .put("tool_choice",JSONObject().put("type","function").put("function",JSONObject().put("name",NAME)))
            .put("provider",JSONObject().put("require_parameters",true))
    }
    fun parse(data:JSONObject):NativeActionDirective?{
        val choices=data.optJSONArray("choices")?:return null
        if(choices.length()!=1)return null
        val choice=choices.optJSONObject(0)?:return null
        if(choice.optString("finish_reason")!="tool_calls")return null
        val message=choice.optJSONObject("message")?:return null
        val calls=message.optJSONArray("tool_calls")?:return null
        if(calls.length()!=1)return null
        val call=calls.optJSONObject(0)?:return null
        if(call.optString("type")!="function")return null
        val fn=call.optJSONObject("function")?:return null
        if(fn.optString("name")!=NAME)return null
        val raw=fn.opt("arguments") as? String ?:return null
        if(raw.length>6000)return null
        val args=try{JSONObject(raw)}catch(_:Exception){return null}
        if(args.keys().asSequence().toSet()!=setOf("action","prompt"))return null
        val action=args.opt("action") as? String ?:return null
        if(action !in setOf("chat","studio.generate"))return null
        val model=data.optString("model").takeIf{PersonalProviderCatalog.validModel(it)}.orEmpty()
        return NativeActionDirective.parse(args.put("provider","byok_openrouter").put("model",model))
    }
}
