package my.aksara.nativeapp.feature.chat

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Recent non-consuming pointer origin for Fluidity navigation and Sara gaze. */
internal object WorkspacePointerOrigin {
    @Volatile var at: Offset? = null
        set(value) { field = value; if (value != null) { last = value; since = android.os.SystemClock.uptimeMillis() } }
    private var last: Offset? = null
    private var since = 0L
    /** The place of a tap that has just been, for a page that grows out of its button; not the place of an old one. */
    fun recent(within: Long = 900L): Offset? = last?.takeIf { android.os.SystemClock.uptimeMillis() - since <= within }
}

/** Observe pointer input without intercepting gestures. */
internal fun Modifier.workspacePointerOrigin(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        try {
            while (true) WorkspacePointerOrigin.at = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.pressed }?.position
        } finally { WorkspacePointerOrigin.at = null }
    }
}
