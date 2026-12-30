package my.aksara.nativeapp.feature.chat

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.rememberAksaraPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.AksaraTypography
import my.aksara.nativeapp.core.design.AksaraUnifiedGlass
import my.aksara.nativeapp.core.design.uiLabel
import my.aksara.nativeapp.feature.dive.DiveAccessibilityService
import my.aksara.nativeapp.feature.dive.DiveAdaptivePlanner
import my.aksara.nativeapp.feature.dive.DiveIslandRuntime
import my.aksara.nativeapp.feature.dive.DiveRuntime
import my.aksara.nativeapp.feature.dive.DiveTaskDetails
import my.aksara.nativeapp.feature.dive.DiveVoiceTaskControl
import my.aksara.nativeapp.feature.dive.acceptsTask
import my.aksara.nativeapp.feature.voice.DiveVoiceService
import my.aksara.nativeapp.feature.voice.IlmuVoiceConsent

@Composable
internal fun DiveDeeperSettings() {
    val context = LocalContext.current
    val snapshot by DiveRuntime.state.collectAsState()
    val voiceStatus by DiveVoiceService.status.collectAsState()
    val voiceRunning by DiveVoiceService.running.collectAsState()
    val microphone = rememberAksaraPermission(AksaraPermission.MICROPHONE)
    val focus = LocalFocusManager.current
    var voiceNotice by remember { mutableStateOf("") }
    var goal by remember(snapshot.session.generation) { mutableStateOf("") }
    var taskNotice by remember(snapshot.session.generation) { mutableStateOf("") }
    val lifecycle = LocalLifecycleOwner.current
    var resumed by remember { mutableStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumed++
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    @Suppress("UNUSED_VARIABLE") val refresh = resumed
    val manager = context.getSystemService(AccessibilityManager::class.java)
    val enabled = manager?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        ?.any { it.resolveInfo.serviceInfo.name == DiveAccessibilityService::class.java.name } == true
    val running = snapshot.session.isActive
    val goalLabel = if (snapshot.goal.isNotBlank() && snapshot.session.phase in setOf(my.aksara.nativeapp.feature.dive.DivePhase.PAUSED, my.aksara.nativeapp.feature.dive.DivePhase.COMPLETED, my.aksara.nativeapp.feature.dive.DivePhase.FAILED)) uiLabel("Follow-up task", "Arahan susulan") else uiLabel("Device task", "Tugasan peranti")
    val busyNotice = uiLabel("Task could not start. Check the active session.", "Tugasan tidak dapat dimulakan. Semak sesi aktif.")
    val consentNotice = uiLabel("Enable ILMU Voice Data in Privacy first", "Aktifkan ILMU Voice Data dalam Privasi dahulu")
    val microphoneNotice = uiLabel("Microphone permission required", "Kebenaran mikrofon diperlukan")
    AksaraSettingsCluster(readable = true) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AksaraText(uiLabel(
                "Enable Android accessibility, then start an explicit device-control session. Stop ends actions and audio.",
                "Aktifkan akses Android, kemudian mulakan sesi kawalan peranti. Stop menghentikan tindakan dan audio."
            ), size = 13f, line = 19f)
            AksaraText(if (enabled) uiLabel("Android access active", "Akses Android aktif") else uiLabel("Android access inactive", "Akses Android belum aktif"), size = 13f, line = 19f)
            if (!enabled) AksaraButton(uiLabel("Open Accessibility Settings", "Buka Accessibility Settings"), {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            if (running || enabled) AksaraButton(if (running) "Stop Dive" else "Start Dive", {
                if (running) DiveIslandRuntime.stop(context)
                else DiveRuntime.begin()
            })
            if (running) {
                DiveTaskDetails(snapshot)
                val voiceTaskInput by DiveVoiceService.taskInput.collectAsState()
                val handsFreeAgent by DiveVoiceService.handsFreeAgentMode.collectAsState()
                val isFollowUp = snapshot.goal.isNotBlank() && snapshot.session.phase in setOf(
                    my.aksara.nativeapp.feature.dive.DivePhase.PAUSED,
                    my.aksara.nativeapp.feature.dive.DivePhase.COMPLETED,
                    my.aksara.nativeapp.feature.dive.DivePhase.FAILED,
                )
                val canSubmit = !snapshot.reviewRequired && (snapshot.session.phase.acceptsTask() || isFollowUp) && !handsFreeAgent && voiceTaskInput in setOf("idle", "paused")
                AksaraText(uiLabel(
                    "Device task shares the goal and visible labels with ILMU / eligible Adaptive. Saved preferences require Memory and Context Sharing. Images need separate consent.",
                    "Tugasan kongsi matlamat dan label terpilih dengan ILMU / Adaptive yang layak. Keutamaan tersimpan memerlukan Memory dan Context Sharing. Imej perlukan kelulusan lain."
                ), size = 12f, line = 18f)
                BasicTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .semantics { contentDescription = goalLabel },
                    enabled = canSubmit,
                    textStyle = AksaraTypography.style(13f, color = AksaraUnifiedGlass.primary),
                    cursorBrush = SolidColor(AksaraUnifiedGlass.primary),
                    decorationBox = { inner ->
                        Box {
                            if (goal.isBlank()) AksaraText(goalLabel, size = 13f, color = AksaraUnifiedGlass.muted)
                            inner()
                        }
                    },
                )
                AksaraButton(if (isFollowUp) uiLabel("Submit follow-up", "Hantar arahan susulan") else uiLabel("Start device task", "Mulakan tugasan peranti"), {
                    focus.clearFocus()
                    val planner = DiveAdaptivePlanner(context.applicationContext)
                    val admitted = if (isFollowUp) DiveRuntime.startFollowUp(goal.trim(), planner) else DiveRuntime.startTask(goal.trim(), planner)
                    if (admitted) {
                        goal = ""
                        taskNotice = ""
                    } else taskNotice = busyNotice
                }, enabled = canSubmit && goal.isNotBlank())
                if (taskNotice.isNotBlank()) AksaraText(taskNotice, size = 12f, line = 18f)

                AksaraText("ILMU Voice: $voiceStatus", size = 12f, line = 18f)
                if (!voiceRunning) {
                    AksaraButton(uiLabel("Start ILMU Voice in Dive", "Mula ILMU Voice dalam Dive"), {
                        if (!IlmuVoiceConsent.allowed(context)) voiceNotice = consentNotice
                        else microphone.request(true) { granted ->
                            if (granted) {
                                DiveVoiceService.start(context)
                                voiceNotice = ""
                            } else voiceNotice = microphoneNotice
                        }
                    })
                } else {
                    DiveVoiceTaskControl(snapshot) {
                        DiveVoiceService.cancelDeviceTaskUtterance(context)
                        // The typed field is already present above; an accessible
                        // user retains full keyboard access to an explicit submit.
                    }
                    AksaraButton("Stop ILMU Voice", { DiveVoiceService.stop(context) })
                }
                if (voiceNotice.isNotBlank()) AksaraText(voiceNotice, size = 12f, line = 18f)
                if (snapshot.packageName.isNotBlank()) {
                    AksaraText(snapshot.packageName, size = 12f, line = 18f)
                }
            }
        }
    }
}
