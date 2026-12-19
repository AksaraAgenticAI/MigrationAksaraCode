package my.aksara.nativeapp.feature.voice

/** Final segments are retained in callback order. Partial previews never mutate them. */
internal class SpeechSegments {
    private var confirmed=""
    fun text():String=confirmed
    // Partial and final callbacks often disagree about boundary punctuation.
    private fun key(word:String)=word.trim { it in ".,!?;:。！？" }.ifEmpty{word}.lowercase()
    fun add(segment:String){
        val clean=segment.trim()
        if(clean.isBlank())return
        if(confirmed.isBlank()){confirmed=clean;return}
        if(clean.equals(confirmed,true)&&clean.contains(' ').not()){confirmed+=" "+clean;return}
        if(clean.equals(confirmed,true)||clean.startsWith(confirmed+" ",true)){confirmed=clean;return}
        val prior=confirmed.split(Regex("""\s+"""));val incoming=clean.split(Regex("""\s+"""))
        // Android services may repeat the previous segment's tail. Retain an
        // intentional repeated one-word utterance, but remove phrase overlap.
        val overlap=if(prior.size==1&&incoming.size==1)0 else
            (minOf(prior.size,incoming.size) downTo 1).firstOrNull{count->
                prior.takeLast(count).map(::key)==incoming.take(count).map(::key)
            }?:0
        confirmed=listOf(confirmed,incoming.drop(overlap).joinToString(" ")).filter{it.isNotBlank()}.joinToString(" ")
    }
    fun preview(partial:String):String{
        val clean=partial.trim()
        if(clean.isBlank())return confirmed
        if(confirmed.isBlank()||clean.startsWith(confirmed+" ",ignoreCase=true)||clean.equals(confirmed,true))return clean
        return SpeechSegments().also{it.add(confirmed);it.add(clean)}.text()
    }
}
