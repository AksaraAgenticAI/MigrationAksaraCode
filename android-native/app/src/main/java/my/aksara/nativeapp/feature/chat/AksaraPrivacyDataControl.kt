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
    var status by remember { mutableStateOf("") }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AksaraText(
            "Local Account · On-device · No login",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Privacy Policy", size = 13f, weight = 650)
        AksaraText(
            "Notis privasi beta: data Chat/AI cloud dihantar kepada penyedia yang dipilih; retensi pihak ketiga ikut terma penyedia.",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Chat, History & Memory", size = 13f, weight = 650)
        AksaraText(
            "Eksport: arkib sesi sahaja. Memori, draf dan data penyedia tidak termasuk.",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraButton("Eksport arkib sesi", onExport, Modifier.fillMaxWidth(), height = 38.dp)
        AksaraText("ML Kit OCR", size = 13f, weight = 650)
        AksaraText(
            "OCR imej diproses pada peranti. SDK boleh hubungi Google untuk kemas kini model, pembaikan dan keserasian serta menghantar metrik prestasi/penggunaan; imej dan hasil OCR tidak dihantar ke Google untuk pemprosesan OCR.",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Voice & AI Data", size = 13f, weight = 650)
        AksaraText(
            "Audio, chat dan prompt imej boleh dihantar kepada penyedia AI cloud.",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Location & Permissions", size = 13f, weight = 650)
        AksaraButton("Buka kebenaran Android", {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:" + context.packageName)
            }
            context.startActivity(intent)
        }, Modifier.fillMaxWidth(), height = 38.dp)
        AksaraText("Third-Party Providers", size = 13f, weight = 650)
        AksaraText(
            "Retensi dan pemadaman data penyedia: belum disahkan.",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        AksaraText("Delete Local Chat Data", size = 13f, weight = 650)
        AksaraText(
            "Data Studio, profil, fail Linux dan rekod penyedia tidak termasuk.",
            size = 11f, line = 17f, color = AksaraColors.muted
        )
        if (!confirmErase) {
            AksaraButton("Semak pemadaman setempat", { confirmErase = true },
                Modifier.fillMaxWidth(), height = 38.dp)
        } else {
            AksaraText("Pengesahan: pemadaman data Chat setempat tidak boleh dibuat asal.",
                size = 11f, color = AksaraColors.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AksaraButton("Batal", { confirmErase = false },
                    Modifier.weight(1f), height = 38.dp)
                AksaraButton("Padam data", {
                    confirmErase = false
                    scope.launch {
                        status = if (onErase()) "Data Chat setempat dipadam."
                        else "Pemadaman tidak lengkap. Semak semula."
                    }
                }, Modifier.weight(1f), height = 38.dp)
            }
        }
        if (status.isNotBlank()) AksaraText(status, size = 11f, color = AksaraColors.gold)
        Spacer(Modifier.height(12.dp))
    }
}
