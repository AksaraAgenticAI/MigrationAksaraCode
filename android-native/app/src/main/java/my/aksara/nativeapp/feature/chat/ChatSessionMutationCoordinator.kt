package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.storage.*
import my.aksara.nativeapp.core.design.appText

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
    private val clearAnswerDiagnostics: (ChatState) -> ChatState,
    private val eraseOutputs: (Set<String>, Set<String>) -> Unit = { _, _ -> }
) {
    private var savedContext: SavedConversationContext
        get() = readContext()
        set(value) = writeContext(value)

    /** The user explicitly exports plain JSON; never include encrypted memory or tokens. */
    fun exportSessions(startId: String? = null): String {
        check(mutable.value.loaded && !mutable.value.busy && !archiveMutation() && storageReadable()) { "The archive is not available yet." }
        val current = mutable.value
        val combined = mergeActiveSessionArchive(current.archive, current.messages, current.sessionStarts)
        if (startId == null) return SessionTransferCodec.encode(combined, current.sessionStarts)
        val selected = groupSessions(combined, current.sessionStarts)
            .firstOrNull { it.startId == startId }
            ?: throw IllegalArgumentException("The selected session no longer exists.")
        return SessionTransferCodec.encode(selected.messages, listOf(selected.startId))
    }

    /**
     * Delete one chosen conversation only after a successful encrypted disk write.
     * The active chat clears only when it belongs to the deleted conversation.
     * Persistent learning and all remaining conversations are left untouched.
     */
    suspend fun deleteSession(startId: String,clearPermanent:Boolean=false): Boolean = withContext(Dispatchers.Main.immediate) {
        if (!mutable.value.loaded || mutable.value.busy || archiveMutation() || !storageReadable() || startId.isBlank() || (DefaultPinnedChats.permanent(startId)&&!clearPermanent)) {
            return@withContext false
        }
        setArchiveMutation(true)
        try {
            archiveMutex.withLock {
                val current = mutable.value
                check(!current.busy && storageReadable()) { "The session is in use." }
                val merged = mergeActiveSessionArchive(current.archive, current.messages, current.sessionStarts)
                val plan = planSessionRemoval(merged, current.sessionStarts, startId)
                    ?: return@withLock false
                // Clear derived records before committing deletion. On a failure the
                // canonical archive is still intact and can rebuild the index.
                check(contextReadable()) { "Encrypted context could not be read yet." }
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
                    val retained=if(clearPermanent)DefaultPinnedChats.ensure(SessionSnapshot(plan.archive,plan.starts),System.currentTimeMillis()) else SessionSnapshot(plan.archive,plan.starts)
                    store.save(retained.messages, retained.sessionStarts)
                    if(activeRemoved) clearAttachment()
                    mutable.update { value ->
                        val updated = value.copy(
                            archive = retained.messages,
                            sessionStarts = retained.sessionStarts,
                            messages = if (activeRemoved) retained.messages.filter{clearPermanent&&it.id==startId} else value.messages,
                            resumedFromHistory = if (activeRemoved) false else value.resumedFromHistory,
                            summaryStatus = if (activeRemoved || contextRemoved) "not_requested" else value.summaryStatus,
                            error = null
                        )
                        if (activeRemoved) clearAnswerDiagnostics(updated) else updated
                    }
                    // The archive is now durable. Cleanup failure must never report that the original chat survived.
                    withContext(Dispatchers.IO) {
                        try {
                            val keep = retained.messages.mapTo(mutableSetOf()) { it.id }
                            val reference = Regex("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")
                            retained.messages.forEach { message -> reference.findAll(message.text).forEach { keep.add(it.value) } }
                            eraseOutputs(plan.removedIds.toSet(), keep)
                        } catch (_: Exception) {
                            mutable.update { it.copy(error=appText("Chat deleted. Some task files remain.", "Sembang dipadam. Sebahagian fail tugasan masih ada.")) }
                        }
                    }
                }
                true
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            mutable.update {
                it.copy(error = "Session was not deleted. The original archive is kept: " +
                    (e.message ?: "ralat storan").take(100))
            }
            false
        } finally { setArchiveMutation(false) }
    }

    /** Delete only a visible, completed message. Disk commit precedes UI update. */
    suspend fun deleteMessage(id:String):Boolean=removeMessages(listOf(id),false)
    /** Undo is limited to the exact cancelled unfinished tail; no provider recall is implied. */
    suspend fun removeSentTurn(userId:String,assistantId:String):Boolean=removeMessages(listOf(userId,assistantId),true)
    private suspend fun removeMessages(ids:List<String>,undo:Boolean):Boolean=withContext(Dispatchers.Main.immediate) {
        val snapshot=mutable.value
        fun eligible(current:ChatState)=if(undo)
            current.messages.takeLast(2).map{it.id}==ids&&current.messages.lastOrNull()?.incomplete==true
            else !DefaultPinnedChats.permanent(ids.single())&&current.messages.any{it.id==ids.single()&&!it.incomplete}
        if(!snapshot.loaded||snapshot.busy||archiveMutation()||!storageReadable()||
            !contextReadable()||!eligible(snapshot))return@withContext false
        setArchiveMutation(true)
        try {
            archiveMutex.withLock {
                val current=mutable.value
                if(current.busy||!eligible(current))return@withLock false
                val merged=mergeActiveSessionArchive(current.archive,current.messages,current.sessionStarts)
                val owner=groupSessions(merged,current.sessionStarts).firstOrNull{session->session.messages.any{it.id==ids.first()}}
                    ?:return@withLock false
                val plan=(if(undo)planSentTurnRemoval(merged,current.sessionStarts,ids[0],ids[1])
                    else planMessageRemoval(merged,current.sessionStarts,ids.single()))?:return@withLock false
                derivedContext.awaitPendingClear()
                derivedContext.clearDerivedContext()
                withContext(NonCancellable) {
                    if(savedContext.sessionFirstId in owner.messages.map{it.id})contextMutex.withLock {
                        val cleared=savedContext.copy(sessionFirstId="",summary="",summarizedThrough=0,thoughtLedger=emptyList())
                        contextStore.save(cleared)
                        savedContext=cleared
                        mutable.update{it.copy(summaryStatus="not_requested")}
                    }
                    store.save(plan.archive,plan.starts)
                    clearAttachment()
                    mutable.update{value->clearAnswerDiagnostics(value.copy(
                        archive=plan.archive,sessionStarts=plan.starts,
                        messages=value.messages.filterNot{it.id in plan.removedIds},summaryStatus="not_requested",error=null))}
                }
                true
            }
        } catch(e:CancellationException){throw e}
        catch(_:Exception){mutable.update{it.copy(error="Message could not be deleted. Check local storage.")};false}
        finally{setArchiveMutation(false)}
    }

    /** Validate before modifying any encrypted file; preserve original archive on failure. */
    suspend fun importSessions(content: String): Int = withContext(Dispatchers.Main.immediate) {
        check(mutable.value.loaded && !mutable.value.busy && !archiveMutation() && storageReadable()) { "The archive is not available yet." }
        setArchiveMutation(true)
        try {
        val incoming=withContext(Dispatchers.Default) { SessionTransferCodec.decode(content) }
        archiveMutex.withLock {
            val current=mutable.value
            check(!current.busy && storageReadable()) { "Wait until the reply finishes." }
            val combined=mergeActiveSessionArchive(current.archive,current.messages,current.sessionStarts)+incoming.messages
            val starts=(current.sessionStarts+incoming.sessionStarts).distinct()
            store.save(combined,starts)
            mutable.update { it.copy(archive=combined,sessionStarts=starts,error=null) }
        }
        incoming.sessionStarts.size
        } finally { setArchiveMutation(false) }
    }
}
