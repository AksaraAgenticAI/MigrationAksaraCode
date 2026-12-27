package my.aksara.nativeapp.core.linux

import org.json.JSONArray
import org.json.JSONObject

/** Native per-agent durable queue. Interrupted work is never silently replayed. */
internal data class CortexQueuedTask(val prompt:String,val state:String="Queued",val unseen:Set<String> = emptySet()) {
    init { require(prompt.isNotBlank()&&prompt.length<=16000);require(state in setOf("Queued","Running","Completed","Stopped","Interrupted")) }
}
internal data class CortexNativeQueue(val workspace:String,val mode:String,val model:String,val provider:String,val tasks:List<CortexQueuedTask>) {
    init {
        require(Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,47}").matches(workspace))
        require(mode in setOf("build","plan"))
        require(model.isEmpty()||Regex("[A-Za-z0-9._:/@+-]{1,160}").matches(model))
        require(provider.isEmpty()||Regex("[A-Za-z0-9_-]{1,60}").matches(provider))
        require(tasks.size in 1..12)
    }
    fun matches(s:CortexNativeState)=workspace==s.workspace&&mode==s.mode&&model==s.model&&provider==s.provider
    fun next()=tasks.indexOfFirst{it.state=="Queued"}
    fun mark(index:Int,state:String,unseen:Set<String> = emptySet())=copy(tasks=tasks.mapIndexed{i,t->if(i==index)t.copy(state=state,unseen=unseen)else t})
    fun recover()=copy(tasks=tasks.map{if(it.state=="Running")it.copy(state="Interrupted")else it})
    fun encode()=JSONObject().put("schema",1).put("workspace",workspace).put("mode",mode).put("model",model).put("provider",provider)
        .put("tasks",JSONArray(tasks.map{JSONObject().put("prompt",it.prompt).put("state",it.state).apply{if(it.unseen.isNotEmpty())put("unseen",it.unseen.joinToString(","))}})).toString()
    companion object {
        fun create(s:CortexNativeState,input:String):CortexNativeQueue {
            require(input.length<=192000)
            val tasks=input.lineSequence().map{it.trim()}.filter{it.isNotBlank()}.map{CortexQueuedTask(it)}.toList()
            return CortexNativeQueue(s.workspace,s.mode,s.model,s.provider,tasks)
        }
        fun decode(value:String):CortexNativeQueue {
            val j=JSONObject(value);require(j.getInt("schema")==1)
            val a=j.getJSONArray("tasks");require(a.length() in 1..12)
            return CortexNativeQueue(j.getString("workspace"),j.getString("mode"),j.getString("model"),j.getString("provider"),
                List(a.length()){i->a.getJSONObject(i).let{CortexQueuedTask(it.getString("prompt"),it.getString("state"),
                    it.optString("unseen").split(',').filter{f->Regex("[a-z0-9]{1,8}").matches(f)}.toSet())}})
        }
    }
}
