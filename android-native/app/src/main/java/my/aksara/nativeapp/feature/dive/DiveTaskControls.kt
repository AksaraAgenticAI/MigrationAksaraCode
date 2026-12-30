package my.aksara.nativeapp.feature.dive

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraGlassSurface
import my.aksara.nativeapp.core.design.LiquidGlassRole
import my.aksara.nativeapp.feature.voice.DiveVoiceService
import my.aksara.nativeapp.core.design.AksaraSemanticColour
import my.aksara.nativeapp.core.design.uiLabel

internal fun DivePhase.acceptsTask(): Boolean =
    this in setOf(DivePhase.OBSERVING, DivePhase.COMPLETED, DivePhase.FAILED)

/** One exact-generation/revision approval widget for both the workspace and external Island. */
@Composable
internal fun DiveTaskDetails(snapshot: DiveRuntime.Snapshot) {
    if (snapshot.goal.isNotBlank()) {
        AksaraText(snapshot.goal, size = 13f, line = 19f, weight = 550)
    }
    if (snapshot.statusText.isNotBlank()) {
        AksaraText(snapshot.statusText, size = 12f, line = 18f)
    }
    if (snapshot.receipts.isNotEmpty()) {
        val accepted = snapshot.receipts.count { it.accepted }
        val observed = snapshot.receipts.count { it.observedEvidence.isNotEmpty() }
        AksaraText(uiLabel("OS accepted: $accepted · Observed: $observed", "Android terima: $accepted · Diperhati: $observed"), size = 12f)
    }
    snapshot.objective?.let { objective ->
        val objectiveLabel = when (objective.status) {
            DiveObjectiveStatus.NOT_ASSESSED -> uiLabel("Objective not assessed", "Matlamat belum dinilai")
            DiveObjectiveStatus.LOCALLY_PROVEN -> uiLabel("Objective locally verified", "Matlamat disahkan setempat")
            DiveObjectiveStatus.MODEL_ASSESSED_WITH_EVIDENCE -> uiLabel("Model assessment with evidence", "Penilaian model dengan bukti")
            DiveObjectiveStatus.INCOMPLETE -> uiLabel("Objective incomplete", "Matlamat belum lengkap")
            DiveObjectiveStatus.UNVERIFIED -> uiLabel("Objective unverified", "Matlamat belum disahkan")
        }
        AksaraText(objectiveLabel, size = 13f, weight = 650)
        AksaraText(objective.summary, size = 12f, line = 18f)
        objective.evidence.take(3).forEach { evidence ->
            AksaraText(evidence.description, size = 12f, line = 18f)
        }
        if (objective.modelConclusion.isNotBlank()) {
            AksaraText(uiLabel("Model conclusion", "Kesimpulan model"), size = 12f, weight = 550)
            AksaraText(objective.modelConclusion, size = 12f, line = 18f)
        }
    }
    if (snapshot.session.phase == DivePhase.PAUSED) {
        AksaraButton(uiLabel("Resume task", "Sambung tugasan"), {
            DiveRuntime.resume(snapshot.session.generation)
        })
    } else if (snapshot.session.taskRunning) {
        AksaraButton(uiLabel("Pause task", "Jeda tugasan"), {
            DiveRuntime.pause(snapshot.session.generation)
        })
    }
    if (snapshot.reviewRequired) {
        AksaraText(uiLabel("An earlier action needs your review. Check the app before continuing.", "Tindakan terdahulu perlu disemak. Semak aplikasi sebelum sambung."), size = 12f)
        AksaraButton(uiLabel("Reviewed", "Sudah semak"), {
            DiveRuntime.acknowledgeReview(snapshot.session.generation)
        })
    }
    snapshot.pendingApproval?.let { approval ->
        AksaraText(uiLabel("Confirm this action", "Sahkan tindakan ini"), size = 14f, weight = 650)
        AksaraText(approval.description, size = 13f, line = 19f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AksaraButton(uiLabel("Approve once", "Lulus sekali"), {
                DiveRuntime.approve(approval.generation, approval.actionId, approval.revision)
            }, Modifier.weight(1f))
            AksaraButton(uiLabel("Reject", "Tolak"), {
                DiveRuntime.decline(approval.generation, approval.actionId, approval.revision)
            }, Modifier.weight(1f), contentColor = AksaraSemanticColour.error)
        }
    }
    snapshot.receipts.takeLast(4).forEach { receipt ->
        AksaraText("${receipt.step}. ${receipt.description} · ${receipt.outcome}", size = 12f, line = 18f)
    }
}

/**
 * Deliberate PTT device intent. Preparing resets hands-free recognition before
 * the user speaks. An interrupted pointer gesture cannot dispatch the task.
 */
@Composable
internal fun DiveVoiceTaskControl(snapshot: DiveRuntime.Snapshot, onTypeInstead: () -> Unit) {
    val context = LocalContext.current
    val taskInput by DiveVoiceService.taskInput.collectAsState()
    val agentMode by DiveVoiceService.handsFreeAgentMode.collectAsState()
    val agentProcessing by DiveVoiceService.handsFreeAgentProcessing.collectAsState()
    val bargeInAvailable by DiveVoiceService.handsFreeAgentBargeInAvailable.collectAsState()
    val voiceStatus by DiveVoiceService.status.collectAsState()
    val typeInstead by rememberUpdatedState(onTypeInstead)
    if (agentMode) {
        AksaraText(when {
            agentProcessing && bargeInAvailable -> uiLabel("Speak to interrupt the device agent", "Celah ejen peranti dengan suara")
            agentProcessing -> uiLabel("Voice interruption unavailable on this audio route. Use Interrupt.", "Celahan suara tidak tersedia pada laluan audio ini. Gunakan Celah.")
            voiceStatus in setOf("connecting", "reconnecting") -> uiLabel("Preparing hands-free agent", "Menyediakan ejen bebas tangan")
            voiceStatus == "thinking" -> uiLabel("Transcribing device task", "Mentafsir arahan peranti")
            else -> uiLabel("Hands-free Agent active. Speak a device task.", "Ejen bebas tangan aktif. Sebut tugasan peranti.")
        }, size = 13f, weight = 550, line = 19f)
        if (agentProcessing) {
            AksaraButton(uiLabel("Interrupt with voice", "Celah dengan suara"), {
                DiveVoiceService.interruptAgentWithVoice(context)
            })
        }
        AksaraButton(uiLabel("Exit hands-free agent", "Keluar ejen bebas tangan"), {
            DiveVoiceService.disableHandsFreeAgentMode(context)
        })
        return
    }
    val holdLabel = uiLabel("Hold to speak device task", "Tekan dan tahan arahan peranti")
    val releaseLabel = uiLabel("Release to submit", "Lepas untuk hantar")
    val typeLabel = uiLabel("Type device task instead", "Taip tugasan peranti")
    when (taskInput) {
        "idle" -> {
            AksaraText(uiLabel(
                "Voice task sends your goal and selected visible labels to ILMU AI / eligible Adaptive Fallback. Relevant saved preferences may be shared only if Memory and Context Sharing are enabled; visual context has separate consent.",
                "Tugasan suara menghantar matlamat dan label terpilih kepada ILMU AI / Adaptive Fallback yang layak. Pilihan tersimpan yang berkaitan digunakan hanya jika Memory dan Context Sharing aktif; konteks visual memerlukan izin berasingan."
            ), size = 12f, line = 18f)
            AksaraText(uiLabel(
                "Hands-free Agent treats speech heard while enabled as device tasks. Prior verified outcomes in this Dive session may provide context. Sensitive actions still need approval.",
                "Ejen bebas tangan menganggap pertuturan yang didengar semasa aktif sebagai tugasan peranti. Hasil disahkan dalam sesi Dive ini boleh digunakan sebagai konteks. Tindakan sensitif masih memerlukan kelulusan."
            ), size = 12f, line = 18f)
            AksaraButton(uiLabel("Enable hands-free agent", "Aktifkan ejen bebas tangan"), {
                DiveVoiceService.enableHandsFreeAgentMode(context)
            }, enabled = snapshot.session.phase.acceptsTask() && !snapshot.reviewRequired && voiceStatus !in setOf("thinking", "speaking", "stopping"))
            AksaraButton(uiLabel("Prepare voice task", "Sediakan tugasan suara"), {
                DiveVoiceService.prepareDeviceTaskInput(context)
            }, enabled = snapshot.session.phase.acceptsTask() && !snapshot.reviewRequired)
        }
        "ready", "held" -> {
            // Keep the same gesture coroutine across ready→held recomposition.
            // The owner, not the UI state, admits each pointer-down.
            AksaraGlassSurface(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .pointerInput(context) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            if (!DiveVoiceService.beginDeviceTaskUtterance(context)) return@awaitEachGesture
                            var submitted = false
                            try {
                                val up = waitForUpOrCancellation()
                                if (up != null) {
                                    up.consume()
                                    DiveVoiceService.endDeviceTaskUtterance(context)
                                    submitted = true
                                }
                            } finally {
                                if (!submitted) DiveVoiceService.cancelDeviceTaskUtterance(context)
                            }
                        }
                    }.semantics {
                        role = Role.Button
                        contentDescription = holdLabel
                        onClick(label = typeLabel) { typeInstead(); true }
                    },
                radius = 18.dp, role = LiquidGlassRole.Row, physics = false,
            ) {
                AksaraText(if (taskInput == "held") releaseLabel else holdLabel,
                    Modifier.align(Alignment.Center).padding(10.dp), size = 13f, weight = 550)
            }
        }
        "paused" -> {
            AksaraButton(uiLabel("Resume Voice", "Sambung Voice"), {
                DiveVoiceService.resumeVoiceConversation(context)
            })
            AksaraButton(typeLabel, typeInstead)
        }
        "preparing" -> AksaraText(uiLabel("Preparing microphone", "Menyediakan mikrofon"), size = 12f)
        "transcribing" -> AksaraText(uiLabel("Transcribing device task", "Mentafsir arahan peranti"), size = 12f)
        "running" -> AksaraText(uiLabel("Device task in progress", "Tugasan peranti sedang berjalan"), size = 12f)
    }
    if (taskInput in setOf("preparing", "ready", "held", "transcribing")) {
        AksaraButton(uiLabel("Cancel voice task", "Batal tugasan suara"), {
            DiveVoiceService.cancelDeviceTaskUtterance(context)
        })
    }
}
