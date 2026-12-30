package my.aksara.nativeapp.feature.dive

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.uiLabel

/** Only in the expanded cross-app Island: visual reading is a deliberate fallback, never part of the planner loop. */
@Composable
internal fun DiveVisualControls(visual: DiveVisualObservation, snapshot: DiveRuntime.Snapshot) {
    val state by visual.state.collectAsState()
    DisposableEffect(visual) { onDispose { visual.cancel() } }
    if (!DiveVisualPolicy.supported(Build.VERSION.SDK_INT)) {
        AksaraText(uiLabel("Visual reading requires Android 14+", "Bacaan visual memerlukan Android 14+"), size = 12f)
        return
    }
    if (snapshot.session.taskRunning || snapshot.screen.protectedSurface || snapshot.screen.packageName.isBlank()) return
    if (snapshot.screen.elements.any { it.editable }) {
        AksaraText(uiLabel("Visual reading is unavailable while editable fields are visible.", "Bacaan visual tidak tersedia semasa ruang input kelihatan."), size = 12f)
        return
    }
    if (!state.busy && state.preview == null && state.answer.isBlank()) {
        AksaraText(uiLabel("Use visual reading only if the visible controls do not provide enough detail. The first capture stays on this device.",
            "Gunakan bacaan visual hanya jika kawalan yang kelihatan tidak mencukupi. Tangkapan pertama kekal pada peranti."), size = 12f)
        AksaraButton(uiLabel("Read this window locally", "Baca tetingkap ini setempat"), { visual.capture(snapshot) })
    }
    if (state.status.isNotBlank()) AksaraText(state.status, size = 12f)
    val preview = state.preview
    val candidate = state.candidate
    if (preview != null && candidate != null) {
        Image(preview.asImageBitmap(), uiLabel("Frozen window image", "Imej tetingkap yang ditangkap"),
            Modifier.fillMaxWidth().heightIn(max = 220.dp))
        if (state.ocr.isNotBlank()) AksaraText(state.ocr, size = 12f, line = 18f)
        else AksaraText(uiLabel("No readable Latin text found.", "Tiada teks Latin yang dapat dibaca."), size = 12f)
        AksaraText(uiLabel("Review the image for private details. Only the next button sends this single image to eligible Adaptive Vision providers (including free fallback if supported).",
            "Semak imej untuk butiran peribadi. Butang berikut sahaja menghantar satu imej ini kepada penyedia Adaptive Vision yang layak (termasuk fallback percuma jika disokong)."), size = 12f)
        AksaraButton(uiLabel("Send this image to Vision AI", "Hantar imej ini kepada Vision AI"), { visual.sendToVision(candidate) })
    }
    if (state.answer.isNotBlank()) AksaraText(state.answer, size = 12f, line = 18f)
    if (state.busy || preview != null || state.answer.isNotBlank() || state.status.isNotBlank()) {
        AksaraButton(uiLabel("Discard visual reading", "Buang bacaan visual"), visual::cancel)
    }
}
