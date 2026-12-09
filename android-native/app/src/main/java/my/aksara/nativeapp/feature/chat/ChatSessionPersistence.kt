package my.aksara.nativeapp.feature.chat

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
    suspend fun persistArchive() = archiveMutex.withLock {
        check(storageReadable()) { "Fail sesi asal belum dapat dibaca." }
        val snapshot = mutable.value
        val combined = mergeActiveSessionArchive(snapshot.archive, snapshot.messages, snapshot.sessionStarts)
        val prior = snapshot.archive.associateBy { it.id }
        ChatPerformanceTrace.section("aksara.chat.archive_save") { store.save(combined, snapshot.sessionStarts) }
        mutable.update { current ->
            // Preserve any autonomous receipt that arrived while disk IO was suspended.
            val newer = current.archive.filter { prior[it.id] != it }
            current.copy(archive = mergeSessionArchive(combined, newer))
        }
    }
}
