package my.aksara.nativeapp.core.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.ArrayDeque

/**
 * In-memory, content-free telemetry for physical-device testing: connection timings and the
 * speech engine actually in use. It holds counts, durations and status words only, never prompts,
 * transcripts, audio or credentials, and it is dropped with the process.
 */
internal object RuntimeTelemetry {
    data class Speech(val requested:String="",val active:String="",val capture:String="",
        val fallbackReason:String="",val lastError:String="",val pace:String="",val at:Long=0L)

    private const val MAX_LINES = 60
    private val lines = ArrayDeque<String>()
    private val _chat = MutableStateFlow<List<String>>(emptyList())
    val chat: StateFlow<List<String>> = _chat
    private val _speech = MutableStateFlow(Speech())
    val speech: StateFlow<Speech> = _speech

    fun chatTiming(message: String, now: Long = System.currentTimeMillis()) {
        synchronized(lines) {
            lines.addLast(stamp(now) + " " + message.take(240))
            while (lines.size > MAX_LINES) lines.removeFirst()
            _chat.value = lines.toList()
        }
    }

    /** One line per speech lifecycle change; [fallbackReason] stays until the next session starts. */
    fun speechSession(requested: String, active: String, capture: String = "", fallbackReason: String = "") {
        _speech.value = Speech(requested, active, capture, fallbackReason, at = System.currentTimeMillis())
    }
    fun speechNote(reason: String) {
        _speech.value = _speech.value.copy(fallbackReason = reason, at = System.currentTimeMillis())
    }
    /** How long the built-in engine took for how much audio, so a slow phone can be told from a stuck one. */
    fun speechPace(audioMs: Long, tookMs: Long) { _speech.value = _speech.value.copy(pace = "${audioMs}ms of audio in ${tookMs}ms") }
    fun speechCapture(source: String) { _speech.value = _speech.value.copy(capture = source) }
    fun speechError(message: String) { _speech.value = _speech.value.copy(lastError = message.take(160), at = System.currentTimeMillis()) }

    private fun stamp(ms: Long): String {
        val s = (ms / 1000) % 86_400
        return "%02d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) + "Z"
    }

    fun report(): String = buildString {
        val speech = _speech.value
        append("Speech engine: requested=").append(speech.requested.ifBlank { "-" })
            .append(" active=").append(speech.active.ifBlank { "-" })
            .append(" capture=").append(speech.capture.ifBlank { "-" }).append('\n')
        if (speech.fallbackReason.isNotBlank()) append("Speech fallback: ").append(speech.fallbackReason).append('\n')
        if (speech.lastError.isNotBlank()) append("Speech last error: ").append(speech.lastError).append('\n')
        if (speech.pace.isNotBlank()) append("Built-in speech pace: ").append(speech.pace).append('\n')
        val recent = _chat.value.takeLast(30)
        if (recent.isEmpty()) append("Connection timings: none recorded yet\n")
        else { append("Connection timings (UTC, newest last):\n"); recent.forEach { append(it).append('\n') } }
    }
}
