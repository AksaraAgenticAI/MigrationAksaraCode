package my.aksara.nativeapp.feature.chat

import android.content.Context
import my.aksara.nativeapp.core.storage.*

/** Local starter messages, never provider-generated replies. Recreate only when the
 * complete archive is empty; a non-empty archive, user pins and titles are untouched. */
internal object DefaultPinnedChats {
    const val MODEL="local-chat-starter"
    private const val FIRST="aksara-starter-random-thoughts-v1"
    private const val SECOND="aksara-starter-crazy-ideas-v1"
    private val ids=listOf(FIRST,SECOND)
    private val names=mapOf(FIRST to "Random Thoughts",SECOND to "Crazy Ideas")

    fun starters(at:Long)=ids.map{Message(it,"assistant",names.getValue(it),at=at,provider="aksara_local",model=MODEL)}
    fun emptyArchive(snapshot:SessionSnapshot)=snapshot.messages.isEmpty()&&snapshot.damagedSessions==0
    fun pendingArchive(snapshot:SessionSnapshot)=snapshot.damagedSessions==0&&snapshot.sessionStarts==ids&&
        snapshot.messages.size==ids.size&&snapshot.messages.zip(ids).all{(row,id)->row.id==id&&
            row.role=="assistant"&&row.provider=="aksara_local"&&row.model==MODEL&&row.text==names[id]}
    suspend fun seed(context:Context,store:SessionStore,snapshot:SessionSnapshot):SessionSnapshot {
        if(snapshot.damagedSessions>0)return snapshot
        val prefs=context.getSharedPreferences("aksara_chat_starters",Context.MODE_PRIVATE)
        val interrupted=prefs.getBoolean("pending",false)&&pendingArchive(snapshot)
        if(!emptyArchive(snapshot)&&!interrupted)return snapshot
        // Prove the encrypted marks can be read before replacing stale marks.
        store.readSessionMarks()
        val seeded=if(interrupted)snapshot else SessionSnapshot(starters(System.currentTimeMillis()),ids)
        if(!interrupted){
            check(prefs.edit().putBoolean("pending",true).commit()){"Starter marker unavailable"}
            store.save(seeded.messages,seeded.sessionStarts)
        }
        store.writeSessionMarks(SessionMarks(ids,names))
        check(prefs.edit().remove("pending").remove("initialized").commit()){"Starter marker unavailable"}
        return seeded
    }
}
