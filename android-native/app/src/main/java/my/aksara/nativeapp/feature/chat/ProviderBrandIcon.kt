package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.AksaraIcon

/** Standard optical size shared with MCP and Skill organization rows. */
internal val ProviderListIconSize = 23.dp

/**
 * Provider favicon assets are bundled into the APK by the Gradle build task.
 * No provider icon network requests occur while the app is running.
 * Missing assets use the existing native provider glyph.
 */
@Composable
internal fun ProviderBrandIcon(id: String, modifier: Modifier = Modifier, fallbackColor: Color) {
    val brandId=if(id=="chatgpt_plan")"openai" else id.removePrefix("byok_")
    val drawable = when (brandId) {
        "openai" -> R.drawable.provider_openai
        "anthropic" -> R.drawable.provider_anthropic
        "deepseek" -> R.drawable.provider_deepseek
        "mistral" -> R.drawable.provider_mistral
        "gemini" -> R.drawable.provider_gemini
        "groq" -> R.drawable.provider_groq
        "workers_ai" -> R.drawable.provider_workers_ai
        "openrouter" -> R.drawable.provider_openrouter
        "sealion" -> R.drawable.provider_sealion
        "crowllm" -> R.drawable.provider_crowllm
        "apisfreellm" -> R.drawable.provider_apisfreellm
        "kilo" -> R.drawable.provider_kilo
        "ovhcloud" -> R.drawable.provider_ovhcloud
        "pollinations" -> R.drawable.provider_pollinations
        "grexlabs" -> R.drawable.provider_grexlabs
        "llmfaucet" -> R.drawable.provider_llmfaucet
        "ai_horde" -> R.drawable.provider_ai_horde
        else -> 0
    }
    val available = when (brandId) {
        "openai" -> R.bool.provider_favicon_openai
        "anthropic" -> R.bool.provider_favicon_anthropic
        "deepseek" -> R.bool.provider_favicon_deepseek
        "mistral" -> R.bool.provider_favicon_mistral
        "gemini" -> R.bool.provider_favicon_gemini
        "groq" -> R.bool.provider_favicon_groq
        "workers_ai" -> R.bool.provider_favicon_workers_ai
        "openrouter" -> R.bool.provider_favicon_openrouter
        "sealion" -> R.bool.provider_favicon_sealion
        "crowllm" -> R.bool.provider_favicon_crowllm
        "apisfreellm" -> R.bool.provider_favicon_apisfreellm
        "kilo" -> R.bool.provider_favicon_kilo
        "ovhcloud" -> R.bool.provider_favicon_ovhcloud
        "pollinations" -> R.bool.provider_favicon_pollinations
        "grexlabs" -> R.bool.provider_favicon_grexlabs
        "llmfaucet" -> R.bool.provider_favicon_llmfaucet
        "ai_horde" -> R.bool.provider_favicon_ai_horde
        else -> 0
    }
    if (drawable != 0 && available != 0 && androidx.compose.ui.platform.LocalContext.current.resources.getBoolean(available)) {
        Image(
            painter = painterResource(drawable),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Fit
        )
    } else {
        AksaraIcon(ProviderIdentity.of(id)?.icon ?: "network", modifier, fallbackColor)
    }
}
