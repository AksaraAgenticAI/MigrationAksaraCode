package my.aksara.engine.voice

/**
 * A process-local opt-in mode tag, not a device authorization. Each fresh VAD socket
 * gets its own speech IDs; nothing before enable, during a device answer, or from an
 * older socket may become an agent turn. The caller serializes these transitions with ASR.
 */
internal class VoiceHandsFreeAgentInput(val tag: String, val previousPushToTalk: Boolean) {
    private val started = mutableSetOf<String>()
    var claimed: Boolean = false
        private set

    val inProgress: Boolean get() = claimed || started.isNotEmpty()

    fun speechStarted(id: String): Boolean {
        if (claimed || id.isBlank()) return false
        started.add(id)
        return true
    }

    fun allowsFinal(id: String): Boolean = !claimed && id in started

    fun claim(): Boolean {
        if (claimed || started.isEmpty()) return false
        claimed = true
        return true
    }

    /** Only called after terminal answer audio is drained, or after a blank utterance. */
    fun nextUtterance() {
        started.clear()
        claimed = false
    }
}
