package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message

/**
 * Provider-bound conversation integrity. A user message belongs to the history only together with the completed
 * assistant answer that followed it. A failed, cancelled or interrupted turn stays visible on screen (and can be
 * retried), but it is never sent as an unanswered question: providers answer the first unanswered question they
 * see, so an orphaned failed turn made the next, unrelated message receive the previous question's answer.
 */
internal object ConversationTurns {
    private fun answered(row: Message) = row.role == "assistant" && !row.incomplete && row.text.isNotBlank()

    /** Complete user→assistant pairs in their original order; every unfinished turn is left out. */
    fun answeredPairs(rows: List<Message>): List<Message> {
        val out = ArrayList<Message>(rows.size)
        var i = 0
        while (i < rows.size) {
            val row = rows[i]
            if (row.role == "user") {
                val next = rows.getOrNull(i + 1)
                if (next != null && answered(next)) { out += row; out += next; i += 2; continue }
                i++ // unanswered: drop the question; an incomplete answer that follows is dropped below
                continue
            }
            // An assistant row without its question (for example a greeting or an archived recall) keeps its
            // existing meaning when it is complete; unfinished answers never enter provider history.
            if (answered(row)) out += row
            i++
        }
        return out
    }

    /**
     * Final guard on an already selected history (including relevance-ranked selections): never send a user
     * message that is not followed by an assistant message, so the current question is the only open one.
     */
    fun withoutOpenQuestions(rows: List<Message>): List<Message> =
        rows.filterIndexed { index, row -> row.role != "user" || rows.getOrNull(index + 1)?.role == "assistant" }
}
