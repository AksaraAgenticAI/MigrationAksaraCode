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
    data class Category(val name:String,val status:Status,val reason:String,val evidence:List<Evidence>)
    data class Report(val mode:Mode,val categories:List<Category>,val exit:Int,val complete:Boolean)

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

    fun parse(mode:Mode,lines:List<String>,exit:Int,complete:Boolean):Report {
        val sections=linkedMapOf<String,MutableList<Evidence>>()
        var current:String?=null
        for(line in lines) {
            if(line.startsWith("@section ")) { current=line.removePrefix("@section ").trim().takeIf{it in CATEGORIES}; continue }
            val section=current?:continue
            evidence(line)?.let{sections.getOrPut(section){mutableListOf()}.add(it)}
        }
        return Report(mode,CATEGORIES.map{summarize(it,sections[it].orEmpty())},exit,complete)
    }

    /** Dependency inventory lines (`aksara-doctor --dependencies`), with the same statuses. */
    fun inventory(lines:List<String>):List<Evidence> = lines.mapNotNull(::evidence)
}
