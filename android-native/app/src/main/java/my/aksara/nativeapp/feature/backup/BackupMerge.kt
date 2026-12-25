package my.aksara.nativeapp.feature.backup

import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.PendingDraft
import my.aksara.nativeapp.core.storage.OfflineDraftPolicy
import my.aksara.nativeapp.core.storage.SavedConversationContext
import my.aksara.nativeapp.core.storage.SessionMarks
import my.aksara.nativeapp.feature.chat.NativeMemoryIntegrity

/** "Merge" keeps everything this phone has as it is and adds only what it lacks. */
internal object BackupMerge {
    /** Both lists keep their own order; a conversation from the backup takes its place by the time it began. */
    fun sessions(phone:List<List<Message>>,backup:List<List<Message>>):List<List<Message>> {
        val here=phone.flatMapTo(HashSet()){session->session.map{it.id}}
        val added=backup.filter{session->session.isNotEmpty()&&session.none{it.id in here}}.distinctBy{it.first().id}
        val result=ArrayList<List<Message>>(phone.size+added.size);var next=0
        for(session in phone){
            while(next<added.size&&added[next].first().at<(session.firstOrNull()?.at?:Long.MIN_VALUE))result+=added[next++]
            result+=session
        }
        while(next<added.size)result+=added[next++]
        return result
    }
    fun marks(phone:SessionMarks,backup:SessionMarks,added:Set<String>):SessionMarks=
        SessionMarks((phone.pinned+backup.pinned.filter{it in added}).distinct(),backup.titles.filterKeys{it in added}+phone.titles)
    fun pending(phone:List<PendingDraft>,backup:List<PendingDraft>):List<PendingDraft> {
        val ids=phone.mapTo(HashSet()){it.id};val texts=phone.mapTo(HashSet()){it.text}
        val added=backup.filter{it.id !in ids&&it.text !in texts}
        return added.takeLast((OfflineDraftPolicy.MAX_COUNT-phone.size).coerceAtLeast(0))+phone
    }
    /** A topic this phone knows, or was told to forget, stays as it is here. */
    fun memory(phone:SavedConversationContext,backup:SavedConversationContext):SavedConversationContext {
        if(!phone.memoryEnabled)return phone
        fun topic(line:String)=NativeMemoryIntegrity.revisionTopic(line)?.let(NativeMemoryIntegrity::topicKey)
        val rows=phone.memoryNotes.lines().filter{it.isNotBlank()}
        val known=rows.mapNotNullTo(HashSet(),::topic)
        val same=rows.mapTo(HashSet()){it.trim()}
        phone.learning.factStamps.filter{it.forgotten}.mapTo(known){NativeMemoryIntegrity.topicKey(it.topic)}
        val gone=phone.learning.forgottenDreamingKnowledge.toSet()
        val added=backup.memoryNotes.lines().filter{line->line.isNotBlank()&&line.trim() !in same&&topic(line).let{it==null||it !in known}&&
            my.aksara.nativeapp.feature.chat.DreamingKnowledge.deletedKeys(line,"").none{it in gone}}
        val skills=phone.learning.skills.mapTo(HashSet()){it.topic.trim().lowercase(java.util.Locale.ROOT)}
        val stamps=phone.learning.factStamps.mapTo(HashSet()){NativeMemoryIntegrity.topicKey(it.topic)}
        val addedTopics=added.mapNotNullTo(HashSet(),::topic)
        return phone.copy(memoryNotes=(rows+added).joinToString("\n"),learning=phone.learning.copy(
            skills=phone.learning.skills+backup.learning.skills.filter{it.topic.trim().lowercase(java.util.Locale.ROOT) !in skills},
            factStamps=phone.learning.factStamps+backup.learning.factStamps.filter{val key=NativeMemoryIntegrity.topicKey(it.topic);key !in stamps&&key in addedTopics}))
    }
    /** The running summary belongs to one conversation; without that conversation it describes nothing. */
    fun replaced(backup:SavedConversationContext,messages:List<Message>):SavedConversationContext=
        if(backup.sessionFirstId.isBlank()||messages.any{it.id==backup.sessionFirstId})backup else backup.withoutRemovedSession(setOf(backup.sessionFirstId))
}
