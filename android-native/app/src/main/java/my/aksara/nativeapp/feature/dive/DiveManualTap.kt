package my.aksara.nativeapp.feature.dive

/** A direct user tap on a specific observed control. Never accepts model instructions. */
internal data class DiveManualTap(
    val generation: Long,
    val revision: Long,
    val packageName: String,
    val index: Int,
    val label: String,
)

internal object DiveManualTapGate {
    fun matches(snapshot: DiveRuntime.Snapshot, tap: DiveManualTap): Boolean =
        snapshot.session.isActive && !snapshot.session.taskRunning &&
            snapshot.session.generation == tap.generation &&
            snapshot.revision == tap.revision &&
            snapshot.packageName == tap.packageName &&
            tap.index in snapshot.elements.indices &&
            snapshot.elements[tap.index].index == tap.index &&
            snapshot.elements[tap.index].label == tap.label &&
            snapshot.elements[tap.index].action == "tap" &&
            !DiveObservationPolicy.ownerOnlyCommit(tap.label) &&
            snapshot.elements.count { it.label == tap.label && it.action == "tap" } == 1
}
