package my.aksara.engine.voice

/** What a voice is given of a text, and how it is divided for the provider. */
object VoiceTtsText {
    private val address=Regex("https?://(?:www\\.)?([^\\s/)>\\]]+)[^\\s)>\\]]*")
    // Emoji, the joiners and tags inside them, and the signs that are drawn as pictures: a voice would read out their names.
    private val pictures=Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{231A}\\x{231B}\\x{2328}\\x{23CF}\\x{23E9}-\\x{23FF}\\x{FE0E}\\x{FE0F}\\x{200D}\\x{20E3}\\x{E0020}-\\x{E007F}]+")
    /** No marks a voice would spell out, no line ends, and of a web address only its site. */
    fun spoken(text:String):String=text.replace(address,"$1").replace(pictures," ").replace('_',' ').replace(Regex("-{2,}|\u2014")," \u2014 ").replace(Regex("\\s+")," ").trim()

    private val lineMarks=Regex("^\\s*(?:#{1,6}\\s+|>\\s*|[-+*]\\s+)+")
    private val wordMarks=Regex("\\*{2,}|`+|~~|(?<![\\w*])\\*(?=\\S)|(?<=\\S)\\*(?![\\w*])")
    /** A reply of Voice Chat as the model wrote it: its marks go too, and its lines stay apart. Empty when nothing in it is said. */
    fun live(text:String):String=text.lines().map{spoken(it.replace(lineMarks,"").replace(wordMarks,""))}
        .filter{line->line.any(Char::isLetterOrDigit)}.joinToString("\n")

    /** Split solely at provider wire limits. Keep every character; no fixed response-length budget. */
    fun parts(text:String,maxChars:Int=10_000):List<String> {
        require(maxChars in 2..10_000)
        val result=mutableListOf<String>()
        var start=0
        while(start<text.length){
            val end=endOfPart(text,start,maxChars)
            result.add(text.substring(start,end))
            start=end
        }
        return result.filter{it.isNotBlank()}
    }
    internal fun endOfPart(text:String,start:Int,maxChars:Int=10_000):Int {
        var end=minOf(start+maxChars,text.length)
        if(end<text.length){
            if(Character.isHighSurrogate(text[end-1])&&Character.isLowSurrogate(text[end]))end--
            val boundary=(end-1 downTo start+maxChars/2).firstOrNull{text[it].isWhitespace()}
            if(boundary!=null)end=boundary+1
        }
        return end
    }
}
