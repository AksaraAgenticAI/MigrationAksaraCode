package my.aksara.nativeapp.core.linux

/**
 * The Doctor screen's health model, read from `aksara-doctor --health quick|full`.
 *
 * The guest script decides the category of every line (`@section NAME` headers) and the status of every probe
 * (`[STATUS] Label (required|optional): detail`); nothing here guesses either from words in a label. Only
 * evidence earns PASSED: a component that is merely installed, or a probe that was not run, never does.
 */
internal object CortexDoctorHealth {
    enum class Status(val label:String) {
        PASSED("Passed"), FAILED("Failed"), LIMITED("Limited"), NOT_TESTED("Not Tested"), NOT_INSTALLED("Not Installed")
    }
    enum class Mode(val label:String,val argument:String) { QUICK("Quick","quick"), FULL("Full","full") }

    data class Evidence(val status:Status,val label:String,val required:Boolean?,val detail:String)
    /** [finished]: the guest closed the section (`@end`), so its evidence is the whole of it. */
    data class Category(val name:String,val status:Status,val reason:String,val evidence:List<Evidence>,val finished:Boolean=true)
    /**
     * [complete] only when the guest closed every section and exited by itself with 0 (all passed) or 1 (it reported
     * a failure). Otherwise [problem] says why the run is incomplete: timed out, cancelled, could not start, or ended
     * early; the categories it did not finish are never Passed.
     */
    data class Report(val mode:Mode,val categories:List<Category>,val exit:Int,val complete:Boolean,val problem:String?=null)

    val CATEGORIES = listOf("Runtime","Developer Tools","Python Environment","Node Environment","Agent Dependencies","Network")

    fun command(mode:Mode) = listOf("bash","/usr/local/bin/aksara-doctor","--health",mode.argument)

    /** One probe line, or null for anything that is not one (headers, summaries, tool chatter). */
    fun evidence(line:String):Evidence? {
        if(!line.startsWith("[")) return null
        val close=line.indexOf(']')
        if(close<0) return null
        val tag=line.substring(1,close).trim()
        // "[FAIL 2]" (exit code) and "[MISSING/DEGRADED]" are the older tags of the same scripts.
        val status=when(tag.substringBefore(' ').takeIf{tag!="NOT INSTALLED"&&tag!="NOT TESTED"}?:tag) {
            "PASS" -> Status.PASSED
            "FAIL","MISSING/DEGRADED" -> Status.FAILED
            "DEGRADED","LIMITED" -> Status.LIMITED
            "NOT TESTED","FOUND" -> Status.NOT_TESTED
            "NOT INSTALLED","MISSING" -> Status.NOT_INSTALLED
            else -> return null
        }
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
        return Evidence(status,rest.trim(),required,detail.trim())
    }

    /**
     * Worst first: a failure; a required component that is not installed; a reduced capability; a component that
     * was not tested. Optional components that are not installed do not lower a category whose installed
     * components all passed, and a category with no evidence at all is Not Tested.
     */
    fun summarize(name:String,evidence:List<Evidence>):Category {
        fun first(status:Status,requiredOnly:Boolean=false)=evidence.firstOrNull{it.status==status&&(!requiredOnly||it.required==true)}
        val deciding=first(Status.FAILED)
            ?:first(Status.NOT_INSTALLED,requiredOnly=true)
            ?:first(Status.LIMITED)
            ?:first(Status.NOT_TESTED)
        return when {
            evidence.isEmpty() -> Category(name,Status.NOT_TESTED,"",evidence)
            deciding!=null -> Category(name,deciding.status,reason(deciding),evidence)
            evidence.all{it.status==Status.NOT_INSTALLED} -> Category(name,Status.NOT_INSTALLED,"",evidence)
            else -> Category(name,Status.PASSED,"",evidence)
        }
    }

    private fun reason(e:Evidence)=if(e.detail.isBlank()) e.label else e.label+": "+e.detail

    /**
     * [stopped] is set when the run did not end by itself (timeout, cancel, start failure); [running] while the guest
     * is still writing. A section without its `@end` keeps a failure it already showed, and is otherwise Not Tested:
     * checks that passed before the run stopped do not stand for the ones that never ran.
     */
    fun parse(mode:Mode,lines:List<String>,exit:Int,stopped:String?=null,running:Boolean=false):Report {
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
                else -> {
                    val passed=evidence.count{it.status==Status.PASSED}
                    Category(name,Status.NOT_TESTED,if(evidence.isEmpty()) "Not reached before the run stopped" else
                        "Stopped before this category finished; $passed of the checks it reached passed",evidence,finished=false)
                }
            }
        }
        val complete=!running&&stopped==null&&exit in 0..1&&ended.containsAll(CATEGORIES)
        val problem=when {
            running||complete -> null
            stopped!=null -> stopped
            exit !in 0..1 -> "Doctor exited with code $exit"+(lines.firstOrNull{it.isNotBlank()&&!it.startsWith("@")&&!it.startsWith("[")}?.let{": "+it.take(200)}?:"")
            else -> "Doctor output ended before every category finished"
        }
        return Report(mode,categories,exit,complete,problem)
    }

    /** Dependency inventory lines (`aksara-doctor --dependencies`), with the same statuses. */
    fun inventory(lines:List<String>):List<Evidence> = lines.mapNotNull(::evidence)
}
