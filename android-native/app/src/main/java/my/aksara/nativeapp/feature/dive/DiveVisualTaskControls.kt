package my.aksara.nativeapp.feature.dive

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.uiLabel

/** Real user gates for the planner's visual-only step; the existing Island still owns presentation and Stop. */
@Composable
internal fun DiveVisualTaskControls(visual: DiveVisualTaskObservation, state: DiveVisualTaskObservation.State,
    onApproved: () -> Unit) {
    val request = state.request ?: return
    AksaraText(state.message,size=12f,line=18f)
    when(state.phase) {
        "capture" -> {
            AksaraText(uiLabel(
                "For this task only, permit ordinary windows in ${request.screen.packageName} to be captured after local privacy checks and sent to eligible ILMU/Adaptive Vision providers with the task goal. Routine navigation/scroll can run without repeated prompts. Sensitive or uncertain actions still need approval. Stop, app change or Revoke ends permission. Do not grant for private apps.",
                "Untuk tugasan ini sahaja, benarkan tetingkap biasa dalam ${request.screen.packageName} ditangkap selepas semakan privasi setempat dan dihantar bersama matlamat tugasan kepada penyedia ILMU/Adaptive Vision yang layak. Navigasi/tatal biasa boleh berjalan tanpa kelulusan berulang. Tindakan sensitif atau tidak pasti masih memerlukan kelulusan. Henti, tukar aplikasi atau Tarik balik menamatkan izin. Jangan benarkan aplikasi peribadi."),size=12f,line=18f)
            AksaraButton(uiLabel("Allow visual sharing for this task","Benarkan perkongsian visual untuk tugasan ini"),{if(visual.grantForTask(request.actionId)) onApproved()})
            AksaraButton(uiLabel("Manual one-time capture instead","Tangkap sekali secara manual"),{visual.capture(request.actionId)})
        }
        "preview" -> {
            state.preview?.let { Image(it.asImageBitmap(),uiLabel("Frozen local window","Imej tetingkap setempat"),Modifier.fillMaxWidth().heightIn(max=240.dp)) }
            AksaraText(uiLabel("Check for private details. The next button sends this one image and current task goal to eligible Adaptive Vision providers only.",
                "Semak butiran peribadi. Butang berikut menghantar satu imej dan matlamat tugasan ini kepada penyedia Adaptive Vision yang layak sahaja."),size=12f,line=18f)
            AksaraButton(uiLabel("Find missing target with Vision AI","Cari sasaran yang tiada dengan Vision AI"),{visual.ground(request.actionId)})
        }
        "approval" -> {
            state.preview?.let { Image(it.asImageBitmap(),uiLabel("Exact marked target for approval","Sasaran ditanda untuk kelulusan"),Modifier.fillMaxWidth().heightIn(max=280.dp)) }
            AksaraButton(uiLabel("Approve marked gesture once","Lulus gerak isyarat ditanda sekali"),{if(visual.approve(request.actionId)) onApproved()})
            AksaraButton(uiLabel("Reject visual action","Tolak tindakan visual"),{visual.decline(request.actionId)})
        }
    }
    AksaraButton(uiLabel("Cancel visual step","Batal langkah visual"),visual::cancel)
}
