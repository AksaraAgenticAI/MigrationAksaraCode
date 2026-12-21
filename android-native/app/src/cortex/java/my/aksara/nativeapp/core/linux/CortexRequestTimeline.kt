package my.aksara.nativeapp.core.linux

/**
 * Measured timeline of one agent request, for finding where a slow request spends its time. Each mark records
 * the first time a phase is reached, in milliseconds since dispatch, from a monotonic clock. Nothing is
 * estimated: a phase that did not happen is absent. Prompts, replies and tool payloads are never recorded.
 */
internal class CortexRequestTimeline(private val clock:()->Long) {
    private val origin=clock()
    private val marks=LinkedHashMap<String,Long>()

    @Synchronized fun mark(phase:String){ if(phase !in marks) marks[phase]=(clock()-origin).coerceAtLeast(0L) }

    /** Engine events that open a phase: first event, engine/session start, first reply text, first tool, result. */
    fun event(type:String){
        mark("first_event")
        when(type){
            "start"->mark("engine_start")
            "text"->mark("first_text")
            "tool"->mark("first_tool")
            "approval"->mark("first_approval")
            "result"->mark("result")
        }
    }

    /** One journal line, cumulative per phase plus the largest gap between consecutive phases. */
    @Synchronized fun summary(operation:String,exit:Int?):String {
        val ordered=marks.entries.sortedBy{it.value}
        val gap=ordered.zipWithNext{a,b->b.key to b.value-a.value}.maxByOrNull{it.second}
        return buildString {
            append("timing op=").append(operation)
            exit?.let{append(" exit=").append(it)}
            ordered.forEach{append(' ').append(it.key).append('=').append(it.value).append("ms")}
            gap?.let{append(" longest_gap=").append(it.first).append(':').append(it.second).append("ms")}
        }
    }
}
