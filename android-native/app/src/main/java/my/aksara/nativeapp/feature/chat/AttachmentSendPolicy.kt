package my.aksara.nativeapp.feature.chat

/** The input picker is category-specific; the reader still validates actual MIME and bytes. */
object AttachmentSendPolicy {
    enum class PickerRoute { Photos, Videos, Audio, Documents }

    fun pickerRoute(category: String): PickerRoute = when (category) {
        "Foto" -> PickerRoute.Photos
        "Video" -> PickerRoute.Videos
        "Audio" -> PickerRoute.Audio
        else -> PickerRoute.Documents
    }

    fun mimeTypes(category: String): Array<String> = when (category) {
        "Foto" -> arrayOf("image/*", "video/*")
        "Video" -> arrayOf("video/*")
        "Audio" -> arrayOf("audio/*")
        "Dokumen" -> arrayOf(
            "audio/*", "text/*", "application/pdf", "application/json",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/octet-stream"
        )
        else -> arrayOf("image/*", "video/*", "audio/*", "text/*", "application/pdf")
    }

    fun submissionText(draft: String, hasAttachments: Boolean): String {
        val typed = draft.trim()
        if (typed.isNotEmpty()) return typed
        return if (hasAttachments) "Sila analisis kandungan lampiran ini." else ""
    }
}
