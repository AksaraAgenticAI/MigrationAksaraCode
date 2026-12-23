package my.aksara.nativeapp.feature.chat

import org.json.JSONArray

/** Retained media bytes/file receipts stay in RAM, never in chat history, logs or SharedPreferences. */
internal data class ActiveAttachment(
    val names: List<String>,
    val documentText: String,
    val documentName: String,
    val mediaJson: String,
    val receiptsJson: String,
    val sinceMs: Long,
    val retryUserId: String? = null,
    val sharingAuthorized: Boolean = false
) {
    val hasReceipts get() = JSONArray(receiptsJson).length() > 0
}
internal object AttachmentContinuity {
    const val FILE_RECEIPT_SAFE_MS = 2L * 60 * 60 * 1000 + 45L * 60 * 1000
    private val explicit = Regex("""(?i)\b(?:(?:lampiran|fail|file|attachment|dokumen|pdf|gambar|foto|imej|audio|lagu|video|rakaman|klip)\s+(?:tadi|itu|ini|ni|tersebut|sebelum ini|yang (?:aku|saya) (?:dah )?hantar)|(?:that|previous|uploaded)\s+(?:file|attachment|document|image|audio|video)|(?:file|attachment|document|image|audio|video)\s+(?:I sent|I uploaded))\b""")
    private val denyReuse = Regex("""(?i)\b(?:(?:tanpa|abaikan|jangan guna|jangan gunakan|jangan baca|jangan hantar)\s+(?:lampiran|fail|file|dokumen|pdf|gambar|audio|video)|(?:without|ignore|do not use|don't use)\s+(?:the |that |previous )?(?:file|attachment|document|image|audio|video))\b""")
    fun explicitReference(question:String,names:List<String>):Boolean =
        names.isNotEmpty() && !denyReuse.containsMatchIn(question) &&
            (names.any { it.isNotBlank() && question.contains(it,ignoreCase=true) } || explicit.containsMatchIn(question))

    /** The turn right after an upload continues with it in any wording; an older attachment is reopened only when
     * the user names it. The user can always decline ("tanpa lampiran", "without the file"). */
    fun shouldReuse(question:String,names:List<String>,immediate:Boolean):Boolean =
        !denyReuse.containsMatchIn(question) && (immediate || explicitReference(question,names))

    fun receiptValid(context: ActiveAttachment, nowMs: Long): Boolean =
        !context.hasReceipts || nowMs >= context.sinceMs &&
            nowMs - context.sinceMs < FILE_RECEIPT_SAFE_MS
    fun manifest(names: List<String>): String =
        names.take(4).joinToString(", ") { it.replace(Regex("""[\[\]]"""),"").replace(Regex("""\s+""")," ").trim().take(100) }
}
