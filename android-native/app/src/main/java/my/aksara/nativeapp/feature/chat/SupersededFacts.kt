package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.storage.FactStamp
import my.aksara.nativeapp.core.storage.Message

/**
 * Which rows state a fact that the owner changed or forgot later. It reads the whole archive before an answer,
 * so a row is compared only with the facts whose words it contains, never with every fact.
 *
 * The words only narrow the search. The pattern of a fact still decides, and a text or topic that cannot be
 * compared by plain ASCII words is given to the patterns directly.
 */
internal class SupersededFacts(stamps:List<FactStamp>) {
    private class Fact(val topic:String,val at:Long) {
        private val pattern by lazy(LazyThreadSafetyMode.NONE) {
            Regex("(?<![\\p{L}\\p{N}])"+Regex.escape(topic)+"(?![\\p{L}\\p{N}])",RegexOption.IGNORE_CASE)
        }
        fun mentioned(text:String)=pattern.containsMatchIn(text)
    }

    /** Newest first, so the first fact that a text mentions is also the latest one. */
    private val facts=stamps.map{Fact(it.topic,it.at)}.sortedByDescending{it.at}
    private val newest=facts.firstOrNull()?.at?:Long.MIN_VALUE
    private val byWord=HashMap<String,MutableList<Int>>()
    private val withoutWord=ArrayList<Int>()
    private val changedSource=HashMap<String,Long>()
    private val changedTopic=HashMap<String,Long>()
    private val statedTopics=HashMap<String,Set<String>>()
    private val mentions=java.util.IdentityHashMap<Message,Long>()

    init {
        facts.forEachIndexed{index,fact->
            val word=words(fact.topic)?.maxByOrNull{it.length}
            if(word==null)withoutWord+=index else byWord.getOrPut(word){ArrayList()}+=index
        }
        for(stamp in stamps){
            stamp.previous.forEach{if(it.sourceMessageId.isNotBlank())changedSource.merge(it.sourceMessageId,stamp.at,::maxOf)}
            changedTopic.merge(NativeMemoryIntegrity.topicKey(stamp.topic),stamp.at,::maxOf)
        }
    }

    /** The row was the source of, names, or states a fact that changed after it was written. */
    fun matches(row:Message):Boolean =
        newest>row.at&&((changedSource[row.id]?:Long.MIN_VALUE)>row.at||mentionedAfter(row,row.at)||
            row.role=="user"&&statedTopics.getOrPut(row.id){
                AksaraMemoryProfile.factTopics(row.text).mapTo(HashSet(),NativeMemoryIntegrity::topicKey)
            }.any{(changedTopic[it]?:Long.MIN_VALUE)>row.at})

    /** The row names a fact that changed after [at]. */
    fun mentionedAfter(row:Message,at:Long):Boolean =
        newest>at&&mentions.getOrPut(row){latestMention(row.text)}>at

    private fun latestMention(text:String):Long {
        val words=words(text)
        val candidates=if(words==null)facts.indices else
            words.flatMapTo(java.util.TreeSet(withoutWord)){byWord[it].orEmpty()}
        return candidates.firstOrNull{facts[it].mentioned(text)}?.let{facts[it].at}?:Long.MIN_VALUE
    }

    /** The lower-case words of a text; null when it has a letter or digit outside ASCII, which only a pattern can compare. */
    private fun words(text:String):Set<String>? {
        val found=HashSet<String>()
        TextWords.each(text){word,_->
            if(word.any{it.code>=128})return null
            found+=word.lowercase(java.util.Locale.ROOT)
        }
        return found
    }
}
