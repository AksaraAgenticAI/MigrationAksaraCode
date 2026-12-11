package my.aksara.nativeapp.feature.chat

/** Deterministic local operations are explicit and never invoke provider inference. */
internal object NativeExecutionIntent {
    const val MODEL="native-execution-v1"
    private val prefix=Regex("""^/agent\s+""",RegexOption.IGNORE_CASE)
    private val export=Regex("""^(?:export (?:the )?(?:attached |extracted )?text as|convert extracted text to|eksport teks lampiran sebagai)\s+(pdf|docx|txt)[.!]?$""",RegexOption.IGNORE_CASE)
    fun objective(text:String)=text.trim().replaceFirst(prefix,"").trim()
    fun documentKind(text:String):AutonomousCore.Kind?=when(export.matchEntire(objective(text))?.groupValues?.get(1)?.lowercase(java.util.Locale.ROOT)){
        "pdf"->AutonomousCore.Kind.PDF
        "docx"->AutonomousCore.Kind.DOCX
        "txt"->AutonomousCore.Kind.TEXT
        else->null
    }
    private val trimAudio=Regex("""^(?:trim audio from|potong audio dari)\s+([0-9]{1,3})\s+(?:to|hingga)\s+([0-9]{1,3})\s*(?:seconds?|saat|s)[.!]?$""",RegexOption.IGNORE_CASE)
    data class AudioWindow(val startSeconds:Int,val endSeconds:Int){
        init{require(startSeconds in 0..599&&endSeconds in 1..600&&endSeconds>startSeconds){"Audio trim requires 0 <= start < end <= 600 seconds."}}
        val startUs get()=startSeconds*1_000_000L
        val endUs get()=endSeconds*1_000_000L
    }
    private fun trimMatch(text:String)=trimAudio.matchEntire(objective(text))
    fun audioWindow(text:String):AudioWindow?=trimMatch(text)?.let{AudioWindow(it.groupValues[1].toInt(),it.groupValues[2].toInt())}
    fun mediaKind(text:String):AutonomousCore.Kind?=if(trimMatch(text)!=null)AutonomousCore.Kind.AUDIO else when(objective(text).trimEnd('.','!').lowercase(java.util.Locale.ROOT)){
        "mute video","mute attached video","buang audio video"->AutonomousCore.Kind.VIDEO
        "extract audio as m4a","extract audio from attached video","ekstrak audio sebagai m4a"->AutonomousCore.Kind.AUDIO
        else->null
    }
    fun matches(text:String)=NativeImageResize.edge(objective(text))!=null||NativeImageResize.rotation(objective(text))!=null||NativeImageResize.crop(objective(text))!=null||documentKind(text)!=null||mediaKind(text)!=null
}
