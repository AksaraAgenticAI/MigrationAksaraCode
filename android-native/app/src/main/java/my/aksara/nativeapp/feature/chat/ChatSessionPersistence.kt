package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.storage.*

/** Canonical encrypted persistence. The same locks also govern explicit session
 * mutations, preserving the existing archive -> context -> pending lock order. */
internal class ChatSessionPersistence(
    private val store: SessionStore,
    private val contextStore: SessionContextStore,
    private val archiveMutex: Mutex,
    private val contextMutex: Mutex,
    private val mutable: MutableStateFlow<ChatState>,
    private val storageReadable: () -> Boolean,
    private val contextReadable: () -> Boolean,
    private val savedContext: () -> SavedConversationContext
) {
    suspend fun persistContext() {
        if (contextReadable()) contextMutex.withLock { ChatPerformanceTrace.section("aksara.chat.context_save") { contextStore.save(savedContext()) } }
    }
    /** The acknowledgement boundary for an owner-memory transaction. */
    suspend fun persistVerifiedMemory(expected:SavedConversationContext) = contextMutex.withLock {
        check(contextReadable()&&savedContext()==expected&&expected.memoryEnabled) { "Memory transaction is no longer current." }
        ChatPerformanceTrace.section("aksara.chat.memory_commit") {
            contextStore.save(expected)
            val actual=contextStore.load()
            check(actual.memoryEnabled&&actual.memoryNotes==expected.memoryNotes&&
                actual.learning.factStamps==expected.learning.factStamps&&contextReadable()&&savedContext()==expected) {
                "Memory transaction could not be verified."
            }
        }
    }
    /** Shared owner-memory transaction: persist before publishing. */
    suspend fun commitOwnerMemory(before:SavedConversationContext,next:SavedConversationContext,
                                  publish:(SavedConversationContext)->Unit) = withContext(NonCancellable) {
        contextMutex.withLock {
            check(contextReadable()&&savedContext()==before&&before.memoryEnabled&&next.memoryEnabled) {
                "Memory changed before commit."
            }
            ChatPerformanceTrace.section("aksara.chat.memory_commit") {
                contextStore.save(next)
                val actual=contextStore.load()
                check(actual.memoryEnabled==next.memoryEnabled&&actual.memoryNotes==next.memoryNotes&&
                    actual.learning.factStamps==next.learning.factStamps&&actual.learning.skills==next.learning.skills&&
                    actual.learning.pendingMemorySources==next.learning.pendingMemorySources&&
                    actual.learning.pendingDreamingAnswers==next.learning.pendingDreamingAnswers&&
                    actual.learning.forgottenDreamingKnowledge==next.learning.forgottenDreamingKnowledge) {
                    "Committed memory differs from the encrypted record."
                }
            }
            // Publish the committed record, not a speculative candidate. Owner edits
            // are excluded by the existing busy/archiveMutation lifecycle.
            publish(next)
            mutable.update{it.copy(memoryNotes=next.memoryNotes,learning=AksaraContinuousLearning.snapshot(next),
                summaryStatus=if(before.summary.isNotBlank()&&next.summary.isBlank())"not_requested" else it.summaryStatus)}
        }
    }
    suspend fun persistArchive() = archiveMutex.withLock {
        check(storageReadable()) { "The original session file could not be read yet." }
        val snapshot = mutable.value
        val (combined, published) = withContext(Dispatchers.Default) {
            val combined = mergeActiveSessionArchive(snapshot.archive, snapshot.messages, snapshot.sessionStarts)
            combined to mergeSessionArchive(combined, emptyList())
        }
        // Only build the reconciliation map if another owner actually published
        // archive changes while the encrypted write was suspended.
        val prior by lazy(LazyThreadSafetyMode.NONE) { snapshot.archive.associateBy { it.id } }
        ChatPerformanceTrace.section("aksara.chat.archive_save") { store.save(combined, snapshot.sessionStarts) }
        mutable.update { current ->
            // The normal path publishes the worker-prepared list without rescanning
            // the archive on the UI thread. A concurrent receipt still wins by ID.
            if (current.archive === snapshot.archive) current.copy(archive = published)
            else {
                val newer = current.archive.filter { prior[it.id] != it }
                current.copy(archive = if (newer.isEmpty()) published else mergeSessionArchive(combined, newer))
            }
        }
    }
}
