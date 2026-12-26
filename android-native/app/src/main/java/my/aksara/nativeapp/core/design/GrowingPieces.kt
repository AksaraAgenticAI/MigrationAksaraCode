package my.aksara.nativeapp.core.design

/** What reaches over an empty line: definitions of links, mathematics, and HTML that does not end there. */
private val reachesFurther=Regex("""(?im)^ {0,3}\[[^\]\n]+]:|<(?:pre|script|style|textarea|!--)""")
private val listMarker=Regex("""^\s*(?:[-+*]|\d{1,9}[.)])(?:\s|$)""")
/** A line that is still being written and may yet become a list. */
private val undecided=Regex("""^(?:[-+*]{1,2}|\d{1,9}[.)]?)$""")

/**
 * Cuts Markdown that is still growing where one block has certainly ended and the next begins, so that a piece before the
 * last never changes again by what is written after it. Together the pieces are the whole text; only the empty lines
 * between them are left out. Where that is not certain the text stays in one piece.
 */
internal fun growingPieces(source:String):List<String> {
    if(chatMathCandidate(source)||reachesFurther.containsMatchIn(source))return listOf(source)
    val pieces=ArrayList<String>()
    var start=0;var end=0;var at=0
    var afterEmpty=false;var list=false;var fence:String?=null
    while(at<source.length) {
        val stop=source.indexOf('\n',at).let{if(it<0)source.length else it}
        val line=source.substring(at,stop).removeSuffix("\r")
        val code=fence
        if(line.isBlank()){if(code==null)afterEmpty=true}
        else {
            val body=line.trimStart()
            if(code!=null){if(body.startsWith(code)&&body.trimEnd().all{it==code[0]})fence=null}
            else {
                val marked=listMarker.containsMatchIn(line)
                if(afterEmpty&&end>start&&!line[0].isWhitespace()&&!(marked&&list)&&!(stop==source.length&&undecided.matches(line.trimEnd()))){
                    pieces+=source.substring(start,end)
                    start=at;list=false
                }
                if(marked)list=true
                if(body.startsWith("```")||body.startsWith("~~~"))fence=body.takeWhile{it==body[0]}
            }
            afterEmpty=false;end=at+line.length
        }
        at=stop+1
    }
    pieces+=source.substring(start)
    return pieces
}
