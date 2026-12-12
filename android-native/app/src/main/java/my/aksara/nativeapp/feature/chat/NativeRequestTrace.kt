package my.aksara.nativeapp.feature.chat

import org.json.JSONObject

/** Volatile request metadata only. Never store prompts, notes, files, URLs or credentials. */
data class NativeRequestTrace(val task:String,val effort:String,val domain:String,val format:String,val reasoning:String,
    val contextTurns:Int,val contextChars:Int,val privateContext:Boolean,val search:Boolean,val eligible:Int,
    val requestId:String="",val selectedNotes:Int=0,val noteChars:Int=0,val summaryChars:Int=0,val episodicChars:Int=0,val audit:Map<String,String> = emptyMap(),val depth:String="normal",val skills:List<String> = emptyList(),val outcome:String="pending",val provider:String="",val model:String="",val latencyMs:Long?=null,val http:Int?=null,val mode:String="cahaya",val outputBudget:Int=0,val coreSkills:List<String> = emptyList(),val acceptedCoreSkills:List<String>?=null) {
    fun rows():List<Pair<String,String>> = listOf("Mod permintaan" to mode,"Bajet output (sasaran)" to outputBudget.toString(),"Task" to task,"Effort" to effort,"Domain" to domain,"Format" to format,"Strategi" to reasoning,"Kedalaman" to depth,"Playbook" to skills.joinToString().ifBlank{"Tiada"},"Core skill dipilih" to coreSkills.joinToString().ifBlank{"Tiada"},"Playbook diterima gateway" to (acceptedCoreSkills?.joinToString()?.ifBlank{"Tiada"}?:"Belum dilaporkan"),
        "Konteks" to "$contextTurns turn / $contextChars aksara","Selected memory notes" to selectedNotes.toString(),"Memory characters" to noteChars.toString(),"Summary characters" to summaryChars.toString(),"Episodic characters" to episodicChars.toString(),"Privasi" to if(privateContext)"Terhad" else "Biasa",
        "Carian diminta" to search.toString(),"Provider layak" to eligible.toString(),"Outcome" to outcome,
        "Provider sebenar" to provider.ifBlank{"Belum dilaporkan"},"Model sebenar" to model.ifBlank{"Belum dilaporkan"},
        "Latency" to (latencyMs?.let{"$it ms"}?:"—"),"HTTP" to (http?.toString()?:"—"))+audit.toList()
    companion object {
        fun from(plan:JSONObject,payload:JSONObject):NativeRequestTrace {
            val history=payload.optJSONArray("history")
            return NativeRequestTrace(plan.optString("task"),plan.optString("effort"),plan.optString("domain"),plan.optString("format"),plan.optString("reasoning"),
                history?.length()?:0,(0 until (history?.length()?:0)).sumOf{history?.optJSONObject(it)?.optString("content")?.length?:0},
                plan.optBoolean("private"),plan.optBoolean("search"),plan.optJSONArray("providers")?.length()?:0,selectedNotes=payload.optString("memoryNotes").lines().count{it.isNotBlank()},noteChars=payload.optString("memoryNotes").length,summaryChars=payload.optString("summary").length,episodicChars=payload.optString("episodicContext").length,depth=plan.optString("depth","normal"),skills=(plan.optJSONArray("skills")?:org.json.JSONArray()).let{a->(0 until minOf(a.length(),2)).map{a.optString(it)}},mode=payload.optString("thoughtMode","cahaya"),outputBudget=plan.optInt("outputBudget"),coreSkills=(plan.optJSONArray("coreSkills")?:org.json.JSONArray()).let{a->(0 until minOf(a.length(),4)).map{a.optString(it)}})
        }
        fun report(state:ChatState):String=buildString {
            append("AKSARA Native diagnostics\n")
            append("Completed: ").append(state.completedRequests).append("\nFailed: ").append(state.failedRequests).append("\n")
            state.nativeTrace?.rows()?.forEach{(k,v)->append(k).append(": ").append(v).append("\n")}
            state.providers.filter{it.first in ProviderConnectionStatus.expected}.forEach{(id,status)->append(id).append(": ").append(status.take(32)).append("\n")}
            state.providerHealth?.runtime.orEmpty().forEach{r->append(r.id).append(" runtime: ").append(r.successes).append(" ok / ").append(r.failures).append(" failed\n")}
            append("No prompts, conversation text, notes, attachments or API keys.")
        }
    }
}
