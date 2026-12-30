package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.SnapshotMutationPolicy
import my.aksara.nativeapp.core.storage.Message

/** The screen follows metadata, not each new word. First nonblank text still changes the screen. */
internal object SameButForWords : SnapshotMutationPolicy<ChatState> {
    override fun equivalent(a: ChatState, b: ChatState): Boolean {
        if (a === b) return true
        val before = a.messages; val after = b.messages
        if (before !== after) {
            if (before.size != after.size || before.isEmpty()) return false
            val last = before.lastIndex
            if(before is StreamingMessageList && after is StreamingMessageList && before.sharesHistory(after)){
                if(!before.onlyTailWordsChanged(after))return false
            }else{
                for (index in 0 until last) if (before[index] !== after[index] && before[index] != after[index]) return false
                if (!onlyWords(before[last], after[last])) return false
            }
        }
        return a == b.copy(messages = before)
    }
    private fun onlyWords(a: Message, b: Message): Boolean = a == b ||
        (a.incomplete && b.incomplete && a.text.isBlank() == b.text.isBlank() && a == b.copy(text = a.text))
}

/** Access to full text is deliberate (visible bubble, copy, selection, export, checkpoint or terminal result). */
internal fun growingReply(state: ChatState, id: String): Message? = state.messages.lastOrNull()?.takeIf { it.id == id }
internal fun growingReplyChunks(state:ChatState,id:String):StreamingMessageList? =
    (state.messages as? StreamingMessageList)?.takeIf{it.tailId==id&&it.metadata.incomplete}
internal fun growingReplyLength(state:ChatState,id:String):Int? = when(val messages=state.messages){
    is StreamingMessageList->if(messages.tailId==id)messages.tailLength else null
    else->messages.lastOrNull()?.takeIf{it.id==id}?.text?.length
}

/**
 * Immutable append-only chunks, with an optional one-prefix materialization cache.
 * Each snapshot retains only its own chunks and at most one previously demanded
 * full prefix, never the chain of previous full snapshots. A hidden/unread frame
 * therefore does not allocate another copy of the whole answer. The prefix seed
 * is an optimization only; text is always recoverable from the chunk chain.
 */
private class ReplyText private constructor(
    private val head:Chunk?,
    val length:Int,
    val blank:Boolean,
    seed:Seed?
) {
    private class Chunk(val previous:Chunk?,val value:String)
    private class Seed(val through:Chunk?,val value:String)
    @Volatile private var cached:String?=null
    private var seed=seed
    @Synchronized fun append(value:String):ReplyText {
        if(value.isEmpty())return this
        return ReplyText(Chunk(head,value),Math.addExact(length,value.length),blank&&value.isBlank(),cached?.let{Seed(head,it)}?:seed)
    }
    @Synchronized fun value():String {
        cached?.let{return it}
        val prefix=seed
        val initial=prefix?.value.orEmpty()
        // A visible consecutive frame only concatenates its newly arrived slice.
        // No builder or extra complete scratch array is needed for that common path.
        @Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
        val result=if(head!=null&&head.previous===prefix?.through)(initial as java.lang.String).concat(head.value)
        else{
            val suffix=ArrayList<String>()
            var node=head
            while(node!==prefix?.through&&node!=null){suffix.add(node.value);node=node.previous}
            buildString(length){append(initial);for(index in suffix.lastIndex downTo 0)append(suffix[index])}
        }
        cached=result;seed=null
        return result
    }
    /** All appended immutable slices after a known prefix, without creating its full String.
     * Null means a replacement rather than a continuation; callers must reset their cursor. */
    fun slicesAfter(other:ReplyText?):List<String>? {
        val wanted=other?.head
        val result=ArrayList<String>()
        var node=head
        while(node!==wanted&&node!=null){result.add(node.value);node=node.previous}
        if(node!==wanted)return null
        result.reverse()
        return result
    }
    fun sameContent(other:ReplyText):Boolean =
        this===other || (length==other.length&&(head===other.head||value()==other.value()))
    companion object {
        fun of(value:String):ReplyText {
            val head=value.takeIf{it.isNotEmpty()}?.let{Chunk(null,it)}
            return ReplyText(head,value.length,value.isBlank(),null).also{it.cached=value}
        }
    }
}

/** Ordinary immutable List semantics at all boundaries. The active tail's metadata
 * is cheap to compare; full Message.text is materialized only when a consumer asks. */
internal class StreamingMessageList private constructor(
    private val history: List<Message>,
    private val tailMetadata: Message,
    private val text: ReplyText
) : AbstractList<Message>(), RandomAccess {
    override val size: Int get() = history.size + 1
    internal val tailId get()=tailMetadata.id
    internal val tailLength get()=text.length
    internal val metadata get()=tailMetadata
    internal fun slicesAfter(previous:StreamingMessageList?):List<String>? =
        if(previous!=null&&(!sharesHistory(previous)||tailMetadata!=previous.tailMetadata))null
        else text.slicesAfter(previous?.text)
    private val tail:Message by lazy(LazyThreadSafetyMode.SYNCHRONIZED){tailMetadata.copy(text=text.value())}
    override fun get(index: Int): Message = if (index == history.size) tail else history[index]
    fun sharesHistory(other: StreamingMessageList): Boolean = history === other.history
    fun onlyTailWordsChanged(other:StreamingMessageList):Boolean =
        (tailMetadata==other.tailMetadata && (text.sameContent(other.text) ||
            tailMetadata.incomplete&&text.blank==other.text.blank))
    fun withTail(next: Message): StreamingMessageList = StreamingMessageList(history,next.copy(text=""),ReplyText.of(next.text))
    fun append(value:String):StreamingMessageList =
        if(value.isEmpty())this else StreamingMessageList(history,tailMetadata,text.append(value))
    override fun equals(other: Any?): Boolean =
        this === other || if (other is StreamingMessageList && sharesHistory(other))
            tailMetadata==other.tailMetadata && text.sameContent(other.text) else super.equals(other)
    override fun hashCode(): Int = super.hashCode()

    companion object {
        fun replacingTail(messages: List<Message>, next: Message): StreamingMessageList =
            if (messages is StreamingMessageList) messages.withTail(next)
            else StreamingMessageList(messages.dropLast(1),next.copy(text=""),ReplyText.of(next.text))
    }
}

internal fun streamingReplyIndex(messages:List<Message>,id:String):Int =
    if(messages is StreamingMessageList && messages.tailId==id)messages.lastIndex
    else messages.indexOfLast{it.id==id}

/** Active tail appends never read/materialize the previous full reply. Non-tail edits
 * retain the normal replacement semantics. */
internal fun appendStreamingText(messages: List<Message>, index: Int, slice: String): List<Message> {
    if(index==messages.lastIndex&&messages is StreamingMessageList)return messages.append(slice)
    val previous = messages[index]
    if(index==messages.lastIndex)return StreamingMessageList.replacingTail(messages,previous).append(slice)
    val next=previous.copy(text=previous.text+slice)
    return messages.toMutableList().apply{this[index]=next}
}
