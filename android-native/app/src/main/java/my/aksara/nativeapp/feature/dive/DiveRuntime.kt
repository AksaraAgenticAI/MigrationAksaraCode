package my.aksara.nativeapp.feature.dive

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-local user-owned session. No screen content is written to disk. */
internal object DiveRuntime {
    internal data class Snapshot(
        val session: DiveSession = DiveSession(),
        val revision: Long = 0,
        val packageName: String = "",
        val elements: List<DiveElement> = emptyList(),
    )

    private val mutable = MutableStateFlow(Snapshot())
    val state = mutable.asStateFlow()

    @Synchronized fun begin(): Snapshot = Snapshot(session = mutable.value.session.begin()).also { mutable.value = it }

    @Synchronized fun stop(): Snapshot = Snapshot(session = mutable.value.session.cancel()).also { mutable.value = it }

    @Synchronized fun observe(generation: Long, packageName: String, elements: List<DiveElement>): Snapshot {
        val old = mutable.value
        if (old.session.generation != generation || old.session.phase != DivePhase.OBSERVING) return old
        return old.copy(revision = old.revision + 1, packageName = packageName,
            elements = elements.take(80)).also { mutable.value = it }
    }
}

/** Only safe, bounded metadata. Passwords and editable values never enter this type. */
internal data class DiveElement(
    val index: Int,
    val label: String,
    val action: String,
)
