package my.aksara.nativeapp.feature.chat

/**
 * Pure admission rules for a chat turn, extracted from ChatViewModel.send(). They look only at the
 * facts of the request, never at UI state, so each rule can be tested without a ViewModel. The first
 * failing rule wins, in the same order the inline checks always had.
 */
internal object TurnAdmission {
    data class Facts(
        val pluginContextBytes: Int,
        val pluginContextLimit: Int,
        val selectedSkillIds: List<String>,
        val skillIdValid: (String) -> Boolean,
        val hasPlugin: Boolean,
        val goalQuery: Boolean,
        val hasAttachment: Boolean,
        val hasUploads: Boolean,
        val nativeDeterministic: Boolean,
        val localOnly: Boolean,
        val localQuestionBlank: Boolean,
        val runtimeCommand: Boolean
    )

    /** User-facing rejection, or null when the turn may proceed. */
    fun rejection(f: Facts): String? = when {
        f.pluginContextBytes > f.pluginContextLimit -> "Gabungan plugin melebihi bajet konteks."
        f.selectedSkillIds.size > 128 || f.selectedSkillIds.distinct().size != f.selectedSkillIds.size ||
            f.selectedSkillIds.any { !f.skillIdValid(it) } || f.selectedSkillIds.isNotEmpty() && !f.hasPlugin ->
            "Invalid selected skill identity."
        f.goalQuery && (f.hasPlugin || f.hasAttachment) -> "Semak matlamat setempat tanpa lampiran atau plugin."
        f.nativeDeterministic && (f.hasPlugin || f.hasUploads) ->
            "Native execution requires local attachments, without plugins or cloud receipts."
        f.localOnly && !f.nativeDeterministic && (f.localQuestionBlank || f.hasPlugin || f.hasAttachment) ->
            "On-Device LLM currently supports text chat without attachments or plugins."
        f.hasPlugin && f.runtimeCommand -> "Buang plugin aktif sebelum menggunakan arahan runtime atau /umum."
        else -> null
    }
}
