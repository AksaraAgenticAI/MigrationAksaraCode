package my.aksara.nativeapp.feature.chat

/** Sara is a named assistant experience on the shared Adaptive/local chat path. */
internal object SaraPersonalAssistant {
    private val command = Regex("^/sara(?:\\s+|$)", RegexOption.IGNORE_CASE)
    private val marker = Regex("^sara:\\s*", RegexOption.IGNORE_CASE)

    const val instruction = my.aksara.nativeapp.core.network.SaraRequestIdentity.instruction

    /** Explicit opt-in prefix. The message remains visible in the local transcript. */
    fun route(text: String): String? {
        if (!command.containsMatchIn(text.trimStart())) return null
        val request = command.replaceFirst(text.trimStart(), "").trim()
        if (request.isBlank() || request.length > 20_000) return null
        return "Sara: $request"
    }

    /** A replay retains its admitted experience; older rows have no recorded identity. */
    fun admittedIdentity(question:String,selectedSara:Boolean,replaySara:Boolean?=null):Boolean = isSara(question) || (replaySara ?: selectedSara)

    private fun normalized(text:String)=text.trim().trimEnd('?','!','.').trim().lowercase(java.util.Locale.ROOT)
    fun identityQuestion(text:String)=normalized(text) in setOf("who are you","what is your name","introduce yourself","siapa awak","siapa kau","siapa anda","siapa sara","nama awak","apa nama awak","perkenalkan diri")
    fun englishIdentity(text:String)=normalized(text) in setOf("who are you","what is your name","introduce yourself")
    fun requested(text: String) = command.containsMatchIn(text.trimStart())

    fun isSara(text: String) = marker.containsMatchIn(text.trimStart())
    fun request(text: String) = if (isSara(text)) marker.replaceFirst(text.trimStart(), "").trim() else text
    fun forInference(text:String, sara:Boolean = isSara(text)) = if(sara)my.aksara.nativeapp.core.network.SaraRequestIdentity.wire(text) else text
}
