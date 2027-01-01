package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.plainMessagePreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import my.aksara.nativeapp.core.storage.*

/** Pins and names. The encrypted write comes first; a mark never blocks or alters the archive. */
internal class ChatSessionMarksCoordinator(private val store:SessionStore,private val mutable:MutableStateFlow<ChatState>) {
    private val mutex=Mutex()
    // An unreadable file is kept, not overwritten by the next pin.
    private var readable=true

    suspend fun load() {
        val saved=try{store.readSessionMarks()}
            catch(e:CancellationException){throw e}
            catch(_:Exception){readable=false;null}
        if(saved!=null)mutable.update{it.copy(sessionMarks=saved)}
    }
    suspend fun change(edit:(SessionMarks)->SessionMarks):Boolean=mutex.withLock {
        val current=mutable.value
        if(!readable||!current.loaded)return@withLock false
        val next=DefaultPinnedChats.enforceMarks(edit(current.sessionMarks))
        if(next==current.sessionMarks)return@withLock true
        try {
            store.writeSessionMarks(next)
            mutable.update{it.copy(sessionMarks=next)}
            true
        } catch(e:CancellationException){throw e}
        catch(_:Exception){false}
    }
    /** Persist for the enclosing restore; publish only with the other stores. */
    suspend fun <T> withRestore(block:suspend (suspend (SessionMarks)->Boolean)->T):T=mutex.withLock {
        block { value->
            if(!readable||!mutable.value.loaded)false else try{store.writeSessionMarks(value);true}
            catch(e:CancellationException){throw e}
            catch(_:Exception){false}
        }
    }
    /** Follow a session across message deletion, or forget it once deleted. */
    suspend fun reconcile(before:List<ArchivedConversation>,after:List<ArchivedConversation>) {
        change{marks->marks.remapped{id->followSession(id,before,after)}}
    }
}

internal fun followSession(id:String,before:List<ArchivedConversation>,after:List<ArchivedConversation>):String? {
    if(after.any{it.startId==id})return id
    val members=before.firstOrNull{it.startId==id}?.messages?.mapTo(HashSet()){it.id}?:return null
    return after.firstOrNull{session->session.messages.any{it.id in members}}?.startId
}

/** Saved conversations with the visible one included, latest first. */
internal fun conversationList(state:ChatState):List<ArchivedConversation> {
    val archive=ConversationArchiveProjection(state.archive,state.sessionStarts)
    val current=state.messages
    return archive.withVisible(current,archive.contains(current.firstOrNull()?.id))
}
internal fun conversationTitle(session:ArchivedConversation,marks:SessionMarks):String=
    DefaultPinnedChats.title(session.startId)?:marks.titles[session.startId]?:plainMessagePreview(session.title)
