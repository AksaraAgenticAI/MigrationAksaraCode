package my.aksara.nativeapp.feature.chat

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*

/**
 * Privacy transparency for the local-account Android beta.
 * This screen deliberately makes no unverified claims about server retention,
 * provider training, or deletion at third-party services.
 */
@Composable
internal fun AksaraPrivacyDataControl(
    onBack: () -> Unit,
    onExport: () -> Unit,
    onErase: suspend () -> Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirmErase by remember { mutableStateOf(false) }
    var eraseResult by remember { mutableStateOf<Boolean?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AksaraText(
            "Local Account · On-device · No login",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Privacy Policy", size = 13f, weight = 650)
        AksaraText(
            uiLabel("Beta privacy notice: cloud Chat/AI data is sent to the selected provider; third-party retention follows provider terms.","Notis privasi beta: data Chat/AI cloud dihantar kepada penyedia yang dipilih; retensi pihak ketiga ikut terma penyedia."),
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Chat, History & Memory", size = 13f, weight = 650)
        AksaraText(
            uiLabel("Export includes session archives only. Memory, drafts and provider data are excluded.","Eksport: arkib sesi sahaja. Memori, draf dan data penyedia tidak termasuk."),
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraButton(uiLabel("Export session archive","Eksport arkib sesi"), onExport, Modifier.fillMaxWidth(), height = 38.dp)
        AksaraText("ML Kit OCR", size = 13f, weight = 650)
        AksaraText(
            uiLabel("Image OCR runs on the device. The SDK may contact Google for model updates, fixes and compatibility and send performance/usage metrics; images and OCR results are not sent to Google for OCR processing.","OCR imej diproses pada peranti. SDK boleh hubungi Google untuk kemas kini model, pembaikan dan keserasian serta menghantar metrik prestasi/penggunaan; imej dan hasil OCR tidak dihantar ke Google untuk pemprosesan OCR."),
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Voice & AI Data", size = 13f, weight = 650)
        AksaraText(
            uiLabel("Audio, chat and image prompts may be sent to cloud AI providers.","Audio, chat dan prompt imej boleh dihantar kepada penyedia AI cloud."),
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Location & Permissions", size = 13f, weight = 650)
        AksaraButton(uiLabel("Open Android permissions","Buka kebenaran Android"), {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:" + context.packageName)
            }
            context.startActivity(intent)
        }, Modifier.fillMaxWidth(), height = 38.dp)
        AksaraText("Third-Party Providers", size = 13f, weight = 650)
        AksaraText(
            uiLabel("Provider data retention and deletion: unverified.","Retensi dan pemadaman data penyedia: belum disahkan."),
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Delete Local Chat Data", size = 13f, weight = 650)
        AksaraText(
            uiLabel("Studio data, profile, Linux files and provider records are excluded.","Data Studio, profil, fail Linux dan rekod penyedia tidak termasuk."),
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        if (!confirmErase) {
            AksaraButton(uiLabel("Review local deletion","Semak pemadaman setempat"), { confirmErase = true },
                Modifier.fillMaxWidth(), height = 38.dp)
        } else {
            AksaraText(uiLabel("Confirmation: deleting local Chat data cannot be undone.","Pengesahan: pemadaman data Chat setempat tidak boleh dibuat asal."),
                size = 11f, color = AksaraColors.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AksaraButton(uiLabel("Cancel","Batal"), { confirmErase = false },
                    Modifier.weight(1f), height = 38.dp)
                AksaraButton(uiLabel("Delete data","Padam data"), {
                    confirmErase = false
                    scope.launch {
                        eraseResult = onErase()
                    }
                }, Modifier.weight(1f), height = 38.dp)
            }
        }
        eraseResult?.let{success->AksaraText(if(success)uiLabel("Local Chat data deleted.","Data Chat setempat dipadam.") else uiLabel("Deletion incomplete. Check again.","Pemadaman tidak lengkap. Semak semula."),size=11f,color=if(success)AksaraSemanticColour.success else AksaraSemanticColour.error)}
        Spacer(Modifier.height(12.dp))
    }
}
