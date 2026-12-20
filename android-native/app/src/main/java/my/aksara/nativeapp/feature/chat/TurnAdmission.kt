package my.aksara.nativeapp.feature.chat

/**
 * Pure admission rules for a chat turn, extracted from ChatViewModel.send(). They look only at the
 * facts of the request, never at UI state, so each rule can be tested without a ViewModel. The first
 * failing rule wins, in the same order the inline checks always had.
 */
internal object TurnAdmission {
    data class Facts(
        val hasAttachment: Boolean,
        val hasUploads: Boolean,
        val nativeDeterministic: Boolean,
        val localOnly: Boolean,
        val localQuestionBlank: Boolean
    )

    /** User-facing rejection, or null when the turn may proceed. */
    fun rejection(f: Facts): String? = when {
        f.nativeDeterministic && f.hasUploads ->
            "Native execution requires local attachments, without cloud receipts."
        f.localOnly && !f.nativeDeterministic && (f.localQuestionBlank || f.hasAttachment) ->
            "On-Device LLM currently supports text chat without attachments."
        else -> null
    }
}
