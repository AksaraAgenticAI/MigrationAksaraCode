package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The phase is read from the session owner, not an animation or screen label.
 * Only these fixed status values leave the session for NativeRuntimeBus.
 */
internal object DiveIslandPresentation {
    const val MODULE = "dive.session"
    const val VOICE_MODULE = "dive.voice"
    const val AGENT_MODE_MODULE = "dive.voice.mode"
    const val LABEL = "Dive Deeper"
    const val PAGE = "settings:Dive Deeper"

    fun sessionVisible(phase: String?) = phase in setOf(
        "observing", "planning", "awaiting_confirmation", "executing",
        "verifying", "paused", "completed", "failed",
    )

    /** An unrelated primary activity (including recovery) retains its controls. */
    fun secondaryStopVisible(primaryLabel: String, expanded: Boolean, active: Boolean, cancellable: Boolean) =
        primaryLabel != LABEL && !expanded && active && cancellable

    fun status(phase: String?, voice: String?, english: Boolean, agentMode: Boolean = false): String? {
        fun text(en: String, ms: String) = if (english) en else ms
        if (agentMode && sessionVisible(phase)) {
            // Active local approval/execution has priority, but a terminal task must
            // not conceal the still-enabled next-utterance microphone mode.
            return when (phase) {
                "planning" -> text("Agent · Planning", "Ejen · Merancang")
                "awaiting_confirmation" -> text("Agent · Approval required", "Ejen · Kelulusan diperlukan")
                "executing" -> text("Agent · Executing", "Ejen · Melaksanakan")
                "verifying" -> text("Agent · Verifying", "Ejen · Mengesahkan")
                "paused" -> text("Agent · Task paused", "Ejen · Tugasan dijeda")
                else -> when (voice) {
                    "listening" -> text("Agent listening", "Ejen mendengar")
                    "thinking" -> text("Agent thinking", "Ejen berfikir")
                    "speaking" -> text("Agent speaking", "Ejen bercakap")
                    "connecting", "reconnecting" -> text("Connecting agent", "Menyambung ejen")
                    "paused" -> text("Agent paused", "Ejen dijeda")
                    else -> text("Hands-free agent active", "Ejen bebas tangan aktif")
                }
            }
        }
        return when (phase) {
            "planning" -> text("Planning device task", "Merancang tugasan peranti")
            "awaiting_confirmation" -> text("Approval required", "Kelulusan diperlukan")
            "executing" -> text("Executing device action", "Melaksanakan tindakan peranti")
            "verifying" -> text("Verifying action", "Mengesahkan tindakan")
            "paused" -> text("Device task paused", "Tugasan peranti dijeda")
            "completed" -> text("Task result ready", "Hasil tugasan tersedia")
            "failed" -> text("Task needs attention", "Tugasan memerlukan perhatian")
            "observing" -> when (voice) {
                "listening" -> text("ILMU listening", "ILMU mendengar")
                "thinking" -> text("ILMU thinking", "ILMU berfikir")
                "speaking" -> text("ILMU speaking", "ILMU bercakap")
                "connecting", "reconnecting" -> text("Connecting ILMU Voice", "Menyambung ILMU Voice")
                "paused" -> text("ILMU Voice paused", "ILMU Voice dijeda")
                else -> text("Dive ready", "Dive sedia")
            }
            else -> null
        }
    }
}

/** One visual host at a time: the in-app island when resumed, otherwise the system overlay. */
internal object DiveIslandHost {
    private var owner: Any? = null
    private val mutable = MutableStateFlow(false)
    val visible = mutable.asStateFlow()

    fun attach(current: Any, resumed: Boolean) {
        owner = current
        mutable.value = resumed
    }

    fun update(current: Any, resumed: Boolean) {
        if (owner === current) mutable.value = resumed
    }

    fun detach(current: Any) {
        if (owner === current) {
            owner = null
            mutable.value = false
        }
    }
}
