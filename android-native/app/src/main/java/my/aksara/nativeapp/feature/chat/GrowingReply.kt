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
            for (index in 0 until last) if (before[index] !== after[index] && before[index] != after[index]) return false
            if (!onlyWords(before[last], after[last])) return false
        }
        return a == b.copy(messages = before)
    }
    private fun onlyWords(a: Message, b: Message): Boolean = a == b ||
        (a.incomplete && b.incomplete && a.text.isBlank() == b.text.isBlank() && a == b.copy(text = a.text))
}

/** The reply [id] with all its words so far, while it is the last message. */
internal fun growingReply(state: ChatState, id: String): Message? = state.messages.lastOrNull()?.takeIf { it.id == id }
