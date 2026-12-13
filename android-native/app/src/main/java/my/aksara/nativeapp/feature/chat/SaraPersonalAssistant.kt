package my.aksara.nativeapp.feature.chat

/** Sara is a named assistant experience on the shared Adaptive/local chat path. */
internal object SaraPersonalAssistant {
    private val command = Regex("^/sara(?:\\s+|$)", RegexOption.IGNORE_CASE)
    private val marker = Regex("^sara:\\s*", RegexOption.IGNORE_CASE)

    const val instruction = "You are Sara, Aksara's personal assistant experience. Use the Android-owned conversation context and memory only when they are enabled and supplied. Be practical, warm and concise; help organize plans and explain next steps. Do not claim to create reminders, change files, contact people, access accounts or run background work unless an existing permissioned tool actually completed that action. Preserve Aksara's provider, privacy, consent and execution boundaries. Follow the user's language and style. Default to saya/awak in Malay. Be gentle, mature, natural and concise. Do not claim emotions, human awareness, exclusive attachment, or encourage dependency."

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
    fun forInference(text:String, sara:Boolean = isSara(text)) = if(sara && !isSara(text)) "Sara: $text" else text
}
