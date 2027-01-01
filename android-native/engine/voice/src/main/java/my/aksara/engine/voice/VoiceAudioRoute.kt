package my.aksara.engine.voice

import android.media.AudioDeviceInfo

/**
 * Deterministic communication route preferences.
 * Only devices offered by AudioManager.availableCommunicationDevices may be selected.
 * setCommunicationDevice selects the matching INPUT automatically when available.
 */
object VoiceAudioRoute {
    private val wired = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY)
    private val wireless = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID)

    fun wireless(type: Int): Boolean = type in wireless

    /** How long a headset may take to hand over its microphone before the phone's own is used, with a warning. */
    const val SETTLE_MS=3_000L
    /** A wireless call link is negotiated; every other route is there at once. */
    fun settles(type:Int?):Boolean=type!=null&&wireless(type)
    /** The microphone in use decides, not the connection that was asked for. */
    fun settled(chosen:Int?,input:Int?,waitedMs:Long):Boolean=
        !settles(chosen)||input!=null&&wireless(input)||waitedMs>=SETTLE_MS

    fun chooseType(available: List<Int>, current: Int?): Int? {
        // Keep the current route only if it can support bidirectional voice.
        // Wired HEADPHONES or generic USB media outputs may have no microphone,
        // and must not outrank an available Bluetooth / wired call headset.
        val duplexWired = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET)
        if (current != null && current in available &&
            (current in duplexWired || wireless(current))) return current
        return available.firstOrNull { it in duplexWired }
            ?: available.firstOrNull { it in wireless }
            ?: available.firstOrNull { it in wired }
            ?: available.firstOrNull { it == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: available.firstOrNull { it == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
    }

    /** Request the microphone of the chosen duplex accessory, never a random media-only output. */
    fun preferredMicrophoneType(outputType: Int?, inputTypes: List<Int>): Int? {
        val duplex = outputType != null && (wireless(outputType) ||
            outputType == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            outputType == AudioDeviceInfo.TYPE_USB_HEADSET)
        return outputType?.takeIf { duplex && it in inputTypes }
    }

    fun label(type: Int): String = when(type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Hands-Free"
        AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth LE"
        AudioDeviceInfo.TYPE_HEARING_AID -> "Alat pendengaran"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Earphone berwayar"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Headphone berwayar"
        AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "Audio USB"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker telefon"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece telefon"
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Mic telefon"
        else -> "Device audio"
    }

    fun mismatch(outputType: Int?, inputType: Int?): Boolean =
        outputType != null && (wireless(outputType) ||
            outputType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) && inputType != null &&
            !wireless(inputType)

    /** Compare observed capture/playback against the chosen communication accessory. */
    fun observedWarning(selectedType: Int?, inputType: Int?, outputType: Int?): String? {
        if (selectedType != null && wireless(selectedType)) {
            if (outputType == null || inputType == null)
                return "The Bluetooth route is not confirmed for input and output."
            if (!wireless(outputType))
                return "Bluetooth is selected, but the sound still comes from another device."
            if (!wireless(inputType))
                return "The sound uses Bluetooth, but the microphone in use is not the Bluetooth one."
        }
        if (outputType == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
            return "Bluetooth media is in use without a confirmed two-way call route."
        if (outputType != null && wireless(outputType) && inputType == null)
            return "The Bluetooth output is confirmed; the microphone in use is not."
        if (mismatch(outputType,inputType))
            return "The sound comes out over Bluetooth, but the microphone is on another device."
        return null
    }
}
