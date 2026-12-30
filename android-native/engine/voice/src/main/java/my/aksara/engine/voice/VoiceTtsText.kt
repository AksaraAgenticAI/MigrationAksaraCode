package my.aksara.engine.voice

/** Split solely at provider wire limits. Keep every character; no fixed response-length budget. */
object VoiceTtsText {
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
