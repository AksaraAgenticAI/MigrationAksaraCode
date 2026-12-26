package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.ApiFailure
import my.aksara.nativeapp.core.network.ChatFailurePolicy

/** What the user reads when a turn ends without a finished answer. */
internal object ChatTurnFailure {
    const val TIMED_OUT = "The response time limit was reached. Any partial text is kept; tap Retry if needed."
    const val STOPPED = "Generation stopped. Any partial text is kept."
    private val PUBLIC_HINT get() = appText(" For a general question that needs no history or memory, type /umum and then the question. Leave out personal details."," Untuk soalan umum yang tidak perlukan sejarah atau memori, taip /umum diikuti soalan. Jangan sertakan maklumat peribadi.")

    /** [mayAskPublicly]: nothing was answered yet and the turn is an ordinary question without a file. */
    fun message(error: Exception, mayAskPublicly: Boolean): String {
        val api = error as? ApiFailure
        val text = error.message.orEmpty()
        val refusedContext = text.contains("protected context", true) || text.contains("Gemini sahaja", true)
        val retry = ChatFailurePolicy.retrySeconds(api?.retryAfter)
        // The gateway already says what became of the text; the same thing is not said twice.
        val advice = if (text.contains("partial text is kept", true)) "" else " " + ChatFailurePolicy.recovery(api?.status)
        return (error.message ?: "The connection failed. Try again.") + advice +
            (if (mayAskPublicly && refusedContext) PUBLIC_HINT else "") +
            if (retry != null && retry > 0) " Retry after $retry seconds." else ""
    }
}
