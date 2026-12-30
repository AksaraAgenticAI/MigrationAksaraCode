package my.aksara.engine.voice

/** A fresh manual ASR session for one deliberate hold/release; not an agent authorization. */
enum class VoiceOneShotPhase { PREPARING, READY, HOLDING, TRANSCRIBING, ANSWERING }

/** Caller serializes this with the ASR socket and capture generation. No audio/goal is retained here. */
internal class VoiceOneShotInput(val tag: String, val previousPushToTalk: Boolean) {
    var phase: VoiceOneShotPhase = VoiceOneShotPhase.PREPARING
        private set

    fun ready() = advance(VoiceOneShotPhase.PREPARING, VoiceOneShotPhase.READY)
    fun begin() = advance(VoiceOneShotPhase.READY, VoiceOneShotPhase.HOLDING)
    fun commit() = advance(VoiceOneShotPhase.HOLDING, VoiceOneShotPhase.TRANSCRIBING)
    private var itemId: String? = null
    // A fresh manual socket admits one commit. Older providers may send final before ACK;
    // when an ACK exists, the final must match that exact item.
    fun acknowledge(id: String): Boolean {
        if (phase != VoiceOneShotPhase.TRANSCRIBING || id.isBlank() || itemId?.let { it != id } == true) return false
        itemId = id
        return true
    }

    fun allowsFinal(id: String): Boolean =
        phase == VoiceOneShotPhase.TRANSCRIBING && id.isNotBlank() && (itemId == null || itemId == id)

    fun claim() = advance(VoiceOneShotPhase.TRANSCRIBING, VoiceOneShotPhase.ANSWERING)

    private fun advance(expected: VoiceOneShotPhase, next: VoiceOneShotPhase): Boolean {
        if (phase != expected) return false
        phase = next
        return true
    }
}
