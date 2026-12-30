package my.aksara.engine.voice

/**
 * A recognition session can emit a later item's final before an earlier committed item.
 * Wait for all currently observed utterances, then return their text in order. If the
 * user starts a second phrase while the first is still transcribing this is one combined turn,
 * not two competing paid model requests. Cleared and duplicate IDs never get replayed.
 */
internal class VoiceAsrTurnOrder {
    private val pending=linkedMapOf<String,String?>()
    private val finished=hashSetOf<String>()
    fun expect(id:String,previousId:String?=null){
        if(id in finished)return
        // Known speech_started order already wins; an optional previous ID adds
        // ordering information for a manually committed turn without a VAD event.
        if(pending.containsKey(id))return
        if(previousId!=null&&previousId in pending.keys){
            val ordered=linkedMapOf<String,String?>()
            pending.forEach{(key,value)->ordered[key]=value;if(key==previousId)ordered[id]=null}
            pending.clear();pending.putAll(ordered)
        }else pending[id]=null
    }
    fun complete(id:String,text:String):String?{
        if(id in finished||pending[id]!=null)return null
        expect(id)
        pending[id]=text
        if(pending.values.any{it==null})return null
        val transcript=pending.values.filterNotNull().map{it.trim()}.filter{it.isNotBlank()}.joinToString("\n")
        finished.addAll(pending.keys)
        pending.clear()
        return transcript
    }
    fun discardPending(){finished.addAll(pending.keys);pending.clear()}
    fun reset(){pending.clear();finished.clear()}
}
