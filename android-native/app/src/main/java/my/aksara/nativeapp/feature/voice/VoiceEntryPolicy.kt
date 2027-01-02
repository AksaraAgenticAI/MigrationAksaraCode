package my.aksara.nativeapp.feature.voice

/** External navigation is never an authorization to start a fresh microphone session. */
internal object VoiceEntryPolicy {
    const val EXTERNAL_CONFIRM = "voice-external-confirm"
    val confirmationRoutes = setOf(EXTERNAL_CONFIRM, "voice-permission", "voice-permission-audio")
    val activeRoutes = setOf("voice", "voice-audio")

    /** A shortcut or Intent may navigate; only an in-app owner tap can start capture. */
    fun externalVoiceRoute(currentRoute: String?, live: Boolean = false): String? =
        // A conversation that goes on was started by such a tap, so its notification leads back to it.
        if (currentRoute in activeRoutes) null else if (live) "voice" else EXTERNAL_CONFIRM

    /** Internal actions can go directly to an already-authorized voice session; missing cloud
     * consent always enters a disclosure screen, even if Android microphone access is granted. */
    fun route(requested: String, microphoneGranted: Boolean, cloudGranted: Boolean): String =
        when {
            requested == EXTERNAL_CONFIRM -> EXTERNAL_CONFIRM
            !cloudGranted && requested == "voice" -> "voice-permission"
            !cloudGranted && requested == "voice-audio" -> "voice-permission-audio"
            microphoneGranted && cloudGranted && requested == "voice-permission" -> "voice"
            microphoneGranted && cloudGranted && requested == "voice-permission-audio" -> "voice-audio"
            else -> requested
        }
}
