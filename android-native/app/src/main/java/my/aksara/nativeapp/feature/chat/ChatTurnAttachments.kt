package my.aksara.nativeapp.feature.chat

import org.json.JSONArray

/** What the user sent together with the question of one turn. */
internal data class TurnInput(
    val documentText: String = "",
    val documentName: String = "",
    val media: JSONArray? = null,
    val uploadedFiles: JSONArray? = null,
    val attachmentNames: List<String> = emptyList(),
    val sharingAuthorized: Boolean = false,
) {
    val hasUploads get() = (uploadedFiles?.length() ?: 0) > 0
    val hasMediaOrUploads get() = (media?.length() ?: 0) > 0 || hasUploads
    val hasAttachment get() = documentText.isNotBlank() || attachmentNames.isNotEmpty() || hasMediaOrUploads
}

/** Decides which attachment a turn works with: the one just sent, the earlier one it refers to, or none. */
internal object ChatTurnAttachments {
    sealed interface Decision {
        data class Use(val attachment: ActiveAttachment?) : Decision
        /** The turn is about a file that can no longer be read. [forget] drops the expired receipt. */
        data class Reject(val message: String, val forget: Boolean) : Decision
    }

    const val RELOADED = "The earlier attachment is no longer available after the session was reloaded. Upload the original file again so the AI can read it."
    const val EXPIRED = "The Gemini Files receipt is about to expire. Upload the file again before continuing the analysis."
    private const val MARK = "[Lampiran: "

    fun decide(question: String, input: TurnInput, previous: List<my.aksara.nativeapp.core.storage.Message>,
        active: ActiveAttachment?, mayReuse: Boolean, nowMs: Long): Decision {
        if (input.hasAttachment) return Decision.Use(ActiveAttachment(
            names = input.attachmentNames, documentText = input.documentText, documentName = input.documentName,
            mediaJson = (input.media ?: JSONArray()).toString(), receiptsJson = (input.uploadedFiles ?: JSONArray()).toString(),
            sinceMs = nowMs, sharingAuthorized = input.sharingAuthorized))
        if (!mayReuse) return Decision.Use(null)
        if (active == null) {
            val names = previous.lastOrNull { it.role == "user" && it.text.contains(MARK) }
                ?.text?.substringAfter(MARK)?.substringBefore("]")?.split(", ").orEmpty()
            return if (AttachmentContinuity.explicitReference(question, names)) Decision.Reject(RELOADED, forget = false) else Decision.Use(null)
        }
        val immediate = previous.lastOrNull { it.role == "user" }?.text?.contains(MARK) == true
        if (!AttachmentContinuity.shouldReuse(question, active.names, immediate)) return Decision.Use(null)
        if (AttachmentContinuity.receiptValid(active, nowMs)) return Decision.Use(active)
        // Only a message that names the file needs it uploaded again; any other follow-up continues as ordinary chat.
        return if (AttachmentContinuity.explicitReference(question, active.names)) Decision.Reject(EXPIRED, forget = true) else Decision.Use(null)
    }

    /** The line appended to the stored question so a later turn, or a reloaded session, knows what was attached. */
    fun note(input: TurnInput): String = if (input.hasAttachment) "\n\n$MARK" + AttachmentContinuity.manifest(input.attachmentNames) + "]" else ""

    private val IMAGES = setOf("image/jpeg", "image/png", "image/webp")
    private val AUDIO = setOf("audio/mpeg", "audio/wav", "audio/x-wav", "audio/mp4", "audio/x-m4a", "audio/ogg", "audio/webm", "audio/flac")

    /** Only a user-selected inline file, not a document or cloud receipt, can be passed to a paid reference-media adapter. */
    fun isReferenceImage(attachment: ActiveAttachment?) = isSingleInline(attachment, IMAGES)
    fun isReferenceAudio(attachment: ActiveAttachment?) = isSingleInline(attachment, AUDIO)
    private fun isSingleInline(attachment: ActiveAttachment?, types: Set<String>): Boolean =
        attachment != null && attachment.documentText.isBlank() && attachment.receiptsJson == "[]" &&
            runCatching { JSONArray(attachment.mediaJson).let { it.length() == 1 && it.getJSONObject(0).optString("mimeType") in types } }.getOrDefault(false)
}
