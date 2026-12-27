package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraIcon
import my.aksara.nativeapp.core.design.HumanisticAsset
import my.aksara.nativeapp.core.network.AdaptiveProviders

/** Standard optical size shared with MCP and Skill organization rows. */
internal val ProviderListIconSize = 23.dp

/** Bundled artwork by provider ID. Sources of the services' own marks: THIRD_PARTY_NOTICES.md. */
internal val humanisticProviderArtwork = AdaptiveProviders.all.associate { it.id to it.artwork } + mapOf(
    "chatgpt_plan" to "chatgpt",
    "openai" to "chatgpt",
    "anthropic" to "claude",
    "claude" to "claude",
    "google" to "gemini",
    "deepseek" to "deepseek",
    "mistral" to "mistral",
    "nvidia" to "nvidia",
    "zai" to "zai",
    "typhoon" to "typhoon",
    "alibaba" to "alibaba-cloud",
    "alibaba_cloud" to "alibaba-cloud",
    "qwen" to "qwen",
    "aksara_local" to "on-device-llm"
)

@Composable
internal fun ProviderBrandIcon(id: String, modifier: Modifier = Modifier, fallbackColor: Color, navigationInk: Boolean = false) {
    val brandId = id.removePrefix("byok_")
    val artwork = humanisticProviderArtwork[brandId]
    if (artwork != null && navigationInk) AksaraIcon(artwork, modifier, fallbackColor, directAsset = true, navigationInk = true)
    else if (artwork != null) HumanisticAsset(artwork, modifier)
    else AksaraIcon(ProviderIdentity.of(id)?.icon ?: "network", modifier, fallbackColor, navigationInk = navigationInk)
}
