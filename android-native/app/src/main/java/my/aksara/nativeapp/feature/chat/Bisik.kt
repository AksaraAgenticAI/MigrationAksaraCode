package my.aksara.nativeapp.feature.chat

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Animatable2
import android.graphics.drawable.Drawable
import android.widget.ImageView
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONObject
import kotlin.coroutines.resume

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
    a.label == "Research" -> "Searching"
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
    try {
        if (loop) {
            drawable.start()
            awaitCancellation()
        } else suspendCancellableCoroutine<Unit> { done ->
            drawable.registerAnimationCallback(object : Animatable2.AnimationCallback() {
                override fun onAnimationEnd(d: Drawable) {
                    if (done.isActive) done.resume(Unit)
                }
            })
            drawable.start()
        }
    } finally {
        drawable.clearAnimationCallbacks()
        drawable.stop()
    }
}

@Composable
internal fun Bisik(state: String, motion: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember(context) { ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }
    AndroidView(factory = { view }, modifier = Modifier.size(52.dp))
    val latest by rememberUpdatedState(state)
    val routes = remember(context) { mutableMapOf<String, String>() }
    var greeted by remember { mutableStateOf(false) }
    LaunchedEffect(view, lifecycle, motion) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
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
                        if (laptop && clip == "Idle") view.playBisik("Close", false, true)
                        laptop = false
                        if (!greeted && clip == "Idle") {
                            greeted = true
                            view.playBisik("Greeting", false, true)
                        }
                        val repeat = clip !in setOf("Ambient", "Greeting", "Completed", "Error", "Cancelled", "Remembering")
                        view.playBisik(clip, repeat, true)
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
