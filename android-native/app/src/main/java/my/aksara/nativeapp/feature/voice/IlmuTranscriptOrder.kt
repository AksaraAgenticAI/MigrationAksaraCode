package my.aksara.nativeapp.feature.voice

/** Keep the ASR provider's speech/commit order, not network completion order. */
internal class IlmuTranscriptOrder {
    private val order=mutableListOf<String>()
    private val results=linkedMapOf<String,String>()
    fun register(id:String,previous:String?=null){
        if(previous!=null&&previous!=id){
            if(previous !in order)order+=previous
            val old=order.indexOf(id)
            val before=order.indexOf(previous)
            if(old<0)order.add(before+1,id)
            else if(old!=before+1){
                order.removeAt(old)
                order.add(order.indexOf(previous)+1,id)
            }
        }else if(id !in order)order+=id
    }
    fun complete(id:String,text:String):Boolean{
        register(id)
        if(results.containsKey(id))return false
        results[id]=text.trim()
        return true
    }
    fun completed(id:String)=results.containsKey(id)
    val hasPending:Boolean get()=order.any{it !in results}
    val hasItems:Boolean get()=order.isNotEmpty()
    fun contiguous():String=order.takeWhile{results.containsKey(it)}.mapNotNull(results::get).filter(String::isNotBlank).joinToString(" ")
    /** An interrupted session may expose completed later words, with the failure separately reported. */
    fun partial():String=order.mapNotNull(results::get).filter(String::isNotBlank).joinToString(" ")
}

internal object IlmuPcmCommit {
    // 100 ms of mono PCM16 at 16 kHz.
    const val MIN_BYTES=3200
    fun silencePadding(bytesSinceCommit:Long,hasSpeech:Boolean):Int =
        if(!hasSpeech||bytesSinceCommit<=0L)0 else (MIN_BYTES-bytesSinceCommit).coerceIn(0L,MIN_BYTES.toLong()).toInt() and 1.inv()
    fun mayCommit(bytesSinceCommit:Long,hasSpeech:Boolean)=bytesSinceCommit>0&&hasSpeech
}
