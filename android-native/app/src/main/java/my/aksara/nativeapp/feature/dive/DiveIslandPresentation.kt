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
    const val LABEL = "Dive Deeper"
    const val PAGE = "settings:Dive Deeper"

    fun sessionVisible(phase: String?) = phase in setOf(
        "observing", "planning", "awaiting_confirmation", "executing",
        "verifying", "completed", "failed",
    )

    /** An unrelated primary activity (including recovery) retains its controls. */
    fun secondaryStopVisible(primaryLabel: String, expanded: Boolean, active: Boolean, cancellable: Boolean) =
        primaryLabel != LABEL && !expanded && active && cancellable

    fun status(phase: String?, voice: String?, english: Boolean): String? {
        fun text(en: String, ms: String) = if (english) en else ms
        return when (phase) {
            "planning" -> text("Planning device task", "Merancang tugasan peranti")
            "awaiting_confirmation" -> text("Approval required", "Kelulusan diperlukan")
            "executing" -> text("Executing device action", "Melaksanakan tindakan peranti")
            "verifying" -> text("Verifying action", "Mengesahkan tindakan")
            "completed" -> text("Task complete", "Tugasan selesai")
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
