package my.aksara.nativeapp.core.network

import org.json.JSONObject
import org.json.JSONArray

/** Fixed provider origins. A discovered model is metadata, never permission to spend. */
internal object PersonalProviderCatalog {
    data class Provider(val id:String,val name:String,val modelsUrl:String,val auth:String)
    data class Model(val id:String,val contextTokens:Int?,val outputTokens:Int?,val methods:Set<String>)
    val providers=listOf(
        Provider("openai","OpenAI","https://api.openai.com/v1/models","bearer"),
        Provider("anthropic","Anthropic Claude","https://api.anthropic.com/v1/models","anthropic"),
        Provider("gemini","Google Gemini","https://generativelanguage.googleapis.com/v1beta/models","gemini"),
        Provider("deepseek","DeepSeek","https://api.deepseek.com/models","bearer"),
        Provider("openrouter","OpenRouter","https://openrouter.ai/api/v1/models","bearer"),
        Provider("groq","Groq","https://api.groq.com/openai/v1/models","bearer"),
        Provider("mistral","Mistral AI","https://api.mistral.ai/v1/models","bearer")
    )
    fun provider(id:String)=providers.firstOrNull{it.id==id}?:error("Provider not supported")
    fun validKey(value:String)=value.length in 8..4096&&value.all{it.code in 33..126}
    fun validModel(value:String)=value.matches(Regex("[A-Za-z0-9._:/@+\\-]{1,200}"))
    private fun positive(row:JSONObject,vararg names:String):Int? =
        names.firstNotNullOfOrNull{n->row.optLong(n,0).takeIf{it in 1..Int.MAX_VALUE.toLong()}?.toInt()}
    fun parse(providerId:String,response:JSONObject):List<Model>{
        provider(providerId)
        val rows=response.optJSONArray(if(providerId=="gemini")"models" else "data")
            ?:error("Invalid model catalogue")
        require(rows.length()<=10000)
        return (0 until rows.length()).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val id=if(providerId=="gemini")row.optString("name").removePrefix("models/") else row.optString("id")
            if(!validModel(id))return@mapNotNull null
            val methods=row.optJSONArray("supportedGenerationMethods")?:JSONArray()
            val supported=(0 until minOf(methods.length(),32)).map{methods.optString(it)}.filter{it.isNotBlank()}.toSet()
            Model(id,positive(row,"inputTokenLimit","context_length","context_window","max_context_length"),
                positive(row,"outputTokenLimit","max_output_tokens","max_completion_tokens","max_completion_length"),supported)
        }.distinctBy{it.id}.sortedBy{it.id}
    }
}
