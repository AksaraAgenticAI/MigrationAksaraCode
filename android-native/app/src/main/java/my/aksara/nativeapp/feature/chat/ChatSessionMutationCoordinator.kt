package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.storage.*

/** Session transfer and deletion use the same canonical stores, mutation flag
 * and archive/context locks as chat persistence. */
internal class ChatSessionMutationCoordinator(
    private val store: SessionStore,
    private val contextStore: SessionContextStore,
    private val archiveMutex: Mutex,
    private val contextMutex: Mutex,
    private val mutable: MutableStateFlow<ChatState>,
    private val storageReadable: () -> Boolean,
    private val contextReadable: () -> Boolean,
    private val archiveMutation: () -> Boolean,
    private val setArchiveMutation: (Boolean) -> Unit,
    private val readContext: () -> SavedConversationContext,
    private val writeContext: (SavedConversationContext) -> Unit,
    private val derivedContext: ChatDerivedContextCoordinator,
    private val clearAttachment: () -> Unit,
    private val clearAnswerDiagnostics: (ChatState) -> ChatState
) {
    private var savedContext: SavedConversationContext
        get() = readContext()
        set(value) = writeContext(value)

    /** The user explicitly exports plain JSON; never include encrypted memory or tokens. */
    fun exportSessions(startId: String? = null): String {
        check(mutable.value.loaded && !mutable.value.busy && !archiveMutation() && storageReadable()) { "Arkib belum tersedia." }
        val current = mutable.value
        val combined = mergeActiveSessionArchive(current.archive, current.messages, current.sessionStarts)
        if (startId == null) return SessionTransferCodec.encode(combined, current.sessionStarts)
        val selected = groupSessions(combined, current.sessionStarts)
            .firstOrNull { it.startId == startId }
            ?: throw IllegalArgumentException("Sesi dipilih tidak lagi wujud.")
        return SessionTransferCodec.encode(selected.messages, listOf(selected.startId))
    }

    /**
     * Delete one chosen conversation only after a successful encrypted disk write.
     * The active chat clears only when it belongs to the deleted conversation.
     * Persistent learning and all remaining conversations are left untouched.
     */
    suspend fun deleteSession(startId: String): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!mutable.value.loaded || mutable.value.busy || archiveMutation() || !storageReadable() || startId.isBlank()) {
            return@withContext false
        }
        setArchiveMutation(true)
        try {
            archiveMutex.withLock {
                val current = mutable.value
                check(!current.busy && storageReadable()) { "Sesi sedang digunakan." }
                val merged = mergeActiveSessionArchive(current.archive, current.messages, current.sessionStarts)
                val plan = planSessionRemoval(merged, current.sessionStarts, startId)
                    ?: return@withLock false
                // Clear derived records before committing deletion. On a failure the
                // canonical archive is still intact and can rebuild the index.
                check(contextReadable()) { "Konteks tersulit belum dapat dibaca." }
                derivedContext.awaitPendingClear()
                derivedContext.clearDerivedContext()
                // The derived summary must be durable BEFORE deleting its canonical owner.
                // If archive save fails afterwards, the original messages still exist and
                // can rebuild the summary. Never leave a deleted owner's summary on disk.
                val activeRemoved = current.messages.any { it.id in plan.removedIds }
                val contextRemoved = savedContext.sessionFirstId.isNotBlank() && savedContext.sessionFirstId in plan.removedIds
                withContext(NonCancellable) {
                    if(contextRemoved) contextMutex.withLock {
                        val cleared=savedContext.withoutRemovedSession(plan.removedIds.toSet())
                        contextStore.save(cleared)
                        savedContext=cleared
                        mutable.update { it.copy(summaryStatus="not_requested") }
                    }
                    store.save(plan.archive, plan.starts)
                    if(activeRemoved) clearAttachment()
                    mutable.update { value ->
                        val updated = value.copy(
                            archive = plan.archive,
                            sessionStarts = plan.starts,
                            messages = if (activeRemoved) emptyList() else value.messages,
                            resumedFromHistory = if (activeRemoved) false else value.resumedFromHistory,
                            nextJourney = if (activeRemoved) null else value.nextJourney,
                            summaryStatus = if (activeRemoved || contextRemoved) "not_requested" else value.summaryStatus,
                            error = null
                        )
                        if (activeRemoved) clearAnswerDiagnostics(updated) else updated
                    }
                }
                true
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            mutable.update {
                it.copy(error = "Sesi tidak dipadam. Arkib asal dikekalkan: " +
                    (e.message ?: "ralat storan").take(100))
            }
            false
        } finally { setArchiveMutation(false) }
    }

    /** Validate before modifying any encrypted file; preserve original archive on failure. */
    suspend fun importSessions(content: String): Int = withContext(Dispatchers.Main.immediate) {
        check(mutable.value.loaded && !mutable.value.busy && !archiveMutation() && storageReadable()) { "Arkib belum tersedia." }
        setArchiveMutation(true)
        try {
        val incoming=withContext(Dispatchers.Default) { SessionTransferCodec.decode(content) }
        archiveMutex.withLock {
            val current=mutable.value
            check(!current.busy && storageReadable()) { "Tunggu sehingga respons tamat." }
            val combined=mergeActiveSessionArchive(current.archive,current.messages,current.sessionStarts)+incoming.messages
            val starts=(current.sessionStarts+incoming.sessionStarts).distinct()
            store.save(combined,starts)
            mutable.update { it.copy(archive=combined,sessionStarts=starts,error=null) }
        }
        incoming.sessionStarts.size
        } finally { setArchiveMutation(false) }
    }
}
