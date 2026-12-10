package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.network.ChatEvent
import my.aksara.nativeapp.core.network.ChatGptPlanProtocol
import my.aksara.nativeapp.core.network.ChatGptPlanToolLoop
import org.json.JSONArray
import org.json.JSONObject

/** Model selects only indices already authorized by the explicit local planner.
 * No user prompt, local arguments, observations, filenames, locations or history
 * are included in the model request. Private results remain in the local bubble. */
internal object ChatGptNativeDelegation {
    private val supported=setOf(NativeToolRouter.Tool.CRYPTO,NativeToolRouter.Tool.WEATHER,
        NativeToolRouter.Tool.FORECAST,NativeToolRouter.Tool.PRAYER,NativeToolRouter.Tool.COMMIT,
        NativeToolRouter.Tool.MONITOR,NativeToolRouter.Tool.LINUX,NativeToolRouter.Tool.EXPLORER,
        NativeToolRouter.Tool.STUDIO,NativeToolRouter.Tool.REGISTRY)
    fun admitted(plan:NativeRuntimePlanner.Plan):Boolean =
        !plan.readiness&&plan.requests.size in 1..4&&plan.requests.all{it.tool in supported}
    fun input(plan:NativeRuntimePlanner.Plan):JSONArray{
        require(admitted(plan))
        val catalogue=JSONArray()
        plan.requests.forEachIndexed{index,r->catalogue.put(JSONObject().put("index",index).put("kind",r.tool.id))}
        return JSONArray()
            .put(JSONObject().put("role","developer").put("content",
                "Choose each already user-authorized local read-only operation once using aksara_local.observe. Never request arguments or private observations. The application executes locally; only a status receipt returns. After all receipts, finish."))
            .put(JSONObject().put("role","user").put("content",catalogue.toString()))
    }
    fun tools():JSONArray=ChatGptPlanToolLoop.namespace("aksara_local","User-scoped local read-only observations",
        JSONArray().put(JSONObject().put("type","function").put("name","observe")
            .put("description","Select one authorized catalogue index. No arguments, private data, or mutation.")
            .put("strict",true).put("parameters",JSONObject("""{"type":"object","properties":{"index":{"type":"integer"}},"required":["index"],"additionalProperties":false}"""))))
    fun index(call:ChatGptPlanProtocol.ToolCall,count:Int,used:Set<Int>):Int?{
        if(call.namespace!="aksara_local"||call.name!="observe"||call.type!="function_call")return null
        val args=runCatching{JSONObject(call.input)}.getOrNull()?:return null
        if(args.keys().asSequence().toSet()!=setOf("index"))return null
        val number=args.opt("index") as? Number?:return null
        val i=number.toInt()
        return i.takeIf{number.toDouble()==i.toDouble()&&i in 0 until count&&i !in used}
    }
    fun receipt(result:ChatEvent.Done):String=JSONObject().put("status",
        when(result.researchStatus){"native_observation"->"returned";"native_stale","native_partial","research_partial"->"partial";else->"unavailable"}).toString()
}
