package my.aksara.nativeapp.feature.chat

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import my.aksara.nativeapp.core.design.AksaraIcon

/** Catalog identifiers retain their actual organization names; artwork is Aksara's own. */
private val organizationArtwork = mapOf(
    "Anthropic" to "claude",
    "OpenAI" to "chatgpt",
    "Nous Research" to "org-nous-research",
    "Google" to "org-google",
    "Microsoft" to "org-microsoft",
    "Hugging Face" to "org-hugging-face-org",
    "Vercel" to "org-vercel",
    "Cloudflare" to "org-cloudflare",
    "Netlify" to "netlify"
)
internal fun hasOfficialOrganizationMark(name:String):Boolean = name in organizationArtwork

@Composable
internal fun OfficialOrganizationMark(name:String,modifier:Modifier=Modifier) {
    organizationArtwork[name]?.let { AksaraIcon(it,modifier,directAsset=true,navigationInk=true) }
}
