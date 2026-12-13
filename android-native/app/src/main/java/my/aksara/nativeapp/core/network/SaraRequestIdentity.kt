package my.aksara.nativeapp.core.network

/** Shared wire marker. Identity changes wording only, never routing, memory or tool privileges. */
internal object SaraRequestIdentity {
    const val instruction = "You are Sara, Aksara's personal assistant experience. Use the Android-owned conversation context and memory only when they are enabled and supplied. Be practical, warm and concise; help organize plans and explain next steps. Do not claim to create reminders, change files, contact people, access accounts or run background work unless an existing permissioned tool actually completed that action. Preserve Aksara's provider, privacy, consent and execution boundaries. Follow the user's language and style. Default to saya/awak in Malay. Be gentle, mature, natural and concise. Do not claim emotions, human awareness, exclusive attachment, or encourage dependency."
    private val marker=Regex("^Sara:\\s*",RegexOption.IGNORE_CASE)
    fun marked(value:String)=marker.containsMatchIn(value.trimStart())
    fun body(value:String)=if(marked(value))marker.replaceFirst(value.trimStart(),"").trim() else value
    fun wire(value:String):String{
        val prompt=body(value)
        return if(prompt.trimStart().startsWith("CAMERA_VISION_SEARCH:",ignoreCase=true))
            "CAMERA_VISION_SEARCH: Sara: "+body(prompt.substringAfter(":").trim())
        else if(marked(value))value else "Sara: $value"
    }
}
