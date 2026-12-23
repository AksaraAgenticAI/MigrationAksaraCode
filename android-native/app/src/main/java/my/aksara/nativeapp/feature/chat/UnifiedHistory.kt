package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message

/** Pure deletion plan: callers must persist it before mutating visible state. */
internal data class SessionRemovalPlan(
    val archive: List<Message>,
    val starts: List<String>,
    val removedIds: Set<String>
)

internal fun planSessionRemoval(
    archive: List<Message>,
    starts: List<String>,
    startId: String
): SessionRemovalPlan? {
    val target = groupSessions(archive, starts).firstOrNull { it.startId == startId }
        ?: return null
    val removed = target.messages.mapTo(HashSet()) { it.id }
    val retained = archive.filterNot { it.id in removed }
    val aliveIds = retained.mapTo(HashSet()) { it.id }
    return SessionRemovalPlan(retained, starts.filter { it in aliveIds }, removed)
}

/** Remove exactly one message and repair any affected session boundary. */
internal fun planMessageRemoval(archive:List<Message>,starts:List<String>,id:String):SessionRemovalPlan? {
    val sessions=groupSessions(archive,starts)
    if(sessions.none{session->session.messages.any{it.id==id}})return null
    val retained=sessions.map{session->session.messages.filterNot{it.id==id}}.filter{it.isNotEmpty()}
    return SessionRemovalPlan(retained.flatten(),retained.map{it.first().id},setOf(id))
}

/** Remove a single exact unfinished turn at the tail of its owning session. */
internal fun planSentTurnRemoval(archive:List<Message>,starts:List<String>,userId:String,assistantId:String):SessionRemovalPlan? {
    if(userId==assistantId)return null
    val sessions=groupSessions(archive,starts)
    val owner=sessions.singleOrNull{session->session.messages.takeLast(2).map{it.id}==listOf(userId,assistantId)}?:return null
    val turn=owner.messages.takeLast(2)
    if(turn[0].role!="user"||turn[0].incomplete||turn[1].role!="assistant"||!turn[1].incomplete)return null
    val removed=setOf(userId,assistantId)
    val retained=sessions.map{it.messages.filterNot{message->message.id in removed}}.filter{it.isNotEmpty()}
    return SessionRemovalPlan(retained.flatten(),retained.map{it.first().id},removed)
}
