package my.aksara.nativeapp.feature.dive

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** Opt-in observation bridge. Android exposes other apps only after the user enables this service. */
class DiveAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlay: DiveOverlay? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        overlay = DiveOverlay(this)
        scope.launch {
            DiveRuntime.state.collectLatest { snapshot ->
                if (snapshot.session.phase == DivePhase.OBSERVING) overlay?.show()
                else overlay?.hide()
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val session = DiveRuntime.state.value.session
        if (session.phase != DivePhase.OBSERVING) return
        val activePackage = event?.packageName?.toString() ?: return
        if (activePackage == packageName || activePackage.isBlank()) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != activePackage) return
        DiveRuntime.observe(session.generation, activePackage, compact(root))
    }

    override fun onInterrupt() { DiveRuntime.stop() }
    override fun onDestroy() {
        DiveRuntime.stop()
        scope.cancel()
        overlay?.close()
        overlay = null
        super.onDestroy()
    }

    private fun compact(root: AccessibilityNodeInfo): List<DiveElement> {
        val result = ArrayList<DiveElement>(80)
        val queue = ArrayDeque<Pair<AccessibilityNodeInfo, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited++ < 240 && result.size < 80) {
            val (node, depth) = queue.removeFirst()
            val privateField = node.isPassword || node.isEditable ||
                node.className?.toString()?.contains("EditText", ignoreCase = true) == true
            // No text from editable fields, even when Android does not mark them as passwords.
            if (!privateField && node.isVisibleToUser) {
                val label = (node.contentDescription ?: node.text)?.toString()
                    ?.replace(Regex("\\s+"), " ")?.trim()?.take(100).orEmpty()
                if (label.isNotBlank() && (node.isClickable || node.isScrollable)) {
                    result.add(DiveElement(result.size, label,
                        if (node.isScrollable) "scroll" else "tap"))
                }
            }
            if (depth < 12 && !privateField) {
                for (i in 0 until minOf(node.childCount, 40)) {
                    node.getChild(i)?.let { queue.add(it to depth + 1) }
                }
            }
        }
        return result
    }
}
