package my.aksara.nativeapp.feature.dive

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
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
import my.aksara.nativeapp.core.design.AksaraButton
import my.aksara.nativeapp.core.design.AksaraGlassSurface
import my.aksara.nativeapp.core.design.AksaraText
import my.aksara.nativeapp.core.design.LiquidGlassRole
import my.aksara.nativeapp.feature.voice.DiveVoiceService

/** Small shared-material Stop surface; the system owns its overlay permission. */
internal class DiveOverlay(private val service: DiveAccessibilityService) : LifecycleOwner,
    ViewModelStoreOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry.createUnsafe(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore = ViewModelStore()
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: ComposeView? = null

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
    }

    fun show() {
        if (view != null) return
        val content = ComposeView(service).apply {
            setViewTreeLifecycleOwner(this@DiveOverlay)
            setViewTreeViewModelStoreOwner(this@DiveOverlay)
            setViewTreeSavedStateRegistryOwner(this@DiveOverlay)
            setContent {
                val snapshot by DiveRuntime.state.collectAsState()
                val voiceStatus by DiveVoiceService.status.collectAsState()
                val voiceRunning by DiveVoiceService.running.collectAsState()
                var expanded by remember { mutableStateOf(false) }
                var receipt by remember { mutableStateOf("") }
                AksaraGlassSurface(radius = 24.dp, role = LiquidGlassRole.Floating) {
                  Column(Modifier.widthIn(max = 320.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AksaraText("Dive · ${snapshot.elements.size}", size = 12f, line = 18f)
                        if (voiceRunning)
                            AksaraText("ILMU · $voiceStatus", size = 12f, line = 18f)
                        AksaraButton(if (expanded) "Close" else "Controls", { expanded = !expanded })
                        AksaraButton("Stop", { DiveRuntime.stop() })
                    }
                    if (expanded) {
                        if (voiceRunning)
                            AksaraButton("Stop ILMU Voice", { DiveVoiceService.stop(service) },
                                Modifier.padding(horizontal = 12.dp, vertical = 3.dp))
                        snapshot.elements.filter { it.action == "tap" }.take(4).forEach { element ->
                            AksaraButton("Tap: ${element.label}", {
                                val tap = DiveManualTap(snapshot.session.generation, snapshot.revision,
                                    snapshot.packageName, element.index, element.label)
                                receipt = if (service.manualTap(tap)) "Tapped" else "Screen changed; try again"
                            }, Modifier.padding(horizontal = 12.dp, vertical = 3.dp))
                        }
                        if (receipt.isNotBlank()) AksaraText(receipt, Modifier.padding(12.dp), size = 12f)
                    }
                  }
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (52 * service.resources.displayMetrics.density).toInt()
        }
        try {
            windows.addView(content, params)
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
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        windows.removeViewImmediate(content)
        content.disposeComposition()
        view = null
    }

    fun close() {
        hide()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
