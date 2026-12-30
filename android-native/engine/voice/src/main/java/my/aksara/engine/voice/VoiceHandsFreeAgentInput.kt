package my.aksara.engine.voice

import java.util.Locale

/** Per-mode VAD admission and per-utterance ownership; caller serializes with the ASR socket. */
internal class VoiceHandsFreeAgentInput(val tag: String, val previousPushToTalk: Boolean) {
    private val started = linkedSetOf<String>()
    private val retired = hashSetOf<String>()
    private var inputOpen = true
    private var audioAdmitted = false
    private var blocked = false
    private var serial = 0L
    private var echoCandidate = false
    private var echoReference = ""
    private var interruptedTurnId: String? = null
    var activeTurnId: String? = null
        private set
    val claimed get() = activeTurnId != null
    val inProgress get() = claimed || started.isNotEmpty()
    var parkAfterReceipt = false

    /** Actual locally forwarded PCM, not an unsolicited server event, enters this listening window. */
    fun audioForwarded() { if (inputOpen && !blocked) audioAdmitted = true }

    fun speechStarted(id: String, duringPlayback: Boolean = false): Boolean {
        if (id.isBlank() || id in retired || id in started) return false
        if (!inputOpen || blocked || !audioAdmitted) {
            retireSpeech(id)
            return false
        }
        started.add(id)
        // Native drain is not acoustic silence. Keep the previous local receipt as
        // an exact echo reference until the next distinct goal is actually admitted.
        echoCandidate = echoCandidate || duringPlayback || echoReference.isNotBlank()
        return true
    }

    fun retireSpeech(id: String) {
        if (id.isNotBlank()) retired.add(id)
        started.remove(id)
    }

    fun allowsFinal(id: String): Boolean {
        if (inputOpen && !blocked && id in started) return true
        // An orphan/unsafe final must not later become eligible via a delayed start.
        retireSpeech(id)
        return false
    }

    /** Exact previous utterance token; a later interrupt must never cancel a newer owner. */
    fun revokeActiveTurn(): String? = activeTurnId.also {
        if (it != null) interruptedTurnId = it
        activeTurnId = null
    }
    fun takeInterruptedTurn(): String? = interruptedTurnId.also { interruptedTurnId = null }

    fun claimTurnId(): String? {
        if (!inputOpen || blocked || started.isEmpty() || activeTurnId != null) return null
        retired.addAll(started)
        started.clear()
        inputOpen = false
        audioAdmitted = false
        echoCandidate = false
        echoReference = ""
        parkAfterReceipt = false
        return "$tag:${++serial}".also { activeTurnId = it }
    }
    fun claim(): Boolean = claimTurnId() != null

    /** Continue listening for a new utterance while the admitted turn plans/acts/verifies/speaks. */
    fun openInterruptionWindow() { inputOpen = true; audioAdmitted = false }

    fun recordSpokenReceipt(text: String) { echoReference = normalize(text) }

    /** Conservative exact echo suppression supplements native AEC/route evidence; not speaker ID. */
    fun isPlaybackEcho(transcript: String): Boolean {
        val normalized = normalize(transcript)
        return echoCandidate && normalized.isNotBlank() && echoReference.isNotBlank() &&
            (echoReference.contains(normalized) || normalized.contains(echoReference))
    }

    fun rejectStarted() {
        retired.addAll(started)
        started.clear()
        audioAdmitted = false
        echoCandidate = false
    }

    fun blockCapture(): Boolean {
        if (blocked) return false
        blocked = true
        rejectStarted()
        return true
    }
    fun unblockCapture() { if (blocked) { blocked = false; audioAdmitted = false } }

    /** Socket epoch changed; old event callbacks are separately rejected by LiveVoiceClient. */
    fun newSocket() {
        started.clear()
        retired.clear()
        inputOpen = true
        blocked = false
        audioAdmitted = false
        echoCandidate = false
    }

    fun nextUtterance() {
        activeTurnId = null
        interruptedTurnId = null
        rejectStarted()
        inputOpen = true
        // Preserve the last spoken reference across native playback-head drain.
        // claimTurnId clears it once an unrelated, valid next goal is admitted.
        parkAfterReceipt = false
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
}
