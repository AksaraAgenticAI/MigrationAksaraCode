package my.aksara.nativeapp.feature.chat

/**
 * The one way a turn is finished by the device itself instead of a provider: fills the waiting answer, records which
 * local component produced it, and hands the turn to finalization.
 *
 * [researchStatus] and [toolsUsed] stay untouched on the message when they are not given.
 */
internal fun ChatState.answeredLocally(
    assistantId: String,
    text: String,
    model: String,
    succeeded: Boolean = true,
    researchStatus: String? = null,
    toolsUsed: List<String>? = null,
): ChatState = copy(
    messages = messages.map {
        if (it.id == assistantId) it.copy(
            text = text, incomplete = false, provider = LOCAL_PROVIDER, model = model,
            researchStatus = researchStatus ?: it.researchStatus,
            toolsUsed = toolsUsed ?: it.toolsUsed,
        ) else it
    },
    lastProvider = LOCAL_PROVIDER,
    lastModel = model,
    completedRequests = completedRequests + if (succeeded) 1 else 0,
    failedRequests = failedRequests + if (succeeded) 0 else 1,
    responsePhase = "finalizing",
)

/** A finished autonomous task. A failed run that produced no artifact reports no tool. */
internal fun ChatState.answeredByRunner(assistantId: String, result: ChatAutonomousTurnRunner.Outcome, model: String): ChatState =
    answeredLocally(
        assistantId, result.text, model, succeeded = result.success,
        researchStatus = if (result.success) "native_observation" else "native_unavailable",
        toolsUsed = result.reportedTools(),
    ).let{state->state.copy(error=null,nativeTrace=state.nativeTrace?.let{it.copy(audit=it.audit+result.audit)},
        messages=if(!result.partial)state.messages else state.messages.map{if(it.id==assistantId)it.copy(incomplete=true,failureClass="partial") else it})}

internal fun ChatAutonomousTurnRunner.Outcome.reportedTools(): List<String> =
    if (responseTool == "autonomous.artifact" && !success) emptyList() else listOf(responseTool)

/** Work that was announced but never ran is shown as unavailable, not as still running. */
internal fun ChatState.withUnfinishedToolsUnavailable(): ChatState =
    copy(executionTools = executionTools.mapValues { (_, status) -> if (status in setOf("queued", "running")) "unavailable" else status })

private const val LOCAL_PROVIDER = "aksara_local"
