package my.aksara.engine.voice

import android.media.AudioDeviceInfo

/** Real observed duplex route and current Android effect enabled state; not an acoustic measurement. */
internal data class VoiceAgentDuplexEvidence(
    val communicationId: Int?,
    val communicationType: Int?,
    val inputType: Int?,
    val outputType: Int?,
    val aecEnabled: Boolean,
)

enum class VoiceAgentWorkPhase { LISTENING, PLANNING, ACTING, VERIFYING, APPROVAL, PAUSED, SPEAKING }

internal object VoiceAgentBargeInPolicy {
    fun allows(phase: VoiceAgentWorkPhase, playbackActive: Boolean, localTts: Boolean,
        route: VoiceAgentDuplexEvidence?): Boolean {
        if (!playbackActive && phase != VoiceAgentWorkPhase.SPEAKING) return true
        // Installed Android TTS has no observed AudioTrack route here.
        if (localTts || route == null || route.communicationId == null || route.inputType == null ||
            route.outputType == null || route.communicationType != route.outputType) return false
        return when (route.outputType) {
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> route.inputType == AudioDeviceInfo.TYPE_WIRED_HEADSET
            AudioDeviceInfo.TYPE_USB_HEADSET -> route.inputType == AudioDeviceInfo.TYPE_USB_HEADSET
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> route.inputType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            AudioDeviceInfo.TYPE_BLE_HEADSET -> route.inputType == AudioDeviceInfo.TYPE_BLE_HEADSET
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> route.inputType == AudioDeviceInfo.TYPE_BUILTIN_MIC
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE ->
                route.inputType == AudioDeviceInfo.TYPE_BUILTIN_MIC && route.aecEnabled
            else -> false
        }
    }
}
