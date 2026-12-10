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
    fun mediaKind(text:String):AutonomousCore.Kind?=when(objective(text).trimEnd('.','!').lowercase(java.util.Locale.ROOT)){
        "mute video","mute attached video","buang audio video"->AutonomousCore.Kind.VIDEO
        "extract audio as m4a","extract audio from attached video","ekstrak audio sebagai m4a"->AutonomousCore.Kind.AUDIO
        else->null
    }
    fun matches(text:String)=NativeImageResize.edge(objective(text))!=null||NativeImageResize.rotation(objective(text))!=null||documentKind(text)!=null||mediaKind(text)!=null
}
