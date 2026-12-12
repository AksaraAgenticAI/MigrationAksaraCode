package my.aksara.nativeapp.feature.voice

/** Final segments are retained in callback order. Partial previews never mutate them. */
internal class SpeechSegments {
    private var confirmed=""
    fun text():String=confirmed
    fun add(segment:String){
        val clean=segment.trim()
        if(clean.isNotBlank())confirmed=listOf(confirmed,clean).filter{it.isNotBlank()}.joinToString(" ").take(20000)
    }
    fun preview(partial:String):String{
        val clean=partial.trim()
        if(clean.isBlank())return confirmed
        if(confirmed.isBlank()||clean.startsWith(confirmed+" ",ignoreCase=true)||clean.equals(confirmed,true))return clean.take(20000)
        return (confirmed+" "+clean).take(20000)
    }
}
