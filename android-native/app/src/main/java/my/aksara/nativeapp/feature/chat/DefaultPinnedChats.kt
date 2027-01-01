package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.*

/** Permanent local conversation anchors. Identity is the stable ID, never an editable title. */
internal object DefaultPinnedChats {
    const val MODEL="local-chat-starter"
    private const val FIRST="aksara-starter-random-thoughts-v1"
    private const val SECOND="aksara-starter-crazy-ideas-v1"
    const val WELCOME="aksara-starter-welcome-v1"
    private val pinned=listOf(FIRST,SECOND)
    private val names=linkedMapOf(FIRST to "Random Thoughts",SECOND to "Crazy Ideas",WELCOME to "Welcome to Aksara")

    fun permanent(id:String)=id in names
    fun title(id:String)=names[id]
    fun starters(at:Long)=names.map{(id,name)->Message(id,"assistant",name,at=at,provider="aksara_local",model=MODEL)}
    fun emptyArchive(snapshot:SessionSnapshot)=snapshot.messages.isEmpty()&&snapshot.damagedSessions==0

    /** Empty permanent anchors are generated product data, not user history.
     * Any additional message or noncanonical content/metadata is user data for
     * restore confirmation. The real archive and backup still include anchors. */
    fun isPlaceholderSession(session:List<Message>):Boolean {
        val row=session.singleOrNull()?:return false
        val name=title(row.id)?:return false
        return row==Message(row.id,"assistant",name,at=row.at,provider="aksara_local",model=MODEL)
    }

    fun hasUserChatData(sessions:List<List<Message>>,hasPendingDrafts:Boolean):Boolean =
        hasPendingDrafts||sessions.any{!isPlaceholderSession(it)}

    /** Preserve every existing message and boundary; append missing anchors exactly once. */
    fun ensure(snapshot:SessionSnapshot,at:Long):SessionSnapshot {
        if(snapshot.damagedSessions>0)return snapshot
        val ids=snapshot.messages.mapTo(HashSet()){it.id}
        val missing=starters(at).filterNot{it.id in ids}
        val starts=(snapshot.sessionStarts+listOfNotNull(snapshot.messages.firstOrNull()?.id)+names.keys).distinct()
        // Maintain canonical order, including any legacy implicit initial boundary.
        val messages=snapshot.messages+missing
        val startSet=starts.toSet()
        return snapshot.copy(messages=messages,sessionStarts=messages.filter{it.id in startSet}.map{it.id})
    }
    fun enforceMarks(marks:SessionMarks)=SessionMarks(
        pinned+marks.pinned.filterNot{permanent(it)},marks.titles.filterKeys{!permanent(it)}+names)

    suspend fun seed(store:SessionStore,snapshot:SessionSnapshot):SessionSnapshot {
        if(snapshot.damagedSessions>0)return snapshot
        // Read encrypted marks before writing any archive migration; never replace damaged data.
        val marks=store.readSessionMarks()?:SessionMarks()
        val next=ensure(snapshot,System.currentTimeMillis())
        if(next!=snapshot)store.save(next.messages,next.sessionStarts)
        val fixed=enforceMarks(marks)
        if(fixed!=marks)store.writeSessionMarks(fixed)
        return next
    }
}
