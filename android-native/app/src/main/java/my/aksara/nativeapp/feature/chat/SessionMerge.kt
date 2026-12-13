package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.Message

/**
 * Clearing the visible chat must never delete the encrypted archive.
 * Updated streaming bubbles replace their earlier version by stable id.
 */
fun mergeSessionArchive(archive:List<Message>,current:List<Message>):List<Message> {
    val byId=LinkedHashMap<String,Message>()
    archive.forEach { message -> byId[message.id]=message }
    current.forEach { message -> byId[message.id]=message }
    return byId.values.toList()
}

/** Keep a resumed session contiguous in the encrypted archive. Existing IDs retain their
 * positions, while newly appended turns are inserted before the next session boundary.
 * A new session (no anchor) is appended. Mixed-session inputs fall back to stable merging
 * without moving existing rows. */
internal fun mergeActiveSessionArchive(archive:List<Message>,current:List<Message>,starts:List<String>):List<Message>{
    if(archive.isEmpty()||current.isEmpty())return mergeSessionArchive(archive,current)
    val positions=archive.withIndex().associate{it.value.id to it.index}
    val anchors=current.mapNotNull{positions[it.id]}
    if(anchors.isEmpty())return mergeSessionArchive(archive,current)
    val sessions=groupSessions(archive,starts)
    val anchorIds=current.filter{it.id in positions}.map{it.id}.toSet()
    val owner=sessions.singleOrNull{session->session.messages.any{it.id in anchorIds} && session.messages.count{it.id in anchorIds}==anchorIds.size}
        ?:return mergeSessionArchive(archive,current)
    val insertAt=positions.getValue(owner.messages.last().id)+1
    val updates=current.associateBy{it.id}
    val additions=current.filterNot{it.id in positions}.distinctBy{it.id}
    return buildList(archive.size + additions.size) {
        archive.forEachIndexed { index, row ->
            if (index == insertAt) addAll(additions)
            add(updates[row.id] ?: row)
        }
        if (insertAt == archive.size) addAll(additions)
    }
}
