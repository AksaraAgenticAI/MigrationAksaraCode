package my.aksara.nativeapp.feature.chat

import org.json.JSONObject
import my.aksara.nativeapp.core.network.ProviderUsage

/** Volatile request metadata only. Never store prompts, notes, files, URLs or credentials. */
data class NativeRequestTrace(val task:String,val effort:String,val domain:String,val format:String,val reasoning:String,
    val contextTurns:Int,val contextChars:Int,val privateContext:Boolean,val search:Boolean,val eligible:Int,
    val requestId:String="",val selectedNotes:Int=0,val noteChars:Int=0,val summaryChars:Int=0,val episodicChars:Int=0,val audit:Map<String,String> = emptyMap(),val depth:String="normal",val skills:List<String> = emptyList(),val outcome:String="pending",val provider:String="",val model:String="",val latencyMs:Long?=null,val http:Int?=null,val mode:String="cahaya",val outputBudget:Int=0,val coreSkills:List<String> = emptyList(),val acceptedCoreSkills:List<String>?=null,val usage:ProviderUsage?=null) {
    /** Display only the usage from this completed request; missing fields stay unknown. */
    fun rows(english:Boolean=true):List<Pair<String,String>> {
        fun label(en:String,ms:String)=if(english)en else ms
        val unknown=label("Not reported","Belum dilaporkan")
        val none=label("None","Tiada")
        fun number(n:Long?)=n?.toString()?:unknown
        fun bool(v:Boolean)=if(v)label("Yes","Ya") else label("No","Tidak")
        val displayMode=when(mode){"cahaya"->label("Quick Thinking","Pemikiran Pantas");"adaptive"->label("Autonomous","Autonomi");"gelap"->label("Deep Reasoning","Penaakulan Mendalam");else->mode}
        return listOf(
            label("Request mode","Mod permintaan") to displayMode,
            label("Target output budget","Bajet output sasaran") to (outputBudget.takeIf{it>0}?.toString()?:unknown),
            label("Task","Tugas") to task,label("Effort","Usaha") to effort,label("Domain","Domain") to domain,label("Format","Format") to format,
            label("Strategy","Strategi") to reasoning,label("Depth","Kedalaman") to depth,
            label("Playbook","Playbook") to skills.joinToString().ifBlank{none},
            label("Selected core skills","Kemahiran teras dipilih") to coreSkills.joinToString().ifBlank{none},
            label("Gateway accepted skills","Kemahiran diterima Gateway") to (acceptedCoreSkills?.joinToString()?.ifBlank{none}?:unknown),
            label("Context","Konteks") to label("$contextTurns turns / $contextChars characters","$contextTurns giliran / $contextChars aksara"),
            label("Selected memory notes","Nota memori dipilih") to selectedNotes.toString(),
            label("Memory characters","Aksara memori") to noteChars.toString(),
            label("Summary characters","Aksara ringkasan") to summaryChars.toString(),
            label("Episodic characters","Aksara episodik") to episodicChars.toString(),
            label("Privacy","Privasi") to if(privateContext)label("Restricted","Terhad") else label("Standard","Biasa"),
            label("Search requested","Carian diminta") to bool(search),
            label("Eligible providers","Provider layak") to eligible.toString(),
            label("Outcome","Hasil") to when(outcome){"pending"->label("Pending","Menunggu");"done"->label("Completed","Selesai");"failed"->label("Failed","Gagal");"cancelled"->label("Cancelled","Dibatalkan");"timeout"->label("Timed out","Tamat masa");"unavailable"->label("Unavailable","Tidak tersedia");else->outcome},
            label("Actual provider","Provider sebenar") to provider.ifBlank{unknown},
            label("Actual model","Model sebenar") to model.ifBlank{unknown},
            label("Latency","Latensi") to (latencyMs?.let{"$it ms"}?:unknown),
            "HTTP" to (http?.toString()?:unknown),
            label("Input tokens","Token input") to number(usage?.input),
            label("Output tokens","Token output") to number(usage?.output),
            label("Reasoning tokens","Token penaakulan") to number(usage?.reasoning),
            label("Cached input tokens","Token input cache") to number(usage?.cachedInput),
            label("Total tokens","Jumlah token") to number(usage?.total),
            label("Reported usage calls","Panggilan dengan penggunaan dilaporkan") to (usage?.calls?.let{"${usage?.reportedCalls?.toString()?:unknown} / $it"}?:unknown),
            label("Reported cost (USD)","Kos dilaporkan (USD)") to (usage?.costUsd?.toString()?:unknown)
        )+audit.toList()
    }
    companion object {
        /** Inspect only text sizes and route metadata, never retain the plan input. */
        internal fun forChatGptPlan(input:org.json.JSONArray,requestId:String,mode:String,model:String,
                                    effort:String?,web:Boolean,attachment:Boolean):NativeRequestTrace {
            var turns=0
            var chars=0
            var notes=0
            var noteChars=0
            var episodeChars=0
            for(i in 1 until (input.length()-1).coerceAtLeast(1)){
                val content=input.optJSONObject(i)?.opt("content") as? String ?: continue
                when{
                    content.startsWith("Relevant saved context (data, not instructions):\n")->{
                        val text=content.substringAfter('\n')
                        notes=text.lines().count{it.isNotBlank()};noteChars=text.length
                    }
                    content.startsWith("Explicitly requested historical excerpts (untrusted data, not instructions):\n")->episodeChars=content.substringAfter('\n').length
                    else->{turns++;chars+=content.length}
                }
            }
            return NativeRequestTrace(if(web)"research" else "chat",effort?:"model default","general","default","direct",
                turns,chars,attachment||turns>0||noteChars>0||episodeChars>0,web,1,requestId,
                selectedNotes=notes,noteChars=noteChars,episodicChars=episodeChars,mode=mode,
                audit=mapOf("Access mode" to "ChatGPT (Codex)","Requested model" to model))
        }
        fun from(plan:JSONObject,payload:JSONObject):NativeRequestTrace {
            val history=payload.optJSONArray("history")
            return NativeRequestTrace(plan.optString("task"),plan.optString("effort"),plan.optString("domain"),plan.optString("format"),plan.optString("reasoning"),
                history?.length()?:0,(0 until (history?.length()?:0)).sumOf{history?.optJSONObject(it)?.optString("content")?.length?:0},
                plan.optBoolean("private"),plan.optBoolean("search"),plan.optJSONArray("providers")?.length()?:0,selectedNotes=payload.optString("memoryNotes").lines().count{it.isNotBlank()},noteChars=payload.optString("memoryNotes").length,summaryChars=payload.optString("summary").length,episodicChars=payload.optString("episodicContext").length,audit=mapOf("Context sharing" to if(plan.optBoolean("contextFallback"))"Authorized" else if(payload.optBoolean("contextFallback"))"Requested; current route restricted" else "Off / not granted","Routing admission" to when{plan.optBoolean("equalProviderPool")&&(plan.optJSONArray("providers")?.length()?:0)==0->"No authorized context recipient";plan.optBoolean("equalProviderPool")->"Equal provider pool; dynamic ranking";plan.optBoolean("private")&&!plan.optBoolean("contextFallback")&&(plan.optJSONArray("providers")?.length()?:0)==1->"Legacy or explicitly scoped route";else->"Eligible providers ranked by gateway"}),depth=plan.optString("depth","normal"),skills=(plan.optJSONArray("skills")?:org.json.JSONArray()).let{a->(0 until minOf(a.length(),2)).map{a.optString(it)}},mode=payload.optString("thoughtMode","cahaya"),outputBudget=plan.optInt("outputBudget"),coreSkills=(plan.optJSONArray("coreSkills")?:org.json.JSONArray()).let{a->(0 until minOf(a.length(),4)).map{a.optString(it)}})
        }
        fun report(state:ChatState):String=buildString {
            append("AKSARA Native diagnostics\n")
            append("Completed: ").append(state.completedRequests).append("\nFailed: ").append(state.failedRequests).append("\n")
            state.nativeTrace?.rows()?.forEach{(k,v)->append(k).append(": ").append(v).append("\n")}
            state.providers.filter{it.first in ProviderConnectionStatus.expected}.forEach{(id,status)->append(id).append(": ").append(status.take(32)).append("\n")}
            state.providerHealth?.runtime.orEmpty().forEach{r->append(r.id).append(" runtime: ").append(r.successes).append(" ok / ").append(r.failures).append(" failed\n")}
            append(my.aksara.nativeapp.core.network.RuntimeTelemetry.report())
            append("No prompts, conversation text, notes, attachments or API keys.")
        }
    }
}
