package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * In-memory, request-owned native function transcript, for the same provider/model only.
 * Native response blocks are replayed unchanged to preserve opaque thinking signatures.
 * Only a validated selection and the actual, separately approved tool result may advance it.
 */
/** Request serialization ceilings, not model token limits. The gateway's
 * existing protocol remains separate from direct provider inference. */
internal object McpRequestBudget {
    const val GATEWAY_CHARS=32_000
    const val DIRECT_CHARS=128_000
    const val REPLAY_CHARS=240_000
    fun questionChars(direct:Boolean)=if(direct)DIRECT_CHARS else GATEWAY_CHARS
    fun catalogueChars(direct:Boolean,contextChars:Int,requestChars:Int):Int =
        minOf(18_000,(questionChars(direct)-3_000-contextChars-requestChars-10_000).coerceAtLeast(0))
    fun observationChars(direct:Boolean,contextChars:Int,catalogueChars:Int,requestChars:Int):Int =
        (questionChars(direct)-3_000-contextChars-catalogueChars-requestChars).coerceIn(0,if(direct)24_000 else 10_000)
}

internal class PersonalMcpReplay(private val provider:String,question:String){
    private val history=JSONArray()
    private var pending:String?=null
    private val ids=mutableSetOf<String>()
    init{
        require(provider in setOf("gemini","anthropic","openrouter","openai","deepseek","groq","mistral"))
        require(question.isNotBlank()&&question.length<=McpRequestBudget.DIRECT_CHARS)
        if(provider=="gemini")history.put(JSONObject().put("role","user")
            .put("parts",JSONArray().put(JSONObject().put("text",question))))
        else history.put(JSONObject().put("role","user").put("content",question))
    }

    fun requestHistory():JSONArray{
        check(pending==null){"MCP result missing for the pending provider call."}
        require(history.toString().length<=McpRequestBudget.REPLAY_CHARS){"MCP replay context limit reached."}
        return JSONArray(history.toString())
    }

    fun accept(response:JSONObject){
        check(pending==null)
        require(PersonalToolSelection.parseMcp(response,provider)?.has("index")==true)
        val (message,id)=when(provider){
            "gemini"->{
                val content=response.getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                require(content.optString("role")=="model")
                val parts=content.getJSONArray("parts")
                val call=(0 until parts.length()).mapNotNull{parts.getJSONObject(it).optJSONObject("functionCall")}.single()
                content to call.optString("id").ifBlank{"gemini-sequential-"+history.length()}
            }
            "anthropic"->{
                val blocks=response.getJSONArray("content")
                val call=(0 until blocks.length()).map{blocks.getJSONObject(it)}.single{it.optString("type")=="tool_use"}
                JSONObject().put("role","assistant").put("content",blocks) to call.getString("id")
            }
            else->{
                val message=response.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                require(message.optString("role")=="assistant")
                val calls=message.getJSONArray("tool_calls")
                // OpenRouter and DeepSeek need their original provider reasoning fields on replay.
                // Other compatible transports receive the documented assistant message fields only.
                val replay=if(provider in setOf("openrouter","deepseek"))message else JSONObject()
                    .put("role","assistant").put("content",message.opt("content")?:JSONObject.NULL).put("tool_calls",calls)
                replay to calls.getJSONObject(0).getString("id")
            }
        }
        require(id.isNotBlank()&&id.length<=256&&id.none{it.isWhitespace()||it.isISOControl()}&&ids.add(id))
        require(message.toString().length<=64000)
        history.put(JSONObject(message.toString()))
        pending=id
    }

    fun resolve(observation:JSONObject){
        val id=requireNotNull(pending){"No pending provider tool call."}
        require(observation.keys().asSequence().toSet().containsAll(setOf("server","tool","data")))
        val raw=observation.toString()
        require(raw.length<=12000)
        val result=when(provider){
            "gemini"->{
                val previous=history.getJSONObject(history.length()-1).getJSONArray("parts")
                val fc=(0 until previous.length()).mapNotNull{previous.getJSONObject(it).optJSONObject("functionCall")}.single()
                val fr=JSONObject().put("name",PersonalToolSelection.MCP_NAME)
                    .put("response",JSONObject().put("observation",JSONObject(raw)))
                if(fc.has("id"))fr.put("id",fc.getString("id"))
                JSONObject().put("role","user").put("parts",JSONArray().put(JSONObject().put("functionResponse",fr)))
            }
            "anthropic"->JSONObject().put("role","user").put("content",JSONArray().put(JSONObject()
                .put("type","tool_result").put("tool_use_id",id).put("content",raw)))
            else->JSONObject().put("role","tool").put("tool_call_id",id).put("content",raw)
        }
        history.put(result)
        pending=null
    }
}
