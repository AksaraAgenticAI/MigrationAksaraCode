package my.aksara.nativeapp.feature.chat

import androidx.compose.ui.graphics.Color
import my.aksara.nativeapp.core.design.AksaraSemanticColour

/** Provider evidence states: READY is not proof that an inference request succeeded. */
internal object ProviderStatusPalette {
    val online get() = AksaraSemanticColour.status("Online")
    val ready get() = AksaraSemanticColour.status("Ready")
    val waiting get() = AksaraSemanticColour.warning
    val offline get() = AksaraSemanticColour.error
    val privateStatus get() = AksaraSemanticColour.status("Private")
    val unknown get() = AksaraSemanticColour.status("Unverified")

    fun color(status: String): Color = when (status.trim().lowercase(java.util.Locale.ROOT)) {
        "private", "terhad", "privasi" -> privateStatus
        "online", "connected" -> online
        "ready" -> ready
        "rate limited", "cooldown", "timeout", "approval required" -> waiting
        "offline", "error", "misconfigured", "auth error", "backend unreachable" -> offline
        "degraded", "unavailable", "off", "checking", "verified", "installed" -> AksaraSemanticColour.status(status)
        else -> unknown
    }

    /** One line for the menu: how many providers can answer now, from current evidence. */
    fun overview(health: ProviderHealthSnapshot?): String {
        if (health == null) return "Unverified"
        val usable = health.providers.count { it.id in ProviderConnectionStatus.expected &&
            ProviderConnectionStatus.state(it.status, it.http ?: 0, it.reason) in setOf("online", "ready") }
        return "$usable ready"
    }

    fun summary(providers: List<Pair<String, String>>): String {
        val normalized = ProviderConnectionStatus.expected.map { id ->
            providers.firstOrNull { it.first == id }?.second?.trim()?.lowercase().orEmpty()
        }
        val online = normalized.count { it == "online" }
        val ready = normalized.count { it == "ready" }
        return "$online Online · $ready Ready"
    }
}
