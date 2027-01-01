package my.aksara.nativeapp.feature.chat

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONObject

// Stable operation identities take precedence over translated text.
internal fun bisikState(a: WorkspaceActivity?, failure: String?): String = when {
    a == null -> "Idle"
    a.label == "Recovery" -> if (failure == "cancelled") "Cancelled" else "Error"
    a.label == "Ambient" -> "Ambient"
    a.label == "Dreaming Memory" -> "Dreaming"
    a.finished -> "Completed"
    a.label == "Live Translation" -> "Translating"
    a.label == "Voice" && a.status == "Speaking" -> "Speaking"
    a.label == "Voice" && a.status == "Connecting Voice Chat" -> "Reconnecting"
    a.label == "Voice Notes" && a.status == "Recording" -> "Listening"
    a.thought != null -> a.thought.name.lowercase().replaceFirstChar { it.uppercase() }
    a.label == "Voice" -> "Waiting"
    a.label == "Reading Mode" -> "Reading"
    a.label == "Listen" -> "Speaking"
    a.label == "Typewriter" -> "Writing"
    a.label == "Model" && a.status == "Verifying Model" -> "Verifying"
    a.label == "Model" && a.status == "Waiting for Network" -> "Reconnecting"
    a.label == "Cortex" || a.label == "Ubuntu" -> "Executing"
    a.label == "Gutenberg" -> "Downloading"
    a.label == "Generate Image" -> "Creating"
    a.label == "Generate Video" -> "Rendering"
    a.label == "Notice" -> "Idle"
    a.compactDownloadStatus != null -> "Downloading"
    else -> "Working"
}

private suspend fun ImageView.playBisik(clip: String, loop: Boolean, motion: Boolean) {
    val drawable = withContext(Dispatchers.IO) {
        val source = ImageDecoder.createSource(context.assets, "bisik/$clip.webp")
        if (motion) ImageDecoder.decodeDrawable(source)
        else android.graphics.drawable.BitmapDrawable(resources, ImageDecoder.decodeBitmap(source))
    }
    setImageDrawable(drawable)
    if (drawable !is AnimatedImageDrawable) return
    drawable.repeatCount = if (loop) AnimatedImageDrawable.REPEAT_INFINITE else 0
    // No framework animation callbacks: queued callbacks can outlive a disposed view.
    // Timings from the 32 fps Blender timeline, in milliseconds.
    try {
        drawable.start()
        if (loop) awaitCancellation()
        delay(when (clip) {
            "Open" -> 1125L
            "Close" -> 875L
            else -> 2000L
        })
    } finally {
        drawable.stop()
    }
}

@Composable
internal fun Bisik(state: String, motion: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Enlarge the artwork around its centre within the fixed 72 dp header.
    // Keep the 64 dp layout slot and the same hit testing and alignment.
    val view = remember(context) {
        ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            scaleX = 68f / WorkspaceBisikSize.value
            scaleY = scaleX
        }
    }
    // All clips use the same 192×192 canvas; use FIT_CENTER so the entire animated silhouette
    // (including gestures and props that reach the asset edges) is visible without clipping.
    AndroidView(factory = { view }, modifier = modifier.size(WorkspaceBisikSize).testTag("bisik-header"))
    val latest by rememberUpdatedState(state)
    val routes = remember(context) { mutableMapOf<String, String>() }
    var greeted by remember { mutableStateOf(false) }
    LaunchedEffect(view, lifecycle, motion) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withContext(Dispatchers.Main.immediate) {
            try {
                if (routes.isEmpty()) withContext(Dispatchers.IO) {
                    val json = JSONObject(context.assets.open("bisik/states.json").bufferedReader().use { it.readText() })
                    for (key in json.keys()) routes[key] = json.getString(key)
                }
                var laptop = false
                snapshotFlow { routes[latest] ?: "Idle" }.collectLatest { clip ->
                    if (!motion) {
                        view.playBisik(if (clip == "Working") "Typing" else clip, false, false)
                        return@collectLatest
                    }
                    if (clip == "Working") {
                        laptop = true
                        view.playBisik("Open", false, true)
                        view.playBisik("Typing", true, true)
                    } else {
                        // Put the laptop away first. Only a stop or an error is shown at once.
                        val close = laptop && clip !in setOf("Error", "Cancelled")
                        laptop = false
                        if (close) view.playBisik("Close", false, true)
                        if (!greeted && clip == "Idle") {
                            greeted = true
                            view.playBisik("Greeting", false, true)
                        }
                        val repeat = clip !in setOf("Ambient", "Greeting", "Completed", "Error", "Cancelled", "Remembering")
                        view.playBisik(clip, repeat, true)
                        // A one-shot reaction returns to breathing until the next event.
                        if (!repeat) view.playBisik("Idle", true, true)
                    }
                }
            } catch (error: java.io.IOException) {
                android.util.Log.w("Bisik", "Unable to decode island asset", error)
            } finally {
                view.setImageDrawable(null)
            }
            }
        }
    }
}
