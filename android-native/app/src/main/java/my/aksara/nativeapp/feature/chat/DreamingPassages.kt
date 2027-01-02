package my.aksara.nativeapp.feature.chat

import java.text.BreakIterator
import java.util.Locale

/** Build evidence units before ranking. A title has no independent truth value.
 * Keep the heading path, complete supporting sentences and internal punctuation. */
internal object DreamingPassages {
    /** Short sentences about one thing are read together up to here. A longer sentence stands on its own, whole. */
    private const val JOINED_CHARS=420
    data class Passage(val path:List<String>,val body:String,val ordinal:Int) {
        val subject=path.joinToString(" / ")
        val text=if(subject.isEmpty())body else "$subject: $body"
    }

    private fun withoutListMarker(line:String):String {
        val digits=line.takeWhile(Char::isDigit)
        if(digits.isNotEmpty()&&line.getOrNull(digits.length) in listOf('.',')')&&
            line.getOrNull(digits.length+1)?.isWhitespace()==true)return line.drop(digits.length+1).trim()
        return line.trimStart('•','-','+',' ')
    }

    fun collect(raw:String):List<Passage> {
        val units=mutableListOf<Passage>()
        val headings=sortedMapOf<Int,String>()
        val iterator=BreakIterator.getSentenceInstance(Locale.ROOT)
        val counts=mutableMapOf<List<String>,Int>()
        var fenced=false
        for(original in raw.lineSequence()){
            val line=original.trim()
            if(line.startsWith("```")){fenced=!fenced;continue}
            if(fenced||line.isBlank())continue
            val depth=line.takeWhile{it=='#'}.length
            val plain=withoutListMarker(line.drop(depth).trim()).removePrefix("* ")
            val clean=plain.replace("**","").replace("__","").replace("`","").replace('\t',' ').trim()
            if(clean.isEmpty()||clean.any(Char::isISOControl))continue
            val divider=clean.indexOfFirst{it==':'||it=='：'||it=='—'||it=='–'}
            val label=if(divider>0)clean.take(divider).trim() else ""
            val named=label.length in 2..96&&label.any(Char::isLetter)&&(clean[divider]!=':'||clean.getOrNull(divider+1)?.isWhitespace()==true)
            val standalone=depth>0||clean.endsWith(':')||
                (plain.startsWith("**")&&plain.endsWith("**"))||
                (clean.length<=90&&clean.last() !in ".!?。！？"&&clean.count{it==' '}<=9)
            if(!named&&standalone){
                val level=if(depth>0)depth else 7
                headings.keys.removeAll{it>=level}
                val title=clean.trimEnd(':').trim()
                if(title.length in 2..100&&title.any(Char::isLetter))headings[level]=title
                continue
            }
            val path=headings.values.toList()+if(named)listOf(label) else emptyList()
            val prefixSize=path.sumOf{it.length+3}
            val body=if(named)clean.drop(divider+1).trim() else clean
            iterator.setText(body)
            var start=iterator.first()
            var chunk=""
            fun flush(){
                if(chunk.count(Char::isLetter)>=12&&chunk.lastOrNull() !in listOf('?', '？',',',':',';')){
                    val position=counts.getOrDefault(path,0)
                    units+=Passage(path,chunk,position)
                    counts[path]=position+1
                }
                chunk=""
            }
            while(true){
                val end=iterator.next()
                if(end==BreakIterator.DONE)break
                val sentence=body.substring(start,end).trim()
                start=end
                if(path.isEmpty()||chunk.length+sentence.length+prefixSize>JOINED_CHARS)flush()
                chunk=if(chunk.isEmpty())sentence else "$chunk $sentence"
            }
            flush()
        }
        // Give every independent subject a first pass before additional detail.
        // An unscoped preamble to a structured answer is not a definition.
        val structured=counts.keys.count{it.isNotEmpty()}>=2
        return units.asSequence().filter{!structured||it.path.isNotEmpty()}
            .distinctBy{DreamingKnowledge.normalized(it.text)}
            .sortedBy{it.ordinal}.toList()
    }
}
