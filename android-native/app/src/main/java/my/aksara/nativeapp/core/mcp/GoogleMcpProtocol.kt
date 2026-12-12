package my.aksara.nativeapp.core.mcp

import org.json.JSONObject

/** Google's stateless MRTR confirmation subset. Only explicit single-action consent;
 * never persist opaque state, request additional personal fields or auto-select Always Allow. */
internal object GoogleMcpProtocol {
    const val VERSION="2026-07-28"
    data class Form(val message:String,val question:String)
    fun metadata()=JSONObject()
        .put("io.modelcontextprotocol/protocolVersion",VERSION)
        .put("io.modelcontextprotocol/clientInfo",JSONObject().put("name","Aksara Android").put("version","1"))
        .put("io.modelcontextprotocol/clientCapabilities",JSONObject().put("elicitation",JSONObject().put("form",JSONObject())))

    fun parseForm(result:JSONObject):Form {
        require(result.optString("resultType")=="input_required")
        val state=result.opt("requestState") as? String?:error("Google MCP state missing.")
        require(state.length in 1..128000)
        val requests=result.getJSONObject("inputRequests")
        require(requests.keys().asSequence().toSet()==setOf("approval_choice"))
        val req=requests.getJSONObject("approval_choice")
        require(req.optString("method")=="elicitation/create")
        val params=req.getJSONObject("params")
        require(params.optString("mode")=="form")
        val schema=params.getJSONObject("requestedSchema")
        require(schema.optString("type")=="object")
        val properties=schema.getJSONObject("properties")
        require(properties.keys().asSequence().toSet()==setOf("approval_choice"))
        val required=schema.getJSONArray("required")
        require(required.length()==1&&required.getString(0)=="approval_choice")
        val choice=properties.getJSONObject("approval_choice")
        require(choice.optString("type")=="string")
        val options=choice.getJSONArray("enum")
        require(options.length() in 1..8)
        val values=(0 until options.length()).map{options.getString(it)}
        require(values.distinct().size==values.size&&"ALLOW_ONCE" in values&&values.all{
            it in setOf("ALLOW_ONCE","ALLOW_AUDIENCE_ALWAYS","ALLOW_TOOL_ALWAYS","DENY_ONCE")
        })
        val message=params.opt("message") as? String?:error("Google MCP confirmation missing.")
        val question=choice.opt("title") as? String?:error("Google MCP confirmation question missing.")
        require(message.length in 1..16000&&question.length in 1..1000)
        return Form(message,question)
    }

    fun continuation(name:String,arguments:JSONObject,result:JSONObject,allowed:Boolean):JSONObject {
        parseForm(result)
        val response=if(allowed)JSONObject().put("action","accept")
            .put("content",JSONObject().put("approval_choice","ALLOW_ONCE"))
            else JSONObject().put("action","decline")
        return JSONObject().put("name",name).put("arguments",JSONObject(arguments.toString()))
            .put("requestState",result.getString("requestState"))
            .put("inputResponses",JSONObject().put("approval_choice",response))
    }
}
