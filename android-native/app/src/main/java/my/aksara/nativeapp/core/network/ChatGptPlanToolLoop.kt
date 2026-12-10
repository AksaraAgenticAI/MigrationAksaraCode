package my.aksara.nativeapp.core.network

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject

/** Request-local replay only. Caller owns the existing registry and execution permission. */
internal object ChatGptPlanToolLoop {
    fun namespace(name:String,description:String,tools:JSONArray):JSONArray=
        JSONArray().put(JSONObject().put("type","namespace").put("name",name)
            .put("description",description).put("tools",tools))

    class Dialogue(initial:JSONArray){
        private val input=JSONArray(initial.toString())
        private val seen=mutableSetOf<String>()
        private var pending:ChatGptPlanProtocol.ToolCall?=null
        fun requestInput():JSONArray=JSONArray(input.toString())
        fun accept(turn:ChatGptPlanProtocol.Turn,allowed:(ChatGptPlanProtocol.ToolCall)->Boolean):ChatGptPlanProtocol.ToolCall?{
            check(pending==null)
            if(turn.calls.isEmpty())return null
            val call=turn.calls.singleOrNull()?:throw ChatGptStreamFailure("Expected one tool call")
            if(!allowed(call)||!seen.add(call.id)||seen.size>6)
                throw ChatGptStreamFailure("Tool call not admitted")
            require(turn.output.length()>0&&input.toString().length+turn.output.toString().length<=240000)
            for(i in 0 until turn.output.length())input.put(turn.output.getJSONObject(i))
            pending=call
            return call
        }
        fun resolve(text:String){
            val call=checkNotNull(pending)
            require(text.length<=12000&&input.toString().length+text.length<=240000)
            input.put(call.result(text))
            pending=null
        }
    }

    /** This helper never interprets free text as code or executes an unknown tool. */
    suspend fun run(initial:JSONArray,allowed:(ChatGptPlanProtocol.ToolCall)->Boolean,
                    exchange:suspend (JSONArray,Boolean)->ChatGptPlanProtocol.Turn,
                    execute:suspend (ChatGptPlanProtocol.ToolCall)->String):ChatGptPlanProtocol.Turn{
        val dialogue=Dialogue(initial)
        val usage=linkedMapOf<String,Int>()
        repeat(7){round->
            currentCoroutineContext().ensureActive()
            val turn=exchange(dialogue.requestInput(),round<6)
            turn.usage.forEach{(key,count)->usage[key]=((usage[key]?:0).toLong()+count).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()}
            if(turn.calls.isEmpty())return turn.copy(usage=usage.toMap())
            if(round==6)throw ChatGptStreamFailure("Tool round limit reached")
            val call=checkNotNull(dialogue.accept(turn,allowed))
            currentCoroutineContext().ensureActive()
            val result=execute(call)
            currentCoroutineContext().ensureActive()
            dialogue.resolve(result)
        }
        throw ChatGptStreamFailure("Tool exchange did not complete")
    }
}
