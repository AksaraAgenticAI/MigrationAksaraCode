package my.aksara.nativeapp.core.linux

/**
 * The Doctor screen's health model, read from `aksara-doctor --health`.
 *
 * Four categories (Runtime, Development, Package Management, Network). The guest script decides the category of
 * every line (`@section NAME` headers) and the status of every check (`[STATUS] Label (required|optional): detail`);
 * nothing here guesses either from words in a label. Only evidence earns PASSED: a component that is merely
 * installed, or a check that was not run, never does.
 */
internal object CortexDoctorHealth {
    /** The states the screen shows; Running is the live state of a category whose evidence is still coming. */
    enum class Status(val label:String) { PASSED("Passed"), FAILED("Failed"), LIMITED("Limited"), NOT_TESTED("Not Tested") }

    data class Evidence(val status:Status,val label:String,val required:Boolean?,val detail:String)
    /** [finished]: the guest closed the section (`@end`), so its evidence is the whole of it. */
    data class Category(val name:String,val status:Status,val reason:String,val evidence:List<Evidence>,val finished:Boolean=true)
    /**
     * [complete] only when the guest closed every section and exited by itself with 0 (all passed) or 1 (it reported
     * a failure). Otherwise [problem] says why the run is incomplete: timed out, could not start, or ended early;
     * [cancelled] when the person stopped it. The categories it did not finish are never Passed.
     */
    data class Report(val categories:List<Category>,val exit:Int,val complete:Boolean,val problem:String?=null,val cancelled:Boolean=false)

    val CATEGORIES = listOf("Runtime","Development","Package Management","Network")

    /** One run covers every category; each check has its own time limit in the guest, this is the whole run's. */
    const val TIME_LIMIT_MS = 1_200_000L
    val COMMAND = listOf("bash","/usr/local/bin/aksara-doctor","--health")

    /** One check line, or null for anything that is not one (headers, summaries, tool chatter). */
    fun evidence(line:String):Evidence? {
        if(!line.startsWith("[")) return null
        val close=line.indexOf(']')
        if(close<0) return null
        val tag=line.substring(1,close).trim()
        var rest=line.substring(close+1).trim()
        var detail=""
        val required:Boolean?
        // "Label (required): detail" — the need marker is the last parenthesis before the first ": ".
        val marker=Regex(""" \((required|optional)\)(?::\s*(.*))?$""").find(rest)
        if(marker!=null) {
            required=marker.groupValues[1]=="required"
            detail=marker.groupValues[2]
            rest=rest.substring(0,marker.range.first)
        } else {
            required=null
            val colon=rest.indexOf(": ")
            if(colon>0){detail=rest.substring(colon+2);rest=rest.substring(0,colon)}
        }
        // "[FAIL 2]" (exit code) and "[MISSING/DEGRADED]" are the older tags of the same scripts. A component that is
        // not installed is a failure when it is required and untested when it is optional.
        val status=when(tag.substringBefore(' ').takeIf{tag!="NOT INSTALLED"&&tag!="NOT TESTED"}?:tag) {
            "PASS" -> Status.PASSED
            "FAIL","MISSING/DEGRADED" -> Status.FAILED
            "DEGRADED","LIMITED" -> Status.LIMITED
            "NOT TESTED","FOUND" -> Status.NOT_TESTED
            "NOT INSTALLED","MISSING" -> { if(detail.isBlank()) detail="Not installed"; if(required==false) Status.NOT_TESTED else Status.FAILED }
            else -> return null
        }
        return Evidence(status,rest.trim(),required,detail.trim())
    }

    /**
     * Worst first: a failure; a reduced capability; then checks that were not tested. A category whose other checks
     * passed but one was not tested (an optional component that is not installed) is Limited, never Passed; a
     * category with no evidence, or only untested checks, is Not Tested.
     */
    fun summarize(name:String,evidence:List<Evidence>):Category {
        val deciding=evidence.firstOrNull{it.status==Status.FAILED}
            ?:evidence.firstOrNull{it.status==Status.LIMITED}
            ?:evidence.firstOrNull{it.status==Status.NOT_TESTED}
        return when {
            evidence.isEmpty() -> Category(name,Status.NOT_TESTED,"",evidence)
            deciding==null -> Category(name,Status.PASSED,"",evidence)
            deciding.status==Status.NOT_TESTED&&evidence.any{it.status==Status.PASSED} -> Category(name,Status.LIMITED,reason(deciding),evidence)
            else -> Category(name,deciding.status,reason(deciding),evidence)
        }
    }

    private fun reason(e:Evidence)=if(e.detail.isBlank()) e.label else e.label+": "+e.detail

    /**
     * [stopped] is set when the run did not end by itself (timeout, start failure); [cancelled] when the person
     * stopped it; [running] while the guest is still writing. A section without its `@end` keeps a failure it already
     * showed, and is otherwise Not Tested: checks that passed before the run stopped do not stand for the ones that
     * never ran.
     */
    fun parse(lines:List<String>,exit:Int,stopped:String?=null,running:Boolean=false,cancelled:Boolean=false):Report {
        val sections=linkedMapOf<String,MutableList<Evidence>>()
        val ended=mutableSetOf<String>()
        var current:String?=null
        for(line in lines) {
            if(line.startsWith("@section ")) { current=line.removePrefix("@section ").trim().takeIf{it in CATEGORIES}; continue }
            if(line.startsWith("@end ")) { line.removePrefix("@end ").trim().takeIf{it==current}?.let(ended::add); current=null; continue }
            val section=current?:continue
            evidence(line)?.let{sections.getOrPut(section){mutableListOf()}.add(it)}
        }
        val categories=CATEGORIES.map { name ->
            val evidence=sections[name].orEmpty()
            val summary=summarize(name,evidence)
            when {
                name in ended -> summary
                summary.status==Status.FAILED -> summary.copy(finished=false)
                running -> Category(name,Status.NOT_TESTED,"",evidence,finished=false)
                else -> Category(name,Status.NOT_TESTED,when {
                    evidence.isEmpty() -> if(cancelled) "Cancelled before this category started" else "Not reached before the run stopped"
                    cancelled -> "Cancelled before this category finished"
                    else -> "Stopped before this category finished"
                },evidence,finished=false)
            }
        }
        val complete=!running&&!cancelled&&stopped==null&&exit in 0..1&&ended.containsAll(CATEGORIES)
        val problem=when {
            running||complete -> null
            cancelled -> "Cancelled"
            stopped!=null -> stopped
            exit !in 0..1 -> "Doctor exited with code $exit"+(lines.firstOrNull{it.isNotBlank()&&!it.startsWith("@")&&!it.startsWith("[")&&!it.startsWith("===")}?.let{": "+it.take(200)}?:"")
            else -> "Doctor output ended before every category finished"
        }
        return Report(categories,exit,complete,problem,cancelled)
    }

    /** Dependency inventory lines (`aksara-doctor --dependencies`), with the same statuses. */
    fun inventory(lines:List<String>):List<Evidence> = lines.mapNotNull(::evidence)
}
