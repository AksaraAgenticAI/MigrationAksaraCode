package my.aksara.nativeapp.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

/** Request-local replay only. Caller owns the existing registry and execution permission. */
internal object ChatGptPlanToolLoop {
    // Existing serialized replay protection, not a fixed number of tool calls.
    internal const val MAX_REPLAY_CHARS = 240000
    private const val MAX_RESULT_CHARS = 12000
    // A JSON string can encode one UTF-16 code unit in six characters.
    private const val RESULT_RESERVE = MAX_RESULT_CHARS * 6 + 512
    fun namespace(name:String,description:String,tools:JSONArray):JSONArray=
        JSONArray().put(JSONObject().put("type","namespace").put("name",name)
            .put("description",description).put("tools",tools))

    class Dialogue(initial:JSONArray){
        private val input=JSONArray(initial.toString())
        private val seen=mutableSetOf<String>()
        private var pending:ChatGptPlanProtocol.ToolCall?=null
        fun requestInput():JSONArray=JSONArray(input.toString())
        fun canAcceptMore():Boolean = pending == null &&
            input.toString().length + RESULT_RESERVE < MAX_REPLAY_CHARS
        fun accept(turn:ChatGptPlanProtocol.Turn,allowed:(ChatGptPlanProtocol.ToolCall)->Boolean):ChatGptPlanProtocol.ToolCall?{
            check(pending==null)
            if(turn.calls.isEmpty())return null
            val call=turn.calls.singleOrNull()?:throw ChatGptStreamFailure("Expected one tool call")
            if(!allowed(call)||call.id in seen)
                throw ChatGptStreamFailure("Tool call not admitted")
            // Reserve space for the result before executing the admitted action.
            if(turn.output.length()==0 ||
                input.toString().length+turn.output.toString().length+RESULT_RESERVE > MAX_REPLAY_CHARS)
                throw ChatGptStreamFailure("Tool replay context limit reached before execution")
            seen.add(call.id)
            for(i in 0 until turn.output.length())input.put(turn.output.getJSONObject(i))
            pending=call
            return call
        }
        fun resolve(text:String){
            val call=checkNotNull(pending)
            val result = call.result(text)
            require(text.length<=MAX_RESULT_CHARS &&
                input.toString().length+result.toString().length+1<=MAX_REPLAY_CHARS)
            input.put(result)
            pending=null
        }
    }

    /** This helper never interprets free text as code or executes an unknown tool. */
    suspend fun run(initial:JSONArray,allowed:(ChatGptPlanProtocol.ToolCall)->Boolean,
                    exchange:suspend (JSONArray,Boolean)->ChatGptPlanProtocol.Turn,
                    execute:suspend (ChatGptPlanProtocol.ToolCall)->String):ChatGptPlanProtocol.Turn{
        val dialogue=Dialogue(initial)
        val usage=linkedMapOf<String,Long>()
        var reportedCalls=0
        var round=0
        while(true){
            currentCoroutineContext().ensureActive()
            val toolsAllowed=dialogue.canAcceptMore()
            val turn=exchange(dialogue.requestInput(),toolsAllowed)
            // Missing usage in any exchange makes that field unknown for the whole tool loop.
            if(turn.usage.isNotEmpty())reportedCalls++
            if(round==0)turn.usage.forEach{(key,count)->usage[key]=count.toLong()}
            else {
                usage.keys.retainAll(turn.usage.keys)
                usage.keys.toList().forEach{key->usage[key]=usage.getValue(key)+turn.usage.getValue(key)}
            }
            if(turn.calls.isEmpty())return turn.copy(
                usage=usage.filterValues{it in 0L..1_000_000_000L}.mapValues{it.value.toInt()},
                usageCalls=round+1,usageReportedCalls=reportedCalls)
            if(!toolsAllowed)throw ChatGptStreamFailure("Tool replay context limit reached")
            val call=checkNotNull(dialogue.accept(turn,allowed))
            currentCoroutineContext().ensureActive()
            val result=execute(call)
            currentCoroutineContext().ensureActive()
            dialogue.resolve(result)
            round++
        }
    }
}
