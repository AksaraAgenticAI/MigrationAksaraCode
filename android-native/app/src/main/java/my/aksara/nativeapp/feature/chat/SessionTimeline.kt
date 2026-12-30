package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message

/** Explicit session boundaries survive app restarts. Legacy flat archives stay intact as one session. */
private val sessionTitleWhitespace = Regex("\\s+")

data class ArchivedConversation(val startId: String, val messages: List<Message>) {
    val lastAt: Long get() = messages.lastOrNull()?.at ?: 0L
    val title: String get() = messages.firstOrNull { it.role == "user" && it.text.isNotBlank() }
        ?.text?.replace(sessionTitleWhitespace, " ")?.take(80) ?: when(messages.firstOrNull()?.model){"local-philosophy-quote"->"Words of Wisdom";DefaultPinnedChats.MODEL->messages.first().text;else->"Perbualan suara"}
}
fun groupSessions(archive: List<Message>, sessionStarts: List<String>): List<ArchivedConversation> {
    if (archive.isEmpty()) return emptyList()
    val starts = sessionStarts.toSet()
    val result = mutableListOf<ArchivedConversation>()
    var current = mutableListOf<Message>()
    fun flush() {
        if (current.isNotEmpty()) {
            result.add(ArchivedConversation(current.first().id, current.toList()))
            current = mutableListOf()
        }
    }
    archive.forEach { message ->
        if (message.id in starts && current.isNotEmpty()) flush()
        current.add(message)
    }
    flush()
    return result
}

/** Exact archive grouping, reused across updates to the live reply. The
 * caller caches this only while the immutable archive and boundaries agree. */
internal class ConversationArchiveProjection(archive: List<Message>, starts: List<String>) {
    val latestFirst = groupSessions(archive, starts).asReversed()
    fun contains(id: String?): Boolean = id != null && latestFirst.any { session -> session.messages.any { it.id == id } }
    fun withVisible(current: List<Message>, alreadySaved: Boolean): List<ArchivedConversation> =
        if (current.isNotEmpty() && !alreadySaved) listOf(ArchivedConversation(current.first().id, current)) + latestFirst
        else latestFirst
}
