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

    /** An action inside the app goes straight to the session, which asks Android for the microphone itself. Only with
     * ILMU Voice Data off does the screen that offers to turn it on come first. */
    fun route(requested: String, cloudGranted: Boolean): String =
        when {
            requested == EXTERNAL_CONFIRM -> EXTERNAL_CONFIRM
            !cloudGranted && requested == "voice" -> "voice-permission"
            !cloudGranted && requested == "voice-audio" -> "voice-permission-audio"
            cloudGranted && requested == "voice-permission" -> "voice"
            cloudGranted && requested == "voice-permission-audio" -> "voice-audio"
            else -> requested
        }
}
