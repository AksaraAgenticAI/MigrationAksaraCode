package my.aksara.nativeapp.feature.chat

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.rememberAksaraPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.feature.dive.DiveAccessibilityService
import my.aksara.nativeapp.feature.dive.DivePhase
import my.aksara.nativeapp.feature.dive.DiveRuntime
import my.aksara.nativeapp.feature.voice.DiveVoiceService
import my.aksara.nativeapp.feature.voice.IlmuVoiceConsent

@Composable
internal fun DiveDeeperSettings() {
    val context = LocalContext.current
    val snapshot by DiveRuntime.state.collectAsState()
    val voiceStatus by DiveVoiceService.status.collectAsState()
    val voiceRunning by DiveVoiceService.running.collectAsState()
    val microphone = rememberAksaraPermission(AksaraPermission.MICROPHONE)
    var voiceNotice by androidx.compose.runtime.remember { mutableStateOf("") }
    val lifecycle = LocalLifecycleOwner.current
    var resumed by androidx.compose.runtime.remember { mutableStateOf(0) }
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
    val running = snapshot.session.phase == DivePhase.OBSERVING
    AksaraSettingsCluster(readable = true) {
        Column(Modifier.padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AksaraText("Dive Deeper", size = 18f, line = 24f, weight = 650)
            AksaraText("Buka akses Android, kemudian mula sesi untuk membaca kawalan yang kelihatan dalam aplikasi lain. Hentikan sesi di sini bila selesai.", size = 13f, line = 19f)
            AksaraText(if (enabled) "Akses Android aktif" else "Akses Android belum aktif", size = 13f, line = 19f)
            if (!enabled) AksaraButton("Buka Accessibility Settings", {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            if (enabled) AksaraButton(if (running) "Stop Dive" else "Start Dive", {
                if (running) { DiveRuntime.stop(); DiveVoiceService.stop(context) }
                else DiveRuntime.begin()
            })
            if (running) {
                AksaraText("ILMU Voice: $voiceStatus", size = 12f, line = 18f)
                if (!voiceRunning) {
                    AksaraButton("Start ILMU Voice in Dive", {
                        if (!IlmuVoiceConsent.allowed(context)) voiceNotice = "Enable ILMU Voice Data in Privacy first"
                        else microphone.request(true) { granted ->
                            if (granted) DiveVoiceService.start(context)
                            else voiceNotice = "Microphone permission required"
                        }
                    })
                } else AksaraButton("Stop ILMU Voice", { DiveVoiceService.stop(context) })
                if (voiceNotice.isNotBlank()) AksaraText(voiceNotice, size = 12f, line = 18f)
                AksaraText("Aplikasi: ${snapshot.packageName.ifBlank { "Menunggu skrin" }}", size = 13f, line = 19f)
                snapshot.elements.take(12).forEach { element ->
                    AksaraText("${element.action}: ${element.label}", size = 12f, line = 18f)
                }
            }
        }
    }
}
