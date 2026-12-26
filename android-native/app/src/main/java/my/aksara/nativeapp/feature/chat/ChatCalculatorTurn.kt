package my.aksara.nativeapp.feature.chat

import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.*

internal typealias PersonalRoute = Pair<PersonalProviderVault.Access, PersonalProviderVault.Credential>

/** Arithmetic answered by the gateway calculator, and accepted only with a receipt that matches the expression. */
internal class ChatCalculatorTurn(private val host: ChatTurnHost) {
    private val state get() = host.state

    /** A direct calculator request is independent of the selected model. No history, notes, attachment or prose is sent. */
    suspend fun answerDirect(turn: ChatTurn, expression: String) {
        val started = SystemClock.elapsedRealtime()
        state.update { it.copy(responsePhase = "native_tool", executionTools = mapOf("native_calculator" to "running"),
            nativeTrace = NativeRequestTrace("math", "none", "default", "direct", 0, 0, false, false, 0,
                requestId = turn.requestId, mode = turn.mode, audit = mapOf("Transport" to "Shared Gateway calculator"))) }
        val verified = compute(expression)
        currentCoroutineContext().ensureActive()
        if (!turn.isCurrent) return
        val observed = verified != null
        val reply = if (observed) appText("Calculator result: $verified\n\n*Worked out by the Aksara Gateway calculator, not by a model.*","Hasil calculator: $verified\n\n*Dikira oleh calculator Aksara Gateway, bukan inferens model.*")
            else appText("The Aksara calculator could not confirm a result. No model was asked instead.","Calculator Aksara belum dapat mengesahkan hasil. Tiada inferens model atau fallback diminta.")
        val used = if (observed) listOf("native_calculator") else emptyList()
        val status = if (observed) "native_observation" else "native_unavailable"
        val evidence = if (observed) "native_observation" else "no_external_evidence"
        state.update { v ->
            val answered = v.answeredLocally(turn.assistant.id, reply, CALCULATOR, succeeded = observed, researchStatus = status, toolsUsed = used)
            answered.copy(
                messages = answered.messages.map { if (it.id == turn.assistant.id) it.copy(evidenceLevel = evidence) else it },
                lastResearchStatus = status, lastToolsUsed = used, lastEvidenceLevel = evidence,
                executionTools = mapOf("native_calculator" to if (observed) "returned" else "unavailable"),
                lastRequestMs = SystemClock.elapsedRealtime() - started,
                nativeTrace = v.nativeTrace?.copy(outcome = if (observed) "done" else "unavailable", provider = "aksara_local",
                    model = CALCULATOR, http = if (observed) 200 else null, latencyMs = SystemClock.elapsedRealtime() - started))
        }
    }

    /** The owner asked for a real function call: the selected model requests the calculator and the gateway computes. */
    suspend fun answerThroughModel(turn: ChatTurn, expression: String, personalRoute: PersonalRoute?, plan: ChatGptPlanModel) {
        val started = SystemClock.elapsedRealtime()
        val requested = personalRoute?.second?.profile?.let { "byok_" + it.provider } ?: "chatgpt_plan"
        val requestedModel = personalRoute?.second?.profile?.model ?: plan.id
        state.update { it.copy(responsePhase = "native_tool", executionTools = mapOf("provider_function_request" to "running"),
            nativeTrace = NativeRequestTrace("technical", "model default", "default", "direct", 0, 0, false, false, 1,
                requestId = turn.requestId, mode = turn.mode, audit = mapOf("Requested provider" to requested, "Requested model" to requestedModel))) }
        val selection = try {
            if (personalRoute != null) {
                val (access, credential) = personalRoute
                NativeInferenceScheduler.runNetwork { PersonalInferenceSession(host.app, access, credential).requestCalculator(expression) }
            } else if (ChatGptTrialOwner.blocked.isBlank() && plan.supports("function_calling"))
                NativeInferenceScheduler.runNetwork { ChatGptTrialOwner.requestCalculator(expression) }
            else null
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        currentCoroutineContext().ensureActive()
        if (!turn.isCurrent) return
        val matched = selection?.matched == true
        val requestStatus = if (matched) "returned" else "unavailable"
        state.update { it.copy(executionTools = mapOf("provider_function_request" to requestStatus, "native_calculator" to "running")) }
        val value = compute(expression)
        currentCoroutineContext().ensureActive()
        if (!turn.isCurrent) return
        val reply = (if (value != null) appText("Calculator result: $value","Hasil calculator: $value") else appText("The gateway calculator could not confirm a result.","Calculator Gateway belum dapat mengesahkan hasil.")) +
            if (matched) appText("\n\nThe model made the matching function call; the gateway calculator did the sum, without a second model answer.","\n\nModel mengeluarkan function call yang sepadan; pengiraan menggunakan calculator Gateway, tanpa sintesis model kedua.")
            else appText("\n\nThe model's function call was not confirmed.","\n\nFunction call model tidak disahkan. Tiada dakwaan native function execution dibuat.")
        val event = ChatEvent.Done(reply, selection?.provider ?: "aksara_local", emptyList(),
            model = selection?.model ?: CALCULATOR,
            researchStatus = if (value != null) "native_observation" else "native_unavailable",
            toolsUsed = listOfNotNull("provider_function_request".takeIf { matched }, "native_calculator".takeIf { value != null }),
            evidenceLevel = if (value != null) "native_observation" else "no_external_evidence", usage = selection?.usage,
            nativeAudit = mapOf("Function request verified" to matched.toString(), "Calculator receipt verified" to (value != null).toString()))
        state.update { v ->
            val result = ChatInferenceReducer.apply(v, turn.assistant.id, event, { SystemClock.elapsedRealtime() - started }, { System.currentTimeMillis() })
            result.copy(executionTools = mapOf("provider_function_request" to requestStatus, "native_calculator" to if (value != null) "returned" else "unavailable"),
                nativeTrace = result.nativeTrace?.copy(http = if (selection != null || value != null) 200 else null))
        }
    }

    private suspend fun compute(expression: String): String? {
        val receipt = try {
            withTimeoutOrNull(15_000L) { host.api.post(BackendRoutes.CHAT, SharedCalculatorReceipt.request(expression)) }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        return SharedCalculatorReceipt.verified(receipt, expression)
    }

    private companion object { const val CALCULATOR = "native-calculator" }
}
