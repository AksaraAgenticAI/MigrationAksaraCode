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
        "capture" -> AksaraButton(uiLabel("Capture this window locally","Tangkap tetingkap ini setempat"),{visual.capture(request.actionId)})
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
