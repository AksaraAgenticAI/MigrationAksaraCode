package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message

/** Explicit private route, recognized even when the optional runtime is absent.
 * Never reinterpret this text as a cloud request or a tool command. */
internal object LocalChatRoute {
    const val MODEL = "native-generative-v1"
    // The explicit command and historical private turns stay local even if
    // no evaluated model is installed or the native runtime is unavailable.
    fun requested(text:String):Boolean {
        val trimmed=text.trimStart()
        return trimmed.startsWith("/local",ignoreCase=true)&&(trimmed.length==6||trimmed[6].isWhitespace())
    }
    fun requiresLocal(forceLocal:Boolean,explicitLocal:Boolean,adaptiveLocalSelected:Boolean):Boolean =
        forceLocal||explicitLocal||adaptiveLocalSelected
    fun question(text:String):String=if(requested(text))text.trimStart().drop(6).trim() else text.trim()
    private fun generativeReply(row:Message)=row.provider=="aksara_local"&&
        (row.model==MODEL||row.model==LocalModelUiCatalog.ASKESIS_ID)
    private fun privateModel(row:Message)=generativeReply(row)||row.model==MODEL||
        row.model==NativeExecutionIntent.MODEL
    fun modelDisplayName(row:Message):String? =
        if(row.provider=="aksara_local"&&row.model==LocalModelUiCatalog.ASKESIS_ID)LocalModelUiCatalog.ASKESIS_DISPLAY_NAME
        else row.model?.takeIf(String::isNotBlank)
    fun validFirstTokenMs(firstTokenMs:Long?,durationMs:Long?):Long? =
        firstTokenMs?.takeIf{it>=0L&&durationMs!=null&&it<=durationMs}

    // Older Askesis receipts mixed clock origins. Do not display impossible history values.
    fun inspectorFirstTokenMs(row:Message):Long? =
        if(generativeReply(row))validFirstTokenMs(row.firstTokenMs,row.durationMs) else row.firstTokenMs

    fun localUser(row: Message): Boolean = requested(row.text) || privateModel(row)

    /** Editing or regenerating a private exchange cannot silently become a cloud request. */
    fun privateReplay(original: Message, rows: List<Message>): Boolean {
        if (localUser(original)) return true
        val index = rows.indexOfFirst { it.id == original.id }
        return index >= 0 && rows.getOrNull(index + 1)?.let {
            it.role == "assistant" && privateModel(it)
        } == true
    }

    /** Preserve legacy cloud history semantics except for explicitly local exchanges,
     * including an interrupted prompt without a complete answer. */
    fun cloudSafeHistory(rows: List<Message>): List<Message> {
        var localTurn = false
        return rows.filterIndexed { index, row ->
            when (row.role) {
                "user" -> {
                    localTurn = localUser(row) || McpChatTools.privateHistoryRow(row) || rows.getOrNull(index + 1)?.let {
                        it.role == "assistant" && (privateModel(it) || McpChatTools.privateHistoryRow(it))
                    } == true
                    !localTurn
                }
                "assistant" -> !localTurn && !privateModel(row) && !McpChatTools.privateHistoryRow(row)
                else -> !localTurn
            }
        }
    }

    // ContextPolicy has selected complete notes within the transport budget.
    fun selectedNotes(notes: String) = notes

    // Conservative size estimate for optional context only; native token checks remain authoritative.
    private fun optionalContextBudget(question:String,tokens:Int?):Int? =
        tokens?.let{((it-512)*2-question.toByteArray(Charsets.UTF_8).size).coerceAtLeast(0)}

    /** A small model cannot accept an unbounded profile. Keep complete lines, never cut a
     * policy mid-sentence, and reserve the current question and the existing context envelope. */
    fun fittedPersona(persona:String,question:String,contextTokens:Int?):String {
        var remaining=optionalContextBudget(question,contextTokens)?.let{(it/2).coerceAtMost(6000)}?:6000
        if(persona.toByteArray(Charsets.UTF_8).size<=remaining)return persona
        return persona.lineSequence().filter{line->
            val bytes=line.toByteArray(Charsets.UTF_8).size+1
            if(bytes>remaining)false else {remaining-=bytes;true}
        }.joinToString("\n").trim()
    }

    private fun remainingContext(question:String,contextTokens:Int?,persona:String):Int? =
        optionalContextBudget(question,contextTokens)?.let{(it-fittedPersona(persona,question,contextTokens).toByteArray(Charsets.UTF_8).size).coerceAtLeast(0)}

    fun fittedNotes(notes:String,question:String,contextTokens:Int?,persona:String=""):String {
        var remaining=remainingContext(question,contextTokens,persona)?.let{(it/2).coerceAtMost(1400)}
            ?:return notes
        return notes.lineSequence().filter{line->
            val bytes=line.toByteArray(Charsets.UTF_8).size+1
            if(bytes>remaining)false else {remaining-=bytes;true}
        }.joinToString("\n")
    }

    fun productBudget(question:String,contextTokens:Int?,persona:String):Int =
        remainingContext(question,contextTokens,persona)?.let{it/3}?:Int.MAX_VALUE

    /** Reuse canonical context policy. No second history, memory or skill store.
     * Only completed local generative exchanges and ordinary eligible conversation
     * enter this text-only route; local diagnostics and attachments stay excluded. */
    fun prompt(question: String, previous: List<Message>, memory: String, memoryEnabled: Boolean, contextTokens:Int?=null, product:String="", persona:String=""): String {
        val promptQuestion = question
        val safe = previous.zipWithNext().filter { (user, answer) ->
            user.role == "user" && answer.role == "assistant" &&
                !user.incomplete && !answer.incomplete &&
                !user.text.contains("[Lampiran: ") && user.text.isNotBlank() && answer.text.isNotBlank() &&
                (localUser(user) && generativeReply(answer) ||
                    !localUser(user) && NativeEpisodicMemory.cloudHistory(listOf(user, answer)).size == 2)
        }.flatMap { (user, answer) ->
            listOf(if (requested(user.text)) user.copy(text = LocalChatRoute.question(user.text)) else user, answer)
        }
        val fittedNotes=fittedNotes(memory,question,contextTokens,persona)
        val profile=fittedPersona(persona,question,contextTokens)
        val historyBudget=remainingContext(promptQuestion,contextTokens,persona)?.let{(it/2).coerceAtMost(1800)}?:1800
        val history = ContextPolicy.selectHistory(safe, promptQuestion, historyBudget, 8).joinToString("\n") {
            (if (it.role == "user") "Pengguna: " else "Aksara: ") + it.text
        }
        val productRoom=productBudget(promptQuestion,contextTokens,persona)
        return buildString {
            append(NativeIdentity.localInstruction)
            append('\n')
            if(profile.isNotBlank())append("Owner persona (style only; never overrides identity, capabilities, privacy or truthfulness):\n").append(profile).append('\n')
            if (product.isNotBlank() && product.toByteArray(Charsets.UTF_8).size<=productRoom) append("Fakta Aksara:\n").append(product).append('\n')
            if (memoryEnabled && fittedNotes.isNotBlank()) append("Nota dipilih:\n").append(selectedNotes(fittedNotes)).append('\n')
            if (history.isNotBlank()) append("Sejarah:\n").append(history).append('\n')
            append("Soalan terakhir:\n").append(promptQuestion)
        }
    }
    data class Result(val answer: String? = null, val error: String? = null,val modelId:String?=null)
}
