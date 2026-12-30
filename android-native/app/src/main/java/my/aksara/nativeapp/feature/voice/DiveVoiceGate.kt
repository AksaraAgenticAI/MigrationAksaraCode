package my.aksara.nativeapp.feature.voice

import my.aksara.nativeapp.feature.dive.DiveSession
import java.util.UUID

/** Background capture can only inherit the same user-started Dive session. */
internal object DiveVoiceGate {
    fun admit(session: DiveSession, microphoneGranted: Boolean, ilmuConsent: Boolean): Boolean =
        session.isActive && microphoneGranted && ilmuConsent
}

/**
 * One-use service-launch capability, not a second Dive session. A process-local ticket
 * cannot be replayed after Stop, a replacement session, or process death. In particular
 * a stale notification Stop cannot stop a newer voice/service owner.
 */
internal class DiveVoiceAdmission {
    data class Ticket(val id: String, val generation: Long)
    private enum class Phase { PENDING, ACTIVE, REVOKED }
    private data class Admission(val ticket: Ticket, val phase: Phase)
    @Volatile private var admission: Admission? = null

    @Synchronized fun reserve(session: DiveSession, microphone: Boolean, consent: Boolean, visible: Boolean): Ticket? {
        if (!visible || admission != null || !DiveVoiceGate.admit(session, microphone, consent)) return null
        return Ticket(UUID.randomUUID().toString(), session.generation).also { admission = Admission(it, Phase.PENDING) }
    }

    @Synchronized fun consume(ticket: Ticket, session: DiveSession, microphone: Boolean, consent: Boolean): Boolean {
        if (admission != Admission(ticket, Phase.PENDING) || ticket.generation != session.generation ||
            !DiveVoiceGate.admit(session, microphone, consent)) return false
        admission = Admission(ticket, Phase.ACTIVE)
        return true
    }

    fun authorizes(ticket: Ticket, session: DiveSession): Boolean {
        val current = admission ?: return false
        return current.ticket == ticket && current.phase == Phase.ACTIVE &&
            ticket.generation == session.generation && session.isActive
    }

    fun current(): Ticket? = admission?.ticket

    @Synchronized fun revoke(ticket: Ticket): Boolean {
        if (admission?.ticket != ticket) return false
        admission = Admission(ticket, Phase.REVOKED)
        return true
    }

    @Synchronized fun finish(ticket: Ticket): Boolean {
        if (admission?.ticket != ticket) return false
        admission = null
        return true
    }
}
