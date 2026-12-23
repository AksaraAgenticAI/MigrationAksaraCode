package my.aksara.nativeapp.feature.writing

/** Ordered, non-overlapping strike ranges. */
internal object Strikes {
    fun normalise(strikes:List<Strike>,length:Int):List<Strike> {
        val out=mutableListOf<Strike>()
        strikes.map{Strike(it.start.coerceIn(0,length),it.end.coerceIn(0,length))}.filter{it.end>it.start}.sortedBy{it.start}.forEach{next->
            val last=out.lastOrNull()
            if(last!=null&&next.start<=last.end)out[out.lastIndex]=Strike(last.start,maxOf(last.end,next.end)) else out+=next
        }
        return out
    }
    /** Follows an edit that replaced [removed] characters at [at] with [inserted] new ones; new text is never struck. */
    fun shift(strikes:List<Strike>,at:Int,removed:Int,inserted:Int,length:Int):List<Strike> {
        if(strikes.isEmpty())return strikes
        val end=at+removed;val delta=inserted-removed
        return normalise(strikes.flatMap{strike->
            val before=Strike(strike.start,minOf(strike.end,at))
            val after=Strike(maxOf(strike.start,end)+delta,strike.end+delta)
            listOf(before,after).filter{it.end>it.start}
        },length)
    }
}

internal enum class TypeKey { NONE,KEY,SPACE,RETURN,BACK }

/** [altered] means the page differs from what the keyboard proposed, so its editing session must be told. */
internal data class TypedPage(val text:String,val strikes:List<Strike>,val selectionStart:Int,val selectionEnd:Int,val key:TypeKey,val altered:Boolean)

/**
 * Turns an edit proposed by any input method (key, paste, dictation, autofill) into what the page keeps.
 *
 * Without backspace, characters are never removed: they are struck and the carriage steps back over them. The next
 * character lands after the struck run, as on paper. Text the keyboard is still composing has not reached the paper yet,
 * so edits inside [composing] stay free; Chinese, Japanese and Korean input depend on that.
 */
internal fun typeOnPage(text:String,strikes:List<Strike>,proposed:String,selectionStart:Int,selectionEnd:Int,
    noBackspace:Boolean,composing:IntRange?=null):TypedPage {
    if(proposed==text)return TypedPage(text,strikes,selectionStart,selectionEnd,TypeKey.NONE,false)
    // The caret sits at the end of an edit, which settles which of several equal characters changed.
    val caret=selectionEnd.coerceIn(0,proposed.length)
    val tail=proposed.length-caret
    val suffix=if(tail<=text.length&&text.regionMatches(text.length-tail,proposed,caret,tail))tail else {
        var same=0;val limit=minOf(text.length,proposed.length)
        while(same<limit&&text[text.length-1-same]==proposed[proposed.length-1-same])same++
        same
    }
    var at=0;val room=minOf(text.length,proposed.length)-suffix
    while(at<room&&text[at]==proposed[at])at++
    val removedEnd=text.length-suffix;val inserted=proposed.substring(at,proposed.length-suffix)
    val removed=removedEnd-at
    val key=when{
        inserted.isEmpty()->TypeKey.BACK
        inserted.last()=='\n'->TypeKey.RETURN
        inserted.last().isWhitespace()->TypeKey.SPACE
        else->TypeKey.KEY
    }
    val unprinted=composing!=null&&at>=composing.first&&removedEnd<=composing.last+1
    if(!noBackspace||removed==0&&strikes.none{it.start==at}||unprinted)
        return TypedPage(proposed,Strikes.shift(strikes,at,removed,inserted.length,proposed.length),selectionStart,selectionEnd,key,false)
    if(removed==0){
        val run=strikes.first{it.start==at}
        val page=text.substring(0,run.end)+inserted+text.substring(run.end)
        val place=run.end+inserted.length
        return TypedPage(page,Strikes.shift(strikes,run.end,0,inserted.length,page.length),place,place,key,true)
    }
    val page=text.substring(0,removedEnd)+inserted+text.substring(removedEnd)
    val struck=(at until removedEnd).filter{!text[it].isWhitespace()}.map{Strike(it,it+1)}
    val marks=Strikes.normalise(Strikes.shift(strikes,removedEnd,0,inserted.length,page.length)+struck,page.length)
    val place=if(inserted.isEmpty())at else removedEnd+inserted.length
    return TypedPage(page,marks,place,place,key,true)
}

/** Rings once per line, when typing brings the carriage into the last few characters before the right margin. */
internal class MarginBell {
    private var line=-1
    private var rung=false
    fun reached(currentLine:Int,x:Float,width:Float,zone:Float,typed:Boolean):Boolean {
        val near=width>zone&&x>=width-zone
        if(currentLine!=line){line=currentLine;rung=near&&!typed}
        if(!near){rung=false;return false}
        if(rung||!typed)return false
        rung=true
        return true
    }
}

/** Languages whose keyboards build a character from several keys; committing each key would make them unusable. */
internal fun composesCharacters(languageTag:String?):Boolean {
    val language=languageTag?.substringBefore('-')?.substringBefore('_')?.lowercase()?.takeIf{it.isNotBlank()}?:return true
    return language !in setOf("en","ms","id","in","fr","de","es","pt","it","nl","sv","da","nb","no","fi","pl","tr","ro","tl","fil","sw","af","sq","ca","eu","gl","hr","cs","sk","sl","hu","et","lv","lt","is","ga","cy")
}
