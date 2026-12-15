package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.ThoughtEntry
import org.json.JSONArray
import org.json.JSONObject

/**
 * Bounded Android request serialization for both legacy and dedicated native routes.
 * The native route preserves local context selection and applies NativeRequestPolicy.
 * No arbitrary client-supplied system instructions or credentials.
 */
internal object WebBrainBridge {
    private fun safeHistory(rows: List<Message>): JSONArray = JSONArray().apply {
        LocalChatRoute.cloudSafeHistory(rows).forEach { put(JSONObject().put("role", it.role).put("content", it.text)) }
    }

    internal fun ambientHistory(recent:List<Message>,opening:String,maxChars:Int,maxTurns:Int):List<Message> {
        val text=opening.trim().take(1200)
        if(text.isBlank())return recent
        val note="[Aksara opening visible before this reply; context only]\n"+text
        val last=recent.lastOrNull()
        val used=recent.sumOf{it.text.length}
        // Do not evict selected history or exceed the existing BYOK transport budget.
        if(used+note.length+2>maxChars)return recent
        if(last?.role=="assistant")return recent.dropLast(1)+last.copy(text=last.text+"\n\n"+note)
        if(recent.size>=maxTurns)return recent
        return recent+Message("ambient-request-only","assistant",note)
    }

    fun summaryPayload(completed: List<Message>, summary: String): JSONObject =
        JSONObject().put("summarize", true)
            .put("summary", summary.take(4000))
            // Private conversation must never be sent to backup providers without consent.
            .put("contextFallback", false)
            .put("history", safeHistory(completed.filter { !it.incomplete &&
                it.role in setOf("user", "assistant") && it.text.isNotBlank() }.takeLast(24).map{ row -> if(row.text.length<=4800)row else row.copy(text=row.text.take(3000)+"\n[... dipendekkan ...]\n"+row.text.takeLast(1700)) }))

    fun chatPayload(
        question: String,
        completed: List<Message>,
        thoughtMode: String,
        summary: String,
        memoryEnabled: Boolean,
        memoryNotes: String,
        thoughtLedger: List<ThoughtEntry>,
        documentText: String = "",
        documentName: String = "",
        media: JSONArray? = null,
        fileUploads: JSONArray? = null,
        learningLedger: my.aksara.nativeapp.core.storage.LearningLedger? = null,
        semanticTopics:List<String> = emptyList(),
        historyAlreadySelected:Boolean = false,
        skillContext:String = "",
        personalContextLimits:my.aksara.nativeapp.core.network.PersonalContextBudget.Limits? = null,
        ambientReply:String="",
        semanticFactTopics:List<String> = emptyList()
    ): JSONObject {
        require(skillContext.toByteArray(Charsets.UTF_8).size <= OfficialSkillLibrary.MAX_CONTEXT_BYTES)
        // UnifiedContextEngine has already applied relevance, ordering and the
        // transport budget; never rerank its semantic/graph selections.
        val recent = if (historyAlreadySelected) {
            require(completed.size <= (personalContextLimits?.turns ?: 24) && completed.sumOf { it.text.length } <= (personalContextLimits?.chars ?: 60_000))
            require(completed.all { !it.incomplete && it.role in setOf("user", "assistant") && it.text.isNotBlank() })
            completed
        } else ContextPolicy.selectHistory(completed, question,personalContextLimits?.chars ?: NativeMemoryIntegrity.memoryBudget(question,completed.size),personalContextLimits?.turns ?: 24)
        // The original question remains authoritative for intent, search and memory selection.
        // Attach only the visible greeting as request-local assistant context, never to ChatState.
        val transportHistory = ambientHistory(recent,ambientReply,
            personalContextLimits?.chars ?: 60_000,personalContextLimits?.turns ?: 24)
        // Allocate selected memory before history, not only what history leaves.
        val memoryRoom=personalContextLimits?.let{(it.chars-question.length).coerceAtLeast(0)}
        val notes = ContextPolicy.selectMemory(memoryNotes, question, learningLedger, semanticTopics, enabled = memoryEnabled,semanticFactTopics=semanticFactTopics,availableChars=memoryRoom)
        val boundedHistory=personalContextLimits?.let{limit->
            val room=(limit.chars-question.length-notes.length).coerceAtLeast(0)
            if(transportHistory.sumOf{it.text.length}<=room)transportHistory else {
                var used=0
                transportHistory.asReversed().takeWhile{row->
                    if(used+row.text.length>room)false else {used+=row.text.length;true}
                }.asReversed().dropWhile{it.role!="user"}
            }
        }?:transportHistory
        val serializedHistory = safeHistory(boundedHistory)
        // Fixed modes ignore history. Adaptive mode uses the pre-greeting history;
        // reuse its already filtered JSON only when the same list is transported.
        val modeHistory = if(thoughtMode!="adaptive") null
            else if(transportHistory === recent) serializedHistory else safeHistory(recent)
        val result = JSONObject()
            // Preserve the on-screen user turn; opt-in writing stages affect only inference.
            .put("question", WritingWorkflow.forInference(question))
            .put("history", serializedHistory)
            .put("thoughtMode", my.aksara.nativeapp.core.network.NativeCognitivePlan.resolveMode(thoughtMode,question,modeHistory))
            .put("contextFallback", false)
            .put("mediaFallback", false)
            .put("summary", if(memoryEnabled)summary.take(4000) else "")
            .put("memoryNotes", notes)
            .put("thoughtLedger", JSONArray().apply {
                if(memoryEnabled)thoughtLedger.takeLast(8).forEach { entry ->
                    val idea = entry.idea.trim().take(170)
                    if (idea.isNotBlank()) put(JSONObject()
                        .put("idea", idea).put("status", entry.status.take(35)))
                }
            })
            .put("documentText", documentText)
            .put("documentName", documentName.take(200))
            .put("media", media?.takeIf { it.length() > 0 } ?: JSONObject.NULL)
            .put("fileUploads", fileUploads?.takeIf { it.length() > 0 } ?: JSONObject.NULL)
        if (skillContext.isNotBlank()) result.put("skillContext", skillContext)
        require(result.toString().toByteArray(Charsets.UTF_8).size <= 5_350_000) {
            "Jumlah mesej, sejarah dan lampiran melebihi had API 5.35 MB."
        }
        return result
    }
}
