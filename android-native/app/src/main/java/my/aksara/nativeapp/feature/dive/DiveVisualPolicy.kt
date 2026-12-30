package my.aksara.nativeapp.feature.dive

import my.aksara.nativeapp.core.network.NativeSensitiveInput
import java.util.UUID

/** A local observation grant for one frozen window image. It grants no device action or cloud transfer. */
internal object DiveVisualPolicy {
    data class Ticket(val id: String, val generation: Long, val revision: Long, val packageName: String, val windowId: Int)

    fun supported(api: Int) = api >= 34

    fun bind(snapshot: DiveRuntime.Snapshot, api: Int): Ticket? {
        val screen = snapshot.screen
        if (!supported(api) || !snapshot.session.isActive || snapshot.session.taskRunning ||
            screen.protectedSurface || screen.packageName.isBlank() || screen.windowId < 0 ||
            screen.elements.any { it.editable }) return null
        return Ticket(UUID.randomUUID().toString(), snapshot.session.generation, snapshot.revision,
            screen.packageName, screen.windowId)
    }

    fun matches(ticket: Ticket, snapshot: DiveRuntime.Snapshot, live: DiveScreen): Boolean =
        snapshot.session.isActive && !snapshot.session.taskRunning &&
            snapshot.session.generation == ticket.generation && snapshot.revision == ticket.revision &&
            !live.protectedSurface && live.packageName == ticket.packageName && live.windowId == ticket.windowId &&
            live.elements.none { it.editable } && snapshot.screen == live

    fun mayDeliver(ticket: Ticket, active: Ticket?, snapshot: DiveRuntime.Snapshot, live: DiveScreen): Boolean =
        ticket == active && matches(ticket, snapshot, live)

    /** A preview is created only after local OCR. A cloud click consumes this exact candidate. */
    fun mayShare(ticket: Ticket, active: Ticket?, candidate: Ticket?, busy: Boolean,
        snapshot: DiveRuntime.Snapshot, live: DiveScreen): Boolean =
        candidate == ticket && !busy && mayDeliver(ticket, active, snapshot, live)

    /** OCR is not a privacy guarantee. Withhold the image if any recognized sensitive line is found. */
    fun protectsImage(ocr: String): Boolean = ocr.lineSequence().any {
        DiveObservationPolicy.sensitiveLabel(it) || NativeSensitiveInput.connectorPayloadDetected(it)
    }
}
