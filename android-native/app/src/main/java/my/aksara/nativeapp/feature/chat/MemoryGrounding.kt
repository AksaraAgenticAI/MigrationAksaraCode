package my.aksara.nativeapp.feature.chat

import java.util.Locale

/**
 * Structural grounding for model-proposed memory values. A value is accepted when its words occur,
 * in order and contiguously, in the user's own words. Case, spacing and punctuation are not part of
 * the meaning, so a proper name can be written naturally while no word can be invented. Nothing here
 * knows any language or any particular filler: deciding which words are the fact, and which are
 * laughter, hedging or social tail, is the model's semantic task; this only proves provenance.
 */
internal object MemoryGrounding {
    private val spaces=Regex("\\s+")
    fun words(text:String):List<String> {
        val out=ArrayList<String>()
        val current=StringBuilder()
        for(ch in text){
            if(Character.isLetterOrDigit(ch)||Character.getType(ch)==Character.NON_SPACING_MARK.toInt()||
                Character.getType(ch)==Character.COMBINING_SPACING_MARK.toInt())current.append(ch)
            else if(current.isNotEmpty()){out.add(current.toString().lowercase(Locale.ROOT));current.setLength(0)}
        }
        if(current.isNotEmpty())out.add(current.toString().lowercase(Locale.ROOT))
        return out
    }

    /** True when [span] is a contiguous run of [source]'s words. */
    fun supported(source:String,span:String):Boolean {
        val needle=words(span)
        if(needle.isEmpty())return false
        val haystack=words(source)
        if(needle.size>haystack.size)return false
        for(start in 0..haystack.size-needle.size){
            var all=true
            for(i in needle.indices)if(haystack[start+i]!=needle[i]){all=false;break}
            if(all)return true
        }
        return false
    }

    /** Surface form of a stored value: no dangling separators or spacing from the surrounding sentence. */
    fun surface(value:String):String {
        val trimmed=value.trim().trim{!Character.isLetterOrDigit(it)}
        return trimmed.split(spaces).filter{it.isNotEmpty()}.joinToString(" ")
    }
}
