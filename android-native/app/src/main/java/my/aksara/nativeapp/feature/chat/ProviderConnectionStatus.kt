package my.aksara.nativeapp.feature.chat

/** Ready means configured/authenticated but not necessarily inference-tested. */
object ProviderConnectionStatus {
    /** Every Free Fallback provider in display order. Display order never influences routing. */
    val expected = listOf("nararouter", "openrouter", "groq", "gemini", "sealion", "workers_ai", "crowllm", "apisfreellm",
        "llmfaucet", "kilo", "ai_horde", "ovhcloud", "blockrun")
    /** Providers the gateway serves and can report on; the rest are contacted by this device. */
    val gateway = expected.filter { it in my.aksara.nativeapp.core.network.AdaptiveCredentialProviders.chatIds }
    fun state(status: String, http: Int = 0, reason: String = ""): String {
        val value = status.trim().lowercase(java.util.Locale.ROOT)
        if (reason == "cooldown" && http == 0) return "cooldown"
        if (http == 0 && (value == "timeout" || reason == "probe_timeout")) return "timeout"
        if (http == 0 && reason in setOf("probe_not_attempted", "probe_inconclusive", "probe_transport_or_no_output", "probe_timeout_or_transport", "metadata_inconclusive")) return "unverified"
        if (http == 429 || reason in setOf("quota", "rate_limit", "free_quota_exhausted", "probe_rate_limit", "metadata_rate_limit") || http == 402)
            return "rate limited"
        if (http in setOf(401,403)) return "auth error"
        if (http in setOf(400, 404) || value == "off" ||
            reason.startsWith("missing_or_invalid_") || reason in setOf("not_configured", "authentication_or_access", "authorization_or_access"))
            return "misconfigured"
        // Explicit quota/auth/configuration evidence takes precedence over a stale Online label.
        if (value == "online" && (http == 0 || http in 200..299)) return "online"
        return when (value) {
            "offline", "error" -> "unavailable"
            "online" -> "degraded"
            else -> value
        }
    }
    fun label(providers: List<Pair<String, String>>): String {
        val backend = providers.firstOrNull { it.first == "backend" }?.second
        if (backend != null) return if (backend.startsWith("Backend unreachable")) "Backend unreachable" else "Status unavailable"
        if (providers.isEmpty()) return "Unverified"
        val evaluated = expected.filter { id -> id in listOf("gemini","groq","workers_ai","openrouter") || providers.any { p -> p.first == id } }
            // A provider the owner has not approved is neither failing nor part of the pool.
            .filterNot { id -> providers.any { it.first == id && it.second == PublicProviderStatus.APPROVAL_REQUIRED } }
        val statuses = evaluated.map { id -> providers.firstOrNull { it.first == id }?.second?.trim()?.lowercase() ?: "unknown" }
        val failing = statuses.count { it in setOf("offline", "off", "error", "unavailable", "misconfigured", "rate limited", "degraded", "auth error", "cooldown") }
        val online = statuses.count { it == "online" }
        if (statuses.all { it == "rate limited" }) return "Rate Limited"
        if (statuses.all { it == "misconfigured" }) return "Misconfigured"
        if (statuses.all { it == "unavailable" }) return "Unavailable"
        if (failing > 0) return if (failing == evaluated.size) "Offline" else "Degraded"
        if (online == evaluated.size) return "Connected"
        if (statuses.all { it == "online" || it == "ready" }) return "Ready"
        return "Unverified"
    }
}
/** Monotonic guard for overlapping manual and automatic backend-health refreshes. */
internal class LatestRefreshGate {
    private val latest = java.util.concurrent.atomic.AtomicLong(0L)
    fun begin(): Long = latest.incrementAndGet()
    fun isCurrent(requestId: Long): Boolean = requestId == latest.get()
}
