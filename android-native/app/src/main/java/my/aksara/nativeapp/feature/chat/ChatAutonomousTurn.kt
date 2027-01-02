package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.network.ChatApi

/**
 * One entry into the autonomous runner for typed proposals, continued tasks and fixed on-device conversions.
 * A conversion never asks ([run] mayAsk = false). Paid media and agent permissions are approved inside the runner,
 * never by the proposal.
 */
internal class ChatAutonomousTurn(private val host: ChatTurnHost, private val observe: (answerId: String) -> Unit) {
    suspend fun run(turn: ChatTurn, api: ChatApi, eligible: Boolean, attachment: ActiveAttachment? = turn.attachment,
        task: AutonomousCore.Task? = null, mayAsk: Boolean = true): ChatAutonomousTurnRunner.Outcome {
        observe(turn.assistant.id)
        host.state.update { it.copy(responsePhase = "native_tool", executionTools = mapOf("autonomous.plan" to "queued")) }
        return ChatAutonomousTurnRunner.run(host.app, api, turn.assistant.id, turn.question, eligible, attachment, turn.input.documentText,
            approve = if (mayAsk) { proposal -> if (turn.isCurrent) host.decide(proposal) else ApprovalChoice.DENY } else null,
            hasInlineMediaOrUploads = turn.input.hasMediaOrUploads,
            typedTask = task,
            progress = host.toolProgress(turn),
            markUnavailable = { if (turn.isCurrent) host.state.update { it.withUnfinishedToolsUnavailable() } })
    }

    companion object { const val MODEL = "autonomous-runtime-v25" }
}
