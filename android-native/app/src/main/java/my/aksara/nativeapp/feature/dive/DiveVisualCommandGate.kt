package my.aksara.nativeapp.feature.dive

/**
 * Evidence-only guard. Adapted from Skydive iOS/cell-use
 * `Runtime/Sources/PhoneProbeCore/SelectedSequenceGate.swift`
 * (Apache-2.0, Copyright 2026 Raynan Wuyep and cell-use contributors,
 * 10456012c84261a648005dc594c07bde4c5a5370).
 *
 * The original checks matching generation/step on acknowledgment, strictly
 * increasing frame timestamps and post-acceptance eligibility. Aksara uses
 * the core controller's unique action ID and native uptime timestamps, not
 * Skydive's transport, timing configuration, screen heuristics or session.
 *
 * No method here grants OS permission or starts a task. DiveRuntime remains
 * the only dispatch owner; this guard ties evidence to exactly one action.
 */
internal class DiveVisualCommandGate(private val commandId: String) {
    private enum class Phase { EMPTY, OBSERVED, PROVED, CLAIMED, ACKNOWLEDGED, CLOSED }
    private var phase = Phase.EMPTY
    private var lastFrameAt = -1L
    private var acknowledgedAt = -1L

    init { require(commandId.isNotBlank()) }

    /** First explicitly previewed capture. */
    @Synchronized fun observe(frameAt: Long): Boolean {
        if (phase != Phase.EMPTY || frameAt < 0) return false
        lastFrameAt = frameAt
        phase = Phase.OBSERVED
        return true
    }

    /** A separate, strictly newer, locally verified capture before dispatch. */
    @Synchronized fun freshProof(frameAt: Long): Boolean {
        if (phase != Phase.OBSERVED || frameAt <= lastFrameAt) return false
        lastFrameAt = frameAt
        phase = Phase.PROVED
        return true
    }

    /** Exact action can consume the preflight once, immediately before Android dispatch. */
    @Synchronized fun claim(id: String): Boolean {
        if (id != commandId || phase != Phase.PROVED) return false
        phase = Phase.CLAIMED
        return true
    }

    /**
     * Consume only the matching in-flight Android callback, once.
     * Cancellation or invalid clock is terminal with no later post-proof.
     * True means the callback was consumed, not that its gesture succeeded.
     */
    @Synchronized fun acknowledge(id: String, completed: Boolean, acknowledgedAt: Long): Boolean {
        if (id != commandId || phase != Phase.CLAIMED) return false
        if (acknowledgedAt < lastFrameAt) {
            phase = Phase.CLOSED
            return false
        }
        this.acknowledgedAt = acknowledgedAt
        phase = if (completed) Phase.ACKNOWLEDGED else Phase.CLOSED
        return true
    }

    /**
     * A visual observation from before the matching completion cannot verify
     * this gesture. A first eligible post-frame closes the proof ledger;
     * changed pixels are evidence only, never proof of an external outcome.
     */
    @Synchronized fun postProof(id: String, frameAt: Long): Boolean {
        if (id != commandId || phase != Phase.ACKNOWLEDGED || frameAt <= lastFrameAt ||
            frameAt < acknowledgedAt) return false
        lastFrameAt = frameAt
        phase = Phase.CLOSED
        return true
    }
}
