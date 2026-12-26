package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import my.aksara.nativeapp.core.design.appText
import my.aksara.nativeapp.core.network.*

/** Answers "are my providers healthy?" from observed state. What was not executed is always reported as not tested. */
internal class ProviderDiagnosticReport(private val host: ChatTurnHost, private val refresh: ChatProviderRefreshCoordinator) {
    /** [request] argument: "full" is the unified diagnostic, otherwise empty or one provider id. */
    suspend fun answer(request: NativeToolRouter.Request, planSelected: Boolean, progress: (String, String) -> Unit): ChatEvent.Done {
        progress(HEALTH, "running")
        val unified = request.argument == "full"
        val target = if (unified) "" else request.argument
        refresh.awaitDiagnostic(request.refresh, target)
        val state = host.state.value
        val snapshot = state.providerHealth
        progress(HEALTH, if (snapshot == null) "unavailable" else "returned")
        val calculator = if (unified && snapshot?.sharedTools?.get("calculator") == true) checkCalculator(progress) else null
        currentCoroutineContext().ensureActive()
        val report = if (target.isNotBlank()) targetedProviderReport(snapshot, target, request.refresh)
            else overview(snapshot, state.providers) + (if (unified) coverage(snapshot, planSelected, calculator) else "") +
                appText("\nNative tools and Cloud Studio use separate routes. Degraded does not mean that every provider failed.","\nNative tools dan Cloud Studio mempunyai laluan berasingan. Degraded tidak semestinya semua provider gagal.")
        val observed = snapshot != null && (target.isBlank() || snapshot.providers.any { it.id == target })
        return ChatEvent.Done(report, "aksara_local", emptyList(), model = "native-system-bridge-v6",
            researchStatus = if (observed) "native_observation" else "native_unavailable",
            toolsUsed = listOfNotNull(HEALTH.takeIf { observed }, CALCULATOR.takeIf { calculator == true }),
            evidenceLevel = if (observed) "native_observation" else "no_external_evidence")
    }

    private suspend fun checkCalculator(progress: (String, String) -> Unit): Boolean {
        progress(CALCULATOR, "running")
        val expression = "(847 * 293) + 1957"
        val receipt = attempt { withTimeoutOrNull(10_000L) { host.api.post(BackendRoutes.CHAT, SharedCalculatorReceipt.request(expression)) } }
        val passed = SharedCalculatorReceipt.verified(receipt, expression) == "250128"
        progress(CALCULATOR, if (passed) "returned" else "unavailable")
        return passed
    }

    private suspend fun coverage(snapshot: ProviderHealthSnapshot?, planSelected: Boolean, calculator: Boolean?): String {
        val models = attempt { withTimeoutOrNull(3000L) { LocalChatRuntime.models(host.app) } }
        val vault = PersonalProviderVault(host.app)
        val profiles = attempt { withContext(Dispatchers.IO) { vault.profiles() } }
        val access = attempt { withContext(Dispatchers.IO) { vault.access() } }
        val speech = android.speech.SpeechRecognizer.isOnDeviceRecognitionAvailable(host.app)
        val notes = host.savedContext
        return buildString {
            append("\n**Account and personal routes**\n")
            append("- ChatGPT (Codex): " + chatGptSyncStatus(ChatGptTrialOwner.status) + "; " + (if (planSelected) "selected route" else "not selected") + "; execution not tested\n")
            val reported = snapshot?.providers.orEmpty().map { it.id }.toSet()
            ProviderConnectionStatus.expected.filterNot { it in reported }.forEach { append("- " + (ProviderIdentity.of(it)?.name ?: it) + ": No status reported\n") }
            append("- On-device LLM: " + when {
                models == null -> "Unverified"
                models.any { it.selected } -> "Selected"
                models.any { it.installed } -> "Installed"
                models.any { it.available } -> "Not installed"
                else -> "Unavailable"
            } + "; inference not tested\n")
            append("- Agentic Cortex Engine: Not tested; outside Main Chat inference\n")
            when {
                profiles == null -> append("- BYOK catalogue unavailable\n")
                profiles.isEmpty() -> append("- BYOK: no configured profiles\n")
                else -> profiles.forEach { append("- BYOK " + it.provider + " / " + it.model + ": Configured; execution not tested\n") }
            }
            append("\n**Diagnostic coverage**\n")
            append("- Gateway health: " + (snapshot?.probeStatus?.ifBlank { "Not reported" } ?: "Unavailable") + "\n")
            append("- Automatic free routing: Configured; failover execution not tested\n")
            append("- Personal access: " + (access?.let { if (it.mode == "Hybrid") "Adaptive (authorized personal provider)" else it.mode } ?: "Unavailable") + "\n")
            append("- Personal fallback: " + (access?.let { if (it.billingFallback) "Configured" else "Not authorized" } ?: "Unavailable") + "\n")
            append("- Memory storage: " + when {
                !host.contextReadable -> "Unavailable"
                notes.memoryEnabled -> "Enabled; " + AksaraMemoryProfile.sections(notes.memoryNotes).sumOf { it.entries.size } + " saved entries"
                else -> "Disabled"
            } + "; retrieval execution not tested\n")
            append("- Speech engine: Android on-device service " + (if (speech) "available" else "unavailable") + "; model and transcription not tested\n")
            append("- Shared calculator: " + when (calculator) {
                true -> "Verified — synthetic expression matched execution receipt"
                false -> "Unverified — missing or invalid execution receipt"
                null -> "Not tested — gateway capability unavailable or not reported"
            } + "\n")
            append("- Memory parser fixture: " + (if (memoryParserWorks()) "Verified" else "Failed") + "; no persistent write or private notes used\n")
            append("- Provider-native functions, attachments, privacy and recovery: Not tested by this health probe.\n")
        }
    }

    private suspend fun <T> attempt(block: suspend () -> T?): T? = try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

    internal companion object {
        private const val HEALTH = "provider.health"
        private const val CALCULATOR = "native_calculator"

        /** Each provider's normalized status with the evidence behind it, then the capabilities it reported. */
        fun overview(snapshot: ProviderHealthSnapshot?, rows: List<Pair<String, String>>): String = buildString {
            append(appText("**Adaptive AI diagnostics**\n\nStatus: ","**Diagnostik Adaptive AI**\n\nStatus: ") + ProviderConnectionStatus.label(rows) + "\n\n")
            if (snapshot == null) {
                append(rows.firstOrNull { it.first == "backend" }?.second ?: appText("The gateway is not confirmed","Gateway belum disahkan"))
                return@buildString
            }
            snapshot.providers.forEach { p ->
                append("- **" + p.name + "**: " + (rows.firstOrNull { it.first == p.id }?.second ?: p.status) + " · " + (p.http?.let { "HTTP $it" } ?: appText("HTTP not reported","HTTP tidak dilaporkan")))
                if (p.latencyMs != null) append(" · " + p.latencyMs + " ms")
                if (p.reason.isNotBlank()) append(" · " + p.reason)
                append("\n")
            }
            snapshot.potential.forEach { group ->
                append("\n**" + (snapshot.providers.firstOrNull { it.id == group.id }?.name ?: group.id) + " capabilities**\n")
                group.features.forEach { feature ->
                    append("- " + capabilityLabel(feature.id) + ": " + when {
                        feature.verified -> "Verified"
                        feature.configured -> "Configured"
                        feature.supported -> "Not enabled"
                        else -> "Unsupported"
                    } + " · " + feature.execution + "\n")
                }
                group.catalogCount?.let { append("Model metadata: $it\n") }
            }
            if (snapshot.sharedTools.isNotEmpty()) {
                append("\n**Shared tools**\n")
                snapshot.sharedTools.forEach { (key, enabled) -> append("- " + capabilityLabel(key) + ": " + (if (enabled) "Configured" else "Not enabled") + "\n") }
            }
        }

        /** Saves and recalls synthetic facts in memory only: recall must work, and must stop when memory is off. */
        fun memoryParserWorks(): Boolean {
            val fixture = AksaraMemoryProfile.learn("", "Ingat bahawa nama projek eksperimen ialah Niraksara-8264 dan warna ialah ungu.")
            val question = "Apakah nama projek eksperimen dan warna yang aku beritahu tadi?"
            return AksaraMemoryProfile.recall(question, fixture, true)?.contains("Niraksara-8264") == true &&
                AksaraMemoryProfile.recall(question, fixture, false) == null
        }
    }
}
