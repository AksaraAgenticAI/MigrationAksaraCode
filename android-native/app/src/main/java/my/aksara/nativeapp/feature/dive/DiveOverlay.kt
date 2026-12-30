package my.aksara.nativeapp.feature.dive

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import my.aksara.nativeapp.NativeEntry
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraGlassSurface
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.LiquidGlassRole
import my.aksara.nativeapp.core.design.aksaraBouncyClick
import my.aksara.nativeapp.core.design.uiLabel
import my.aksara.nativeapp.feature.chat.WorkspaceStopControl
import my.aksara.nativeapp.feature.chat.NativeRuntimeBus
import my.aksara.nativeapp.feature.chat.ChatState
import my.aksara.nativeapp.feature.chat.activeWorkspaceOperations
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import my.aksara.nativeapp.feature.voice.DiveVoiceService
import java.util.Locale

/**
 * The external host of the one Dive Island presentation. Accessibility
 * permission owns this compact window; no draw-over-apps or screenshot grant
 * is requested. It never takes keyboard focus or intercepts outside touches.
 */
internal class DiveOverlay(private val service: DiveAccessibilityService) : LifecycleOwner,
    ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry.createUnsafe(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore = ViewModelStore()
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null
    private var panelWidth by mutableStateOf(320.dp)

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    private fun geometry(): DiveIslandGeometry.Position {
        val density = service.resources.displayMetrics.density
        val position = runCatching {
        val metrics = windows.maximumWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
        )
        val cutouts = metrics.windowInsets.displayCutout?.boundingRects.orEmpty().map {
            DiveIslandGeometry.Cutout(it.left, it.top, it.right, it.bottom)
        }
        DiveIslandGeometry.position(
            metrics.bounds.width(), insets.top, insets.left, insets.right, cutouts,
            (320 * density).toInt(), (8 * density).toInt().coerceAtLeast(1),
        )
        }.getOrElse {
            // Baseline top offset, no cutout alignment claimed without metrics.
            DiveIslandGeometry.Position(0, (52 * density).toInt(),
                minOf((320 * density).toInt(),
                    (service.resources.displayMetrics.widthPixels - (16 * density).toInt()).coerceAtLeast(1)))
        }
        panelWidth = (position.maximumWidth / density).dp
        return position
    }

    private fun layout(): WindowManager.LayoutParams {
        val position = geometry()
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = position.centerOffset
            y = position.top
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    /** Called by the service's actual configuration callback, not a polling timer. */
    fun refreshGeometry() {
        val content = view ?: return
        try {
            windows.updateViewLayout(content, layout())
        } catch (_: IllegalArgumentException) {
            hide()
        } catch (_: WindowManager.BadTokenException) {
            hide()
        }
    }

    fun show() {
        if (view != null || lifecycle.currentState == Lifecycle.State.DESTROYED) return
        val content = ComposeView(service).apply {
            setViewTreeLifecycleOwner(this@DiveOverlay)
            setViewTreeViewModelStoreOwner(this@DiveOverlay)
            setViewTreeSavedStateRegistryOwner(this@DiveOverlay)
            setContent {
                val snapshot by DiveRuntime.state.collectAsState()
                val voiceStatus by DiveVoiceService.status.collectAsState()
                val voiceRunning by DiveVoiceService.running.collectAsState()
                var expanded by remember { mutableStateOf(false) }
                var receipt by remember(snapshot.session.generation) { mutableStateOf("") }
                val english = uiLabel("en", "ms") == "en"
                val islandSignals = remember {
                    NativeRuntimeBus.state.map { runtime ->
                        Triple(runtime.latest[DiveIslandPresentation.MODULE]?.status,
                            runtime.latest[DiveIslandPresentation.VOICE_MODULE]?.status,
                            runtime.latest[DiveIslandPresentation.AGENT_MODE_MODULE]?.status == "active")
                    }.distinctUntilChanged()
                }
                val signals by islandSignals.collectAsState(
                    initial = NativeRuntimeBus.state.value.let {
                        Triple(it.latest[DiveIslandPresentation.MODULE]?.status,
                            it.latest[DiveIslandPresentation.VOICE_MODULE]?.status,
                            it.latest[DiveIslandPresentation.AGENT_MODE_MODULE]?.status == "active")
                    }
                )
                val status = DiveIslandPresentation.status(
                    signals.first ?: snapshot.session.phase.name.lowercase(Locale.ROOT),
                    signals.second, english, signals.third,
                ).orEmpty()
                val pending = snapshot.pendingApproval
                val visualTask by service.visualTask.state.collectAsState()
                val visualSharing by service.visualTask.sharing.collectAsState()
                LaunchedEffect(visualTask.request?.actionId,visualTask.phase,visualSharing) {
                    if (visualTask.request != null) {
                        if (visualTask.phase == "approval" || (visualSharing == null && visualTask.phase in setOf("capture","preview"))) expanded = true
                        else if (visualSharing != null && visualTask.phase in setOf("capturing","grounding","routine","checking")) expanded = false
                    }
                }
                // New approvals are visible without the user searching for them.
                LaunchedEffect(pending?.actionId) {
                    if (pending != null) expanded = true
                }
                AksaraGlassSurface(
                    Modifier.widthIn(max = panelWidth).semantics { contentDescription = "Aksara Dynamic Island" },
                    radius = 24.dp, role = LiquidGlassRole.Floating, physics = false, readable = true,
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AksaraText(
                                status, Modifier.weight(1f).aksaraBouncyClick { expanded = !expanded },
                                size = 13f, line = 18f, weight = 550, maxLines = 2,
                            )
                            WorkspaceStopControl(uiLabel("Stop Dive", "Hentikan Dive")) { DiveIslandRuntime.stop(service) }
                        }
                        if (visualSharing != null) {
                            AksaraText(uiLabel("Vision sharing on · Revoke","Perkongsian visual aktif · Tarik balik"),
                                Modifier.aksaraBouncyClick { service.visualTask.revoke() },size = 11f,line = 16f,maxLines = 1)
                        }
                        if (expanded) {
                            val maxHeight = (LocalConfiguration.current.screenHeightDp * .55f).dp
                            Column(
                                Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())
                                    .padding(top = 6.dp, bottom = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                DiveTaskDetails(snapshot)
                                val openSettings = {
                                    // A separate user tap in the visible activity
                                    // can request the Android microphone permission.
                                    service.startActivity(NativeEntry.intent(service, "dive")
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                if (voiceRunning) {
                                    AksaraText("ILMU · $voiceStatus", size = 12f, line = 18f)
                                    DiveVoiceTaskControl(snapshot) {
                                        DiveVoiceService.cancelDeviceTaskUtterance(service)
                                        openSettings()
                                    }
                                    AksaraButton(uiLabel("Stop ILMU Voice", "Henti ILMU Voice"), {
                                        DiveVoiceService.stop(service)
                                    })
                                }
                                AksaraButton(uiLabel("Open Dive settings", "Buka tetapan Dive"), openSettings)
                                if (snapshot.session.phase.acceptsTask()) {
                                    snapshot.elements.filter { it.action == "tap" }.take(4).forEach { element ->
                                        AksaraButton("Tap: ${element.label}", {
                                            val tap = DiveManualTap(
                                                snapshot.session.generation, snapshot.revision,
                                                snapshot.packageName, element.index, element.label,
                                            )
                                            receipt = if (service.manualTap(tap)) "Tapped" else "Screen changed; try again"
                                        })
                                    }
                                }
                                if (receipt.isNotBlank()) AksaraText(receipt, size = 12f)
                                visualSharing?.let { grant ->
                                    AksaraText(uiLabel("Visual sharing active for ${grant.packageName}","Perkongsian visual aktif untuk ${grant.packageName}"),size = 12f,line = 18f)
                                    AksaraButton(uiLabel("Revoke visual sharing","Tarik balik perkongsian visual"),service.visualTask::revoke)
                                }
                                DiveVisualTaskControls(service.visualTask, visualTask) { expanded = false }
                                DiveVisualControls(service.visual, snapshot)
                                // Reuse the actual workspace status mapper. Only
                                // fixed runtime metadata is read; no screen data,
                                // Chat model initialization or new operations.
                                val runtime by NativeRuntimeBus.state.collectAsState()
                                val other = remember(runtime.latest, english) {
                                    activeWorkspaceOperations(ChatState(), runtime, english = english)
                                        .filterNot { it.label == DiveIslandPresentation.LABEL }
                                }
                                if (other.isNotEmpty()) {
                                    AksaraText(uiLabel("Aksara activity", "Aktiviti Aksara"), size = 13f, weight = 650)
                                    other.forEach { activity ->
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Column(Modifier.weight(1f)) {
                                                AksaraText(activity.label, size = 12f, weight = 550)
                                                AksaraText(activity.status, size = 11f, line = 16f)
                                            }
                                            if (NativeRuntimeBus.cancellations.available(activity.label)) {
                                                WorkspaceStopControl(uiLabel("Stop ${activity.label}", "Hentikan ${activity.label}")) {
                                                    NativeRuntimeBus.cancellations.stop(activity.label)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        try {
            windows.addView(content, layout())
            view = content
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        } catch (_: WindowManager.BadTokenException) {
            content.disposeComposition()
        } catch (_: SecurityException) {
            content.disposeComposition()
        }
    }

    fun hide() {
        val content = view ?: return
        view = null
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        try {
            windows.removeViewImmediate(content)
        } catch (_: IllegalArgumentException) {
            // A disconnected accessibility window can already be detached.
        } finally {
            content.disposeComposition()
        }
    }

    fun close() {
        hide()
        if (lifecycle.currentState != Lifecycle.State.DESTROYED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            viewModelStore.clear()
        }
    }
}
