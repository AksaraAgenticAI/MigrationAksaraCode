package my.aksara.engine.voice

/**
 * How much of an answer was heard before the user spoke over it. The sound of each part is counted as it is queued, and
 * the play head says how far it came. What was never heard is not what the conversation goes on from.
 */
internal class HeardAnswer(val question:String,private val startFrame:Long,private val language:String) {
    private class Part(val text:String,val from:Long){var frames=0L;var whole=false}
    private val parts=mutableListOf<Part>()
    private var queued=0L
    /** The whole text, once the model finished it and it entered the conversation. */
    @Volatile var saved:String?=null

    @Synchronized fun part(text:String){parts.lastOrNull()?.whole=true;parts+=Part(text,queued)}
    @Synchronized fun sound(bytes:Int){val frames=bytes/2L;queued+=frames;parts.lastOrNull()?.let{it.frames+=frames}}
    @Synchronized fun partDone(){parts.lastOrNull()?.whole=true}

    /** Null when nothing was sent to be spoken, as with the sound off: then it was read, and nothing is known of it. */
    @Synchronized fun until(playHead:Long):String? {
        if(parts.isEmpty())return null
        val played=playHead-startFrame
        val text=StringBuilder()
        for(part in parts){
            val own=(played-part.from).coerceAtLeast(0L)
            if(own==0L)break
            if(part.whole&&own>=part.frames){text.append(part.text);continue}
            // The length of a part that is still arriving is unknown, so an ordinary pace stands in for it.
            val share=if(part.whole&&part.frames>0)own.toFloat()/part.frames
                else own/IlmuVoiceTransport.OUTPUT_HZ.toFloat()*(if(language=="zh")HAN_PER_SECOND else LETTERS_PER_SECOND)/part.text.length
            text.append(words(part.text,(part.text.length*share.coerceIn(0f,1f)).toInt()))
            break
        }
        return text.toString().trim()
    }
    private fun words(text:String,end:Int):String {
        if(end>=text.length)return text
        if(language=="zh")return text.take(end)
        return text.take(end).let{if(text[end].isWhitespace())it else it.substringBeforeLast(' ',"")}
    }
    companion object {
        const val CUT="…"
        private const val LETTERS_PER_SECOND=14f
        private const val HAN_PER_SECOND=4.5f
    }
}
