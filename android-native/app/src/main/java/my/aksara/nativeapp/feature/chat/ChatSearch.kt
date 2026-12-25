package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.design.plainMessagePreview
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.storage.SessionMarks
import my.aksara.nativeapp.core.storage.VectorMath

/** Whose messages a search reads. */
internal enum class ChatSpeaker { ALL, ME, AKSARA }

/** One conversation that answers a search. [messages] are the matching messages in reading order. */
internal data class ChatSearchHit(
    val session:ArchivedConversation,val title:String,val messages:List<Message>,
    val excerpt:String,val marked:IntRange?
) {
    /** What a tap opens: the newest match, or the beginning of a conversation whose title matched. */
    val target:Message? get()=messages.lastOrNull()?:session.messages.firstOrNull()
}

/** The place a search result leads to: the matching messages of one conversation and which of them is shown. */
internal data class ChatFound(val ids:List<String>,val at:Int,val query:String) {
    val id:String get()=ids[at]
}

/** Searches the conversations already on this device. Nothing is sent, stored or remembered. */
internal object ChatSearch {
    const val MAX_QUERY=80
    const val MIN_MEANING=3
    private const val EXCERPT=150
    private const val SIMILAR=8
    private val space=Regex("\\s+")
    private val attachment=Regex("\\n\\n\\[Lampiran: [^\\n]*]$")

    fun terms(query:String):List<String> = query.trim().split(space).filter{it.isNotEmpty()}

    fun exact(sessions:List<ArchivedConversation>,marks:SessionMarks,query:String,speaker:ChatSpeaker,checkCancelled:()->Unit={}):List<ChatSearchHit> {
        val terms=terms(query)
        if(terms.isEmpty())return emptyList()
        return sessions.mapNotNull { session->
            checkCancelled()
            val title=conversationTitle(session,marks)
            val found=session.messages.filter{it.spokenBy(speaker)&&matches(shown(it),terms)}
            if(found.isEmpty()&&!(speaker==ChatSpeaker.ALL&&matches(title,terms)))return@mapNotNull null
            hit(session,title,found,terms)
        }
    }

    /**
     * Conversations about the same thing in other words. [sources] are the hashes of the nearest questions, best first,
     * from the index that Aksara already keeps for recall.
     */
    fun similar(sessions:List<ArchivedConversation>,marks:SessionMarks,sources:List<String>,speaker:ChatSpeaker,exclude:Set<String>):List<ChatSearchHit> {
        if(sources.isEmpty())return emptyList()
        val rank=sources.withIndex().associate{it.value to it.index}
        return sessions.filterNot{it.startId in exclude}.mapNotNull { session->
            val best=session.messages.withIndex().filter{it.value.role=="user"}
                .mapNotNull{(index,message)->rank[VectorMath.sourceHash(message.id)]?.let{it to index}}.minByOrNull{it.first}?:return@mapNotNull null
            val question=session.messages[best.second]
            val message=if(speaker==ChatSpeaker.AKSARA)session.messages.getOrNull(best.second+1)?.takeIf{it.spokenBy(speaker)}?:return@mapNotNull null else question
            best.first to hit(session,conversationTitle(session,marks),listOf(message),emptyList())
        }.sortedBy{it.first}.take(SIMILAR).map{it.second}
    }

    /** Where in the message the words stand, from 0 to 1, so a long answer can be opened at them. */
    fun depth(message:Message,query:String):Float {
        val text=shown(message)
        val at=first(text,terms(query))?.first?:return 0f
        return at.toFloat()/text.length.coerceAtLeast(1)
    }

    private fun Message.spokenBy(speaker:ChatSpeaker)=when(speaker) {
        ChatSpeaker.ALL->role=="user"||role=="assistant"
        ChatSpeaker.ME->role=="user"
        ChatSpeaker.AKSARA->role=="assistant"
    }
    private fun shown(message:Message)=
        if(message.role=="assistant")UnifiedContextEngine.visibleAssistantText(message.text) else message.text.replace(attachment,"")
    private fun matches(text:String,terms:List<String>)=terms.all{text.contains(it,ignoreCase=true)}
    /** The whole phrase where it stands together, otherwise the first of its words. */
    private fun first(text:String,terms:List<String>):IntRange? {
        if(terms.isEmpty())return null
        val phrase=terms.joinToString(" ")
        val at=text.indexOf(phrase,ignoreCase=true)
        if(at>=0)return at until at+phrase.length
        return terms.mapNotNull{term->text.indexOf(term,ignoreCase=true).takeIf{it>=0}?.let{it until it+term.length}}.minByOrNull{it.first}
    }
    private fun hit(session:ArchivedConversation,title:String,found:List<Message>,terms:List<String>):ChatSearchHit {
        val source=found.lastOrNull()?:return ChatSearchHit(session,title,found,"",null)
        val text=plainMessagePreview(shown(source))
        val at=first(text,terms)
        // Begins a little before the words, at a word's start.
        val from=at?.first?.takeIf{it>EXCERPT/3}?.let{start->text.indexOf(' ',start-EXCERPT/3).takeIf{it in 0 until start}?.plus(1)?:start}?:0
        val to=(from+EXCERPT).coerceAtMost(text.length)
        val lead=if(from>0)"…" else ""
        val excerpt=lead+text.substring(from,to)+if(to<text.length)"…" else ""
        val shift=lead.length-from
        return ChatSearchHit(session,title,found,excerpt,at?.let{(it.first+shift)..(minOf(it.last+shift,excerpt.lastIndex))})
    }
}
