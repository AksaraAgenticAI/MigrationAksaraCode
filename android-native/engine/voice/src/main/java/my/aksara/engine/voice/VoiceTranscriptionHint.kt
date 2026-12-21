package my.aksara.engine.voice

import org.json.JSONArray
import org.json.JSONObject

/**
 * Input-transcription language hint for Gemini Live, derived only from the user's explicit spoken-language
 * preference (never from transcript content). Malay and English are both hinted so natural code-switching
 * is not forced into one language; "auto" sends no hint and keeps provider language identification.
 *
 * The field is documented for Live transcription; acceptance by every conversational Live model is not
 * guaranteed, so a setup rejection before `setupComplete` drops the hint once and reconnects without it.
 */
object VoiceTranscriptionHint {
    fun languageCodes(preference: String): List<String> = when (preference) {
        "ms-MY" -> listOf("ms-MY", "en-US")
        "en" -> listOf("en-US", "ms-MY")
        else -> emptyList()
    }

    fun config(codes: List<String>, rejected: Boolean): JSONObject =
        if (codes.isEmpty() || rejected) JSONObject()
        else JSONObject().put("languageCodes", JSONArray(codes))

    /** A pre-setup rejection while the hint was on the wire is attributed to the hint first: bounded, once. */
    fun rejectedBySetup(ready: Boolean, hintSent: Boolean, alreadyRejected: Boolean, closeOrStatus: Int): Boolean =
        !ready && hintSent && !alreadyRejected && closeOrStatus in setOf(400, 1007)
}
