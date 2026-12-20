package my.aksara.nativeapp.core.network

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Provider-native function calls of one assistant turn, in each wire protocol Aksara speaks
 * (OpenAI-compatible chat completions, Anthropic Messages, Gemini generateContent).
 *
 * Streams deliver calls in fragments (OpenAI `tool_calls[].function.arguments`, Anthropic `input_json_delta`);
 * Gemini delivers whole `functionCall` parts. Fragments are accumulated here and never become visible text.
 * The collector also keeps what the provider requires to continue the same turn after Android executed the
 * calls: Anthropic thinking blocks with signatures, Gemini parts with `thoughtSignature`, and OpenAI-compatible
 * `reasoning_content`. Nothing here executes anything.
 */
internal class ProviderToolCalls(private val provider:String) {
    data class Call(val id:String,val name:String,val arguments:String)

    private class Pending(var id:String="",var name:String="",val arguments:StringBuilder=StringBuilder())
    private val openAi=sortedMapOf<Int,Pending>()
    private val anthropicBlocks=sortedMapOf<Int,JSONObject>()
    private val anthropicJson=HashMap<Int,StringBuilder>()
    private val geminiParts=JSONArray()
    private val reasoning=StringBuilder()
    private var geminiCalls=0

    val reasoningText:String get()=reasoning.toString()

    // ---- OpenAI-compatible -------------------------------------------------------------------------------
    fun openAiDelta(delta:JSONObject){
        (delta.opt("reasoning_content") as? String)?.let{appendBounded(reasoning,it,200_000)}
        val calls=delta.optJSONArray("tool_calls")?:return
        for(i in 0 until calls.length()){
            val row=calls.optJSONObject(i)?:continue
            val index=row.optInt("index",i)
            if(index !in 0 until MAX_CALLS)throw IOException("Provider tool call index out of range")
            val pending=openAi.getOrPut(index){Pending()}
            row.optString("id").takeIf{it.isNotBlank()}?.let{pending.id=it}
            val fn=row.optJSONObject("function")?:continue
            fn.optString("name").takeIf{it.isNotBlank()}?.let{pending.name=it}
            (fn.opt("arguments") as? String)?.let{appendBounded(pending.arguments,it,MAX_ARGUMENT_CHARS)}
        }
    }
    fun openAiMessage(message:JSONObject){
        (message.opt("reasoning_content") as? String)?.let{appendBounded(reasoning,it,200_000)}
        val calls=message.optJSONArray("tool_calls")?:return
        if(calls.length()>MAX_CALLS)throw IOException("Too many provider tool calls")
        for(i in 0 until calls.length()){
            val row=calls.optJSONObject(i)?:continue
            if(row.optString("type","function")!="function")continue
            val fn=row.optJSONObject("function")?:continue
            val pending=openAi.getOrPut(i){Pending()}
            pending.id=row.optString("id");pending.name=fn.optString("name")
            pending.arguments.setLength(0)
            when(val raw=fn.opt("arguments")){
                is String->appendBounded(pending.arguments,raw,MAX_ARGUMENT_CHARS)
                is JSONObject->appendBounded(pending.arguments,raw.toString(),MAX_ARGUMENT_CHARS)
            }
        }
    }

    // ---- Anthropic Messages -------------------------------------------------------------------------------
    fun anthropicStart(index:Int,block:JSONObject){
        if(index !in 0 until 64)throw IOException("Provider content block index out of range")
        val type=block.optString("type")
        if(type !in setOf("text","tool_use","thinking","redacted_thinking"))return
        val copy=JSONObject(block.toString())
        if(type=="tool_use"){
            if(anthropicBlocks.values.count{it.optString("type")=="tool_use"}>=MAX_CALLS)throw IOException("Too many provider tool calls")
            copy.remove("input");anthropicJson[index]=StringBuilder()
            block.optJSONObject("input")?.takeIf{it.length()>0}?.let{anthropicJson.getValue(index).append(it.toString())}
        }
        anthropicBlocks[index]=copy
    }
    fun anthropicDelta(index:Int,delta:JSONObject){
        val block=anthropicBlocks[index]?:return
        when(delta.optString("type")){
            "text_delta"->block.put("text",block.optString("text")+delta.optString("text"))
            "input_json_delta"->anthropicJson[index]?.let{appendBounded(it,delta.optString("partial_json"),MAX_ARGUMENT_CHARS)}
            "thinking_delta"->block.put("thinking",block.optString("thinking")+delta.optString("thinking"))
            "signature_delta"->block.put("signature",block.optString("signature")+delta.optString("signature"))
        }
    }
    fun anthropicMessage(content:JSONArray){
        for(i in 0 until content.length()){
            val block=content.optJSONObject(i)?:continue
            anthropicStart(i,block)
        }
    }

    // ---- Gemini --------------------------------------------------------------------------------------------
    fun geminiPart(part:JSONObject){
        if(part.optBoolean("thought")&&!part.has("thoughtSignature"))return
        if(part.has("functionCall")){
            if(++geminiCalls>MAX_CALLS)throw IOException("Too many provider tool calls")
            if(part.optJSONObject("functionCall")?.optJSONObject("args")?.toString()?.length?.let{it>MAX_ARGUMENT_CHARS}==true)
                throw IOException("Provider tool arguments exceed local limit")
        }
        // Streamed text arrives as one part per chunk; plain text parts merge so long answers stay one part.
        val plain=part.keys().asSequence().toSet()==setOf("text")
        val last=geminiParts.optJSONObject(geminiParts.length()-1)
        if(plain&&last!=null&&last.keys().asSequence().toSet()==setOf("text")){
            last.put("text",last.optString("text")+part.optString("text"));return
        }
        if(geminiParts.length()>=256)throw IOException("Provider response has too many parts")
        geminiParts.put(JSONObject(part.toString()))
    }

    /** Completed calls in provider order. Calls with a missing name are dropped (they cannot be answered). */
    val calls:List<Call> get()=when(provider){
        "anthropic"->anthropicBlocks.entries.filter{it.value.optString("type")=="tool_use"}.map{(i,b)->
            Call(b.optString("id"),b.optString("name"),anthropicJson[i]?.toString().orEmpty().ifBlank{"{}"})}
        "gemini"->(0 until geminiParts.length()).mapNotNull{geminiParts.optJSONObject(it)?.optJSONObject("functionCall")}
            .mapIndexed{i,c->Call(c.optString("id").ifBlank{"gemini-"+i},c.optString("name"),(c.optJSONObject("args")?:JSONObject()).toString())}
        else->openAi.values.map{Call(it.id,it.name,it.arguments.toString().ifBlank{"{}"})}
    }.filter{it.name.isNotBlank()&&it.id.length in 1..200}

    /** The assistant/model turn exactly as the provider needs it replayed before the tool results. */
    fun assistantReplay(text:String):JSONObject = when(provider){
        "anthropic"->{
            val content=JSONArray()
            for((i,b) in anthropicBlocks){
                val copy=JSONObject(b.toString())
                if(copy.optString("type")=="tool_use")copy.put("input",parseArguments(anthropicJson[i]?.toString().orEmpty())?:JSONObject())
                if(copy.optString("type")=="text"&&copy.optString("text").isEmpty())continue
                content.put(copy)
            }
            JSONObject().put("role","assistant").put("content",content)
        }
        "gemini"->JSONObject().put("role","model").put("parts",JSONArray(geminiParts.toString()))
        else->JSONObject().put("role","assistant").put("content",if(text.isEmpty())JSONObject.NULL else text)
            .put("tool_calls",JSONArray().also{array->calls.forEach{c->array.put(JSONObject().put("id",c.id).put("type","function")
                .put("function",JSONObject().put("name",c.name).put("arguments",c.arguments)))}})
            .also{if(reasoning.isNotEmpty())it.put("reasoning_content",reasoning.toString())}
    }

    companion object {
        const val MAX_CALLS=8
        const val MAX_ARGUMENT_CHARS=6000
        private fun appendBounded(target:StringBuilder,value:String,max:Int){
            if(target.length+value.length>max)throw IOException("Provider tool arguments exceed local limit")
            target.append(value)
        }
        fun parseArguments(raw:String):JSONObject? = try{
            val tokener=org.json.JSONTokener(raw.ifBlank{"{}"})
            (tokener.nextValue() as? JSONObject)?.takeIf{!tokener.more()||tokener.nextClean()==0.toChar()}
        }catch(_:Exception){null}

        /** Tool results appended after [assistantReplay], in the provider's own result format. */
        fun resultReplay(provider:String,results:List<NativeActionTurn.Observation>):List<JSONObject> = when(provider){
            "anthropic"->listOf(JSONObject().put("role","user").put("content",JSONArray().also{a->results.forEach{r->
                a.put(JSONObject().put("type","tool_result").put("tool_use_id",r.id).put("content",r.content).also{if(r.error)it.put("is_error",true)})}}))
            "gemini"->listOf(JSONObject().put("role","user").put("parts",JSONArray().also{a->results.forEach{r->
                val response=JSONObject().put("name",r.name).put("response",JSONObject().put(if(r.error)"error" else "result",r.content))
                if(!r.id.startsWith("gemini-"))response.put("id",r.id)
                a.put(JSONObject().put("functionResponse",response))}}))
            else->results.map{r->JSONObject().put("role","tool").put("tool_call_id",r.id).put("content",r.content)}
        }
        fun messagesKey(provider:String)=if(provider=="gemini")"contents" else "messages"

        /** Collector for a complete (buffered) provider response. */
        fun fromResponse(provider:String,data:JSONObject):ProviderToolCalls = ProviderToolCalls(provider).also{c->
            when(provider){
                "anthropic"->data.optJSONArray("content")?.let{c.anthropicMessage(it)}
                "gemini"->data.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.let{p->
                    for(i in 0 until p.length())p.optJSONObject(i)?.let{c.geminiPart(it)}}
                else->data.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.let{c.openAiMessage(it)}
            }
        }
    }
}

/**
 * Function calls the selected model made in one turn, validated against the actions Android offered, plus an
 * optional continuation that returns Android's structured results to the same provider conversation.
 * A call is never authorization: the chat transport executes each through its own consent and permission path.
 */
class NativeActionTurn internal constructor(
    val calls:List<Call>,
    internal val resume:(suspend (List<Observation>)->kotlinx.coroutines.flow.Flow<ChatEvent>)?
){
    /** [directive] is null when the call was not a valid offered action; it still receives an error result. */
    class Call(val id:String,val name:String,val directive:NativeActionDirective?)
    class Observation(val id:String,val name:String,val content:String,val error:Boolean)
    companion object {
        private val callId=Regex("[A-Za-z0-9_.:-]{1,200}")
        /**
         * Every call an Adaptive provider made in one turn, as the gateway relays them (provider order, ids kept).
         * A row the gateway marked rejected, or one that fails the same schema the device enforces, stays a call
         * with no directive so it receives an honest "not executed" result. The gateway's results continuation is
         * attached by the chat transport, which owns consent and execution.
         */
        internal fun fromGateway(rows:org.json.JSONArray?):NativeActionTurn?{
            if(rows==null||rows.length()==0||rows.length()>ProviderToolCalls.MAX_CALLS)return null
            val seen=HashSet<String>()
            val calls=(0 until rows.length()).map{i->
                val row=rows.optJSONObject(i)?:JSONObject()
                val id=row.optString("id").takeIf{it.matches(callId)&&seen.add(it)}?:("call-"+i).also{seen.add(it)}
                val directive=if(row.optBoolean("rejected"))null
                    else NativeActionDirective.parse(JSONObject(row.toString()).apply{remove("id")})
                Call(id,directive?.let{NativeActionSchema.functionName(it.action)}?:row.optString("name").take(140),directive)
            }
            return if(calls.any{it.directive!=null})NativeActionTurn(calls,null) else null
        }
    }
}
