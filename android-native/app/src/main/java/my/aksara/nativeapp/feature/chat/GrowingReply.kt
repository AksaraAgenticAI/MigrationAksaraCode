package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.SnapshotMutationPolicy
import my.aksara.nativeapp.core.storage.Message

/**
 * Two states are the same for the screen when only the reply that is being written has more words. The first word still
 * counts, because the screen shows then that the wait is over.
 */
internal object SameButForWords : SnapshotMutationPolicy<ChatState> {
    override fun equivalent(a: ChatState, b: ChatState): Boolean {
        if (a === b) return true
        val before = a.messages; val after = b.messages
        if (before !== after) {
            if (before.size != after.size || before.isEmpty()) return false
            val last = before.lastIndex
            // Stream snapshots own one immutable history prefix. No history walk for a
            // word-only update; arbitrary replacements still receive the full comparison.
            if (!(before is StreamingMessageList && after is StreamingMessageList && before.sharesHistory(after))) {
                for (index in 0 until last) if (before[index] !== after[index] && before[index] != after[index]) return false
            }
            if (!onlyWords(before[last], after[last])) return false
        }
        return a == b.copy(messages = before)
    }
    private fun onlyWords(a: Message, b: Message): Boolean = a == b ||
        (a.incomplete && b.incomplete && a.text.isBlank() == b.text.isBlank() && a == b.copy(text = a.text))
}

/** The reply [id] with all its words so far, while it is the last message. */
internal fun growingReply(state: ChatState, id: String): Message? = state.messages.lastOrNull()?.takeIf { it.id == id }

/** Immutable List snapshot with an owned, shared history and one replaceable tail.
 * Old snapshots remain valid even after another delta, and never retain a chain
 * of prior reply strings. Ordinary List equality remains valid for persistence,
 * Compose and reducers that replace or edit messages independently.
 */
internal class StreamingMessageList private constructor(
    private val history: List<Message>,
    private val tail: Message
) : AbstractList<Message>(), RandomAccess {
    override val size: Int get() = history.size + 1
    override fun get(index: Int): Message = if (index == history.size) tail else history[index]
    fun sharesHistory(other: StreamingMessageList): Boolean = history === other.history
    fun withTail(next: Message): StreamingMessageList = StreamingMessageList(history,next)
    override fun equals(other: Any?): Boolean =
        this === other || if (other is StreamingMessageList && sharesHistory(other)) tail == other.tail else super.equals(other)
    override fun hashCode(): Int = super.hashCode()

    companion object {
        fun replacingTail(messages: List<Message>, next: Message): StreamingMessageList =
            if (messages is StreamingMessageList) messages.withTail(next)
            else StreamingMessageList(messages.dropLast(1),next)
    }
}

/** Only the active last-message case is optimized. Any external session edit
 * or non-tail delivery keeps the same ordinary snapshot behavior. */
internal fun appendStreamingText(messages: List<Message>, index: Int, slice: String): List<Message> {
    val previous = messages[index]
    val next = previous.copy(text = previous.text + slice)
    return if (index == messages.lastIndex) StreamingMessageList.replacingTail(messages,next)
    else messages.toMutableList().apply { this[index] = next }
}
