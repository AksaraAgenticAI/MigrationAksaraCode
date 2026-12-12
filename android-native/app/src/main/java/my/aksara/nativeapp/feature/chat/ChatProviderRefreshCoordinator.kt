package my.aksara.nativeapp.feature.chat

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import my.aksara.nativeapp.core.network.*
import org.json.JSONObject

/** Owns latest-wins provider health refresh, using the chat's existing scope. */
internal class ChatProviderRefreshCoordinator(
    private val scope: CoroutineScope,
    private val mutable: MutableStateFlow<ChatState>,
    private val fetchHealth: suspend (Boolean) -> JSONObject,
    private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val fetchTargetHealth: (suspend (String) -> JSONObject)? = null
) {
    private data class ParsedHealth(
        val capabilities: List<P3Intelligence.Capability>,
        val modelRegistry: List<P3Intelligence.ModelInfo>,
        val providerHealth: ProviderHealthSnapshot,
        val statuses: List<Pair<String, String>>,
        val details: Map<String, String>
    )
    private val providerRefreshGate = LatestRefreshGate()
    private var providerRefreshJob: Job? = null
    private var providerRefreshIsProbe = false
    private var providerRefreshTarget = ""
    fun refreshProviders(probe:Boolean=false): Job = refresh(probe,"")
    fun refreshTarget(id:String):Job {
        require(id in ProviderConnectionStatus.expected)
        return refresh(true,id)
    }
    /** A chat diagnostic owns only a refresh it started. Stop cancels that refresh,
     * never a refresh already running independently in Settings. */
    suspend fun awaitDiagnostic(probe:Boolean,target:String=""){
        val existing=providerRefreshJob?.takeIf{it.isActive}
        val job=if(probe&&target.isNotBlank())refreshTarget(target) else refreshProviders(probe)
        try{job.join()}catch(e:CancellationException){
            if(job!==existing)job.cancel()
            throw e
        }
    }
    private fun refresh(probe:Boolean,target:String): Job {
        // Only the latest health refresh may publish status; a late older request
        // must never undo a newer verified result or outage report.
        providerRefreshJob?.takeIf { it.isActive && (!probe || providerRefreshIsProbe && providerRefreshTarget==target) }?.let { return it }
        providerRefreshIsProbe = probe
        providerRefreshTarget = target
        val requestId = providerRefreshGate.begin()
        val completedAtStart=mutable.value.completedRequests
        providerRefreshJob?.cancel()
        mutable.update { it.copy(providerRefreshing=true) }
        return scope.launch {
        try {
            val started=nowMs()
            val response = withTimeout(if(probe) 26_000L else 20_000L){
                if(target.isNotBlank())requireNotNull(fetchTargetHealth)(target) else fetchHealth(probe)
            }
            val healthMs=nowMs()-started
            val parsed = withContext(Dispatchers.Default) {
                val capabilities = P3Intelligence.inventory(response)
                val modelRegistry = P3Intelligence.models(response)
                val providerHealth = ProviderHealthParser.parse(response)
                val rows = response.optJSONArray("providers")
                    ?: throw java.io.IOException("Provider health returned invalid JSON.")
                val entries = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }
                    .filter { it.optString("id") in ProviderConnectionStatus.expected }.distinctBy { it.optString("id") }
                val statuses = entries.map { it.optString("id") to ProviderConnectionStatus.state(
                    it.optString("status", "unknown"), it.optInt("http"), it.optString("reason")) }
                val details = entries.associate { provider ->
                    val reason = provider.optString("reason").takeIf { it.isNotBlank() && it != "null" }
                    val pool = provider.optJSONArray("pool")
                    val poolSummary = if (pool != null) {
                        var online = 0
                        var ready = 0
                        for (index in 0 until pool.length()) {
                            when (pool.optJSONObject(index)?.optString("status")) {
                                "online" -> online++
                                "ready" -> ready++
                            }
                        }
                        "Gemini slots: " + online + " online, " + ready + " ready, " + pool.length() + " configured"
                    } else null
                    provider.optString("id") to listOfNotNull(reason, poolSummary).joinToString(" · ")
                }
                ParsedHealth(capabilities, modelRegistry, providerHealth, statuses, details)
            }
            val (capabilities, modelRegistry, providerHealth, statuses, details) = parsed
            if (providerRefreshGate.isCurrent(requestId)) mutable.update { current ->
                val recentId=current.lastProvider.takeIf { current.completedRequests>completedAtStart && it in ProviderConnectionStatus.expected && current.providerHealth?.providers?.firstOrNull{row->row.id==it}?.lastInference?.reason=="session_inference" }
                val resolvedStatuses=statuses.map{(id,status)->id to if(id==recentId && status=="ready")"online" else status}
                val resolvedHealth=providerHealth.copy(providers=providerHealth.providers.map{row->if(row.id==recentId&&row.status=="ready")row.copy(status="online",http=200,latencyMs=current.lastRequestMs,model=current.lastModel.ifBlank{row.model},reason="session_inference",lastInference=current.providerHealth?.providers?.firstOrNull{it.id==row.id}?.lastInference ?: row.lastInference)else row})
                current.copy(
                providers = resolvedStatuses, providerDetails = details,
                capabilities = capabilities, modelRegistry = modelRegistry,
                providerHealth = resolvedHealth.withRetainedChatEvidence(current.providerHealth,System.currentTimeMillis()), healthRoundTripMs=healthMs) }
        } catch (e: Exception) {
            if ((e !is CancellationException || e is TimeoutCancellationException) && providerRefreshGate.isCurrent(requestId)) mutable.update {
                val reason = if(e is TimeoutCancellationException) "Backend error: health timeout" else if (e.message?.startsWith("Backend unreachable") == true) "Backend unreachable"
                    else "Backend error: " + (e.message ?: "unavailable").take(90)
                // Do not retain old model/capability metadata beside an unreachable backend.
                it.copy(providers = listOf("backend" to reason), providerDetails = mapOf("backend" to reason),
                    capabilities = emptyList(), modelRegistry = emptyList(), providerHealth = null, healthRoundTripMs=null)
            }
        } finally {
            if(providerRefreshGate.isCurrent(requestId)) mutable.update { it.copy(providerRefreshing=false) }
        }
        }.also { providerRefreshJob = it }
    }
}
