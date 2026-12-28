package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SavedConversationContext

/** One saved entry before and after. A blank [before] is a new entry, a blank [after] a deleted one. */
internal data class MemoryRowChange(val topic: String, val before: String, val after: String)

internal object MemoryChange {
    fun rows(before: String, after: String): List<MemoryRowChange> {
        fun entries(notes: String) = NativeMemoryIntegrity.consolidate(notes).lines().filter { it.isNotBlank() }
        val old = entries(before)
        val new = entries(after)
        val gone = old.filterNot { it in new }.toMutableList()
        fun key(line: String) = line.substringBefore("] ") to NativeMemoryIntegrity.topicKey(line.substringBefore(" => ").substringAfter("] "))
        fun topic(line: String) = line.substringBefore(" => ").substringAfter("] ").trim()
        fun value(line: String) = line.substringAfter(" => ").trim()
        val changed = new.filterNot { it in old }.map { line ->
            val earlier = gone.firstOrNull { key(it) == key(line) }?.also(gone::remove)
            MemoryRowChange(topic(earlier ?: line), earlier?.let(::value).orEmpty(), value(line))
        }
        return changed + gone.map { MemoryRowChange(topic(it), value(it), "") }
    }

    /** What is in memory because of this very message. */
    fun savedFrom(context: SavedConversationContext, messageId: String): List<MemoryRowChange> {
        val topics = context.learning.factStamps.filter { !it.forgotten && it.sourceMessageId == messageId }.map { NativeMemoryIntegrity.topicKey(it.topic) }
        return context.memoryNotes.lines().filter { line -> NativeMemoryIntegrity.revisionTopic(line)?.let { NativeMemoryIntegrity.topicKey(it) in topics } == true }
            .map { MemoryRowChange(it.substringBefore(" => ").substringAfter("] "), "", it.substringAfter(" => ")) }
    }

    fun tool(rows: List<MemoryRowChange>) = when {
        rows.any { it.after.isBlank() } -> "memory.delete"
        rows.any { it.before.isNotBlank() } -> "memory.replace"
        else -> "memory.add"
    }

    /** Exactly what is about to change, for the owner to agree to. */
    fun question(rows: List<MemoryRowChange>, label: (String, String) -> String) = rows.joinToString("\n") {
        when {
            it.after.isBlank() -> label("Delete", "Padam") + " " + it.topic + ": " + it.before
            it.before.isBlank() -> label("Add", "Tambah") + " " + it.topic + ": " + it.after
            else -> it.topic + ": " + it.before + " → " + it.after
        }
    }

    /** What was written, after it was read back from storage. */
    fun receipt(rows: List<MemoryRowChange>, label: (String, String) -> String) = rows.joinToString("\n") {
        when {
            it.after.isBlank() -> label("Memory deleted: ", "Memori dipadam: ") + it.topic + ": " + it.before
            it.before.isBlank() -> label("Memory saved: ", "Memori disimpan: ") + it.topic + ": " + it.after
            else -> label("Memory updated: ", "Memori dikemas kini: ") + it.topic + ": " + it.after + " (" + label("before", "sebelum ini") + ": " + it.before + ")"
        }
    }
}

/** The native receipt after a model's answer, unless the app itself wrote it there. The same words from a model
 * are no receipt. Only a stored change counts as an observation. */
internal fun Message.withMemoryReceipt(receipt: String, saved: List<MemoryRowChange>?): Message = if (provider == "aksara_local" && receipt in text) this else copy(
    text = listOf(text.trimEnd(), receipt.lines().joinToString("\n") { "_${it}_" }).filter { it.isNotBlank() }.joinToString("\n\n"),
    toolsUsed = (toolsUsed + listOfNotNull(saved?.let(MemoryChange::tool))).distinct(),
    researchStatus = if (saved != null && researchStatus in setOf(null, "", "not_requested")) "native_observation" else researchStatus,
)

/**
 * The one way a message changes what is already known about the owner. That the words are the owner's says where a value
 * comes from, not which entry it belongs to nor that the owner wants it: "jangan lupakan Kucing" names the entry too.
 * So whatever the app cannot read from the message by itself is shown to the owner, entry by entry, before it is written.
 */
internal class OwnerMemoryChange(
    private val current: () -> SavedConversationContext,
    private val confirm: suspend (List<MemoryRowChange>) -> Boolean,
    private val commit: suspend (SavedConversationContext, SavedConversationContext) -> Unit,
) {
    sealed interface Outcome {
        data class Saved(val rows: List<MemoryRowChange>, val before: String, val after: String) : Outcome
        data object Same : Outcome
        data object Declined : Outcome
        data object Failed : Outcome
    }

    suspend fun apply(seen: String, learned: String, question: String, at: Long, sourceId: String, revision: String): Outcome {
        val rows = MemoryChange.rows(seen, learned)
        if (rows.isEmpty()) return Outcome.Same
        val agreed = AksaraMemoryProfile.evident(seen, question, learned) || confirm(rows)
        val old = current()
        // The question may have stood for a while. It was about these notes and no others.
        if (!old.memoryEnabled || old.memoryNotes != seen) return Outcome.Failed
        // A refused change is not brought back later by the background reading of the same message.
        fun settled(context: SavedConversationContext) = context.copy(learning = context.learning.copy(pendingMemorySources = context.learning.pendingMemorySources - sourceId))
        val next = if (!agreed) settled(old)
            else settled(AksaraContinuousLearning.sync(AksaraContinuousLearning.stampFactChanges(old, learned, at, sourceId, revision), "owner"))
        try { if (next != old) withContext(NonCancellable) { commit(old, next) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { return if (agreed) Outcome.Failed else Outcome.Declined }
        return if (agreed) Outcome.Saved(rows, seen, next.memoryNotes) else Outcome.Declined
    }
}

/** What an answer says about memory: [saved] only when it was stored. */
internal data class MemoryReceipt(val text: String, val saved: List<MemoryRowChange>? = null)

/**
 * After a turn, or after its later background reading: what really became of the memory. A model's words are no proof of a
 * change. Null when the message neither asked for one nor would change anything known, so ordinary chats say nothing.
 */
internal suspend fun settleMemory(
    context: SavedConversationContext, user: Message, explicit: String?, source: String?, proposal: String?,
    label: (english: String, malay: String) -> String,
    change: suspend (learned: String, question: String) -> OwnerMemoryChange.Outcome,
): MemoryReceipt? {
    val stored = MemoryChange.savedFrom(context, user.id)
    val learned = when {
        explicit != null -> AksaraMemoryProfile.askedToKeep(context.memoryNotes, explicit)
        // What this very message already changed is not questioned again.
        source != null && proposal != null -> AksaraMemoryProfile.suggestedUpdate(context.memoryNotes, source, proposal,
            protectedTopics(context.learning, source, user.at, user.id) + stored.map { NativeMemoryIntegrity.topicKey(it.topic) })
        else -> null
    }
    if (learned == null) return when {
        explicit == null && (proposal == null || !AksaraMemoryProfile.requestsChange(proposal)) -> null
        stored.isNotEmpty() -> MemoryReceipt(MemoryChange.receipt(stored, label), stored)
        else -> MemoryReceipt(label("Memory was not changed by this message.", "Memori tidak diubah oleh mesej ini."))
    }
    return when (val outcome = change(learned, explicit ?: source.orEmpty())) {
        is OwnerMemoryChange.Outcome.Saved -> MemoryReceipt(MemoryChange.receipt(outcome.rows, label), outcome.rows)
        OwnerMemoryChange.Outcome.Declined -> MemoryReceipt(label("Not confirmed. Memory was not changed.", "Tidak disahkan. Memori tidak diubah."))
        OwnerMemoryChange.Outcome.Failed -> MemoryReceipt(label("Memory could not be saved. No change is confirmed.", "Gagal menyimpan memori pengguna. Tiada perubahan disahkan."))
        OwnerMemoryChange.Outcome.Same -> MemoryReceipt(label("Memory was not changed by this message.", "Memori tidak diubah oleh mesej ini."))
    }
}
