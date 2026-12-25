package my.aksara.nativeapp.feature.chat

import java.text.BreakIterator
import java.util.Locale

/** One sentence to say and the silence after it. [block], [from] and [to] say where it stands in what is on screen. */
internal data class SpokenPiece(val text:String,val pauseMs:Long,val block:Int=0,val from:Int=0,val to:Int=text.length)

/** Text as a person reads it aloud: a sentence at a time, a longer breath after a paragraph and the longest after a heading. */
internal object SpokenText {
    const val SENTENCE_PAUSE=130L
    const val LINE_PAUSE=220L
    const val PARAGRAPH_PAUSE=480L
    const val HEADING_PAUSE=850L
    const val MAX_SENTENCE=420

    // Not the end of a sentence, whatever letter follows.
    private val shortened=setOf("mr","mrs","ms","dr","prof","st","sr","jr","rev","hon","capt","col","gen","lt","messrs","mme","mlle","vol","no","vs","etc","e.g","i.e",
        "hj","hjh","tn","pn","en","cik","bin","bt","dll","dsb","spt","sdn")
    private fun endsShortened(text:String):Boolean {
        val word=text.trimEnd().removeSuffix(".").takeIf{it.length<text.trimEnd().length}?.takeLastWhile{it.isLetter()||it=='.'}?:return false
        return word.lowercase() in shortened||word.length==1&&word[0].isUpperCase()&&word!="I"
    }

    /** Where each sentence of [text] starts and ends. Nothing is lost between them; a very long one is divided at a pause of its own. */
    fun sentences(text:String,locale:Locale):List<IntRange> {
        val breaks=BreakIterator.getSentenceInstance(locale).apply{setText(text)}
        val found=mutableListOf<IntRange>()
        var start=0;var end=breaks.next()
        while(end!=BreakIterator.DONE){
            // "Stop!" he said: the sentence goes on after the mark.
            val goesOn=text.getOrNull(end)?.isLowerCase()==true&&'\n' !in text.substring(start,end).takeLast(2)
            if(end>=text.length||!goesOn&&!endsShortened(text.substring(start,end))){
                var from=start
                while(end-from>MAX_SENTENCE){
                    val limit=from+MAX_SENTENCE
                    val cut=(limit downTo from+MAX_SENTENCE/3).firstOrNull{text[it-1] in ";:,\u2014"&&text[it].isWhitespace()}
                        ?:(limit downTo from+MAX_SENTENCE/3).firstOrNull{text[it].isWhitespace()}
                        ?:if(Character.isHighSurrogate(text[limit-1]))limit-1 else limit
                    found+=from until cut;from=cut
                }
                if(end>from)found+=from until end
                start=end
            }
            end=breaks.next()
        }
        return found
    }

    /** What the voice is given: no marks it would spell out, no line ends. */
    fun spoken(text:String):String=text.replace('_',' ').replace(Regex("-{2,}|\u2014")," \u2014 ").replace(Regex("\\s+")," ").trim()

    fun pieces(text:String,locale:Locale,block:Int=0,verse:Boolean=false,heading:Boolean=false):List<SpokenPiece> {
        val ranges=if(!verse)sentences(text,locale) else buildList{
            var from=0
            while(from<text.length){val end=text.indexOf('\n',from).let{if(it<0)text.length else it+1};add(from until end);from=end}
        }
        val said=ranges.mapNotNull{range->
            val raw=text.substring(range.first,range.last+1)
            // A row of stars or a rule is seen, not read.
            if(raw.none(Char::isLetterOrDigit))null else{
                val from=range.first+raw.indexOfFirst{!it.isWhitespace()}
                SpokenPiece(spoken(raw),if(verse)LINE_PAUSE else SENTENCE_PAUSE,block,from,range.first+raw.trimEnd().length)
            }
        }
        return if(said.isEmpty())said else said.dropLast(1)+said.last().copy(pauseMs=if(heading)HEADING_PAUSE else PARAGRAPH_PAUSE)
    }

    private val fences=Regex("(?ms)^[ \\t]*(?:`{3,}|~{3,}).*?(?:^[ \\t]*(?:`{3,}|~{3,})[^\\n]*$|\\z)")
    fun withoutCode(source:String):String=source.replace(fences," \n")

    /** A reply: each line of it is a paragraph, an item or a heading. Code is not read. */
    fun reply(source:String,locale:Locale):List<SpokenPiece> = withoutCode(source).lineSequence().flatMapIndexed{index,line->
        val plain=my.aksara.nativeapp.core.design.plainMessagePreview(line.replace(Regex("\\s*\\|\\s*"),", ").trim(',',' '))
        pieces(plain,locale,index,heading=line.trimStart().startsWith("#"))
    }.toList()
}

/** The language a text is written in, so that it is read by a voice of that language. */
internal object SpokenLanguage {
    private val malay="yang dan di ke ini itu untuk dengan dalam tidak pada adalah akan boleh saya anda kau aku dia mereka kita kami ada juga atau dari daripada oleh sebagai lebih tak nak sudah telah bila jika kalau macam apa".split(" ").toSet()
    private val english="the and of to in is that it was for with as his her he she you i they we be are on at not this have had but from or which by an will would there what when if".split(" ").toSet()
    /** null when the common words of neither language decide it. */
    fun ofCommonWords(text:String):String? {
        var ms=0;var en=0;var words=0
        for(word in Regex("\\p{L}+").findAll(text.take(6000)).map{it.value.lowercase()}){words++;if(word in malay)ms++;if(word in english)en++}
        val best=maxOf(ms,en)
        return if(best==0||best*12<words||minOf(ms,en)*2>best)null else if(ms>en)"ms" else "en"
    }
    fun locale(language:String,device:Locale=Locale.getDefault()):Locale=when{
        language=="ms"||language=="id"->Locale("ms","MY")
        device.language==language&&device.country.isNotEmpty()->device
        language=="en"->Locale.US
        else->Locale.forLanguageTag(language)
    }
    /** Read on this phone; blocking, so never on the main thread. Android's own model answers for the other languages. */
    fun detect(context:android.content.Context,text:String):Locale? {
        ofCommonWords(text)?.let{return locale(it)}
        if(text.length<20)return null
        return runCatching{
            val found=context.getSystemService(android.view.textclassifier.TextClassificationManager::class.java)?.textClassifier
                ?.detectLanguage(android.view.textclassifier.TextLanguage.Request.Builder(text.take(1000)).build())
            if(found==null||found.localeHypothesisCount==0)null
            else found.getLocale(0).takeIf{found.getConfidenceScore(it)>=.7f}?.let{locale(it.language)}
        }.getOrNull()
    }
}
