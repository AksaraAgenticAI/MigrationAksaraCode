package my.aksara.nativeapp.feature.chat

import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.random.Random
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

/** One clip of a performance. [loop]: it goes on until something else happens. */
internal data class BisikStep(val clip: String, val loop: Boolean = false)

private val REACTIONS = setOf("Ambient", "Greeting", "Completed", "Error", "Cancelled", "Remembering")

/** What he does of his own accord between two rests. The two lists take turns, so the newer ones never crowd out the first. */
internal val BISIK_PASTIMES = listOf(listOf("IdleStretch", "IdlePlay"), listOf("IdleNuzzle", "IdleStartle", "IdlePeek", "IdleWave"))

/**
 * What Bisik plays for [clip], one after another. Work begins with an entrance and then goes round without coming back
 * to an empty pose; a reaction ends in the rest, and the rest itself is never the same for long. [laptop]: it is open now.
 */
internal fun bisikPlan(clip: String, laptop: Boolean, greet: Boolean, random: Random = Random): Sequence<BisikStep> = sequence {
    // Put the laptop away first. Only a stop or an error is shown at once.
    if (laptop && clip != "Working" && clip != "Error" && clip != "Cancelled") yield(BisikStep("Close"))
    when (clip) {
        "Working" -> { yield(BisikStep("Open")); yield(BisikStep("Typing", true)) }
        "Idle", in REACTIONS -> {
            if (clip != "Idle") yield(BisikStep(clip)) else if (greet) yield(BisikStep("Greeting"))
            val last = arrayOf("", ""); var turn = random.nextInt(2)
            while (true) {
                yield(BisikStep("Idle"))
                // Nothing comes again before something else of its own list has been seen.
                last[turn] = (BISIK_PASTIMES[turn] - last[turn]).random(random); yield(BisikStep(last[turn])); turn = 1 - turn
            }
        }
        else -> { yield(BisikStep(clip + "In")); yield(BisikStep(clip, true)) }
    }
}

/** Two pictures on top of each other: a clip that is interrupted melts into the next one, and one that has ended is simply followed by it. */
private class BisikStage(context: Context) : FrameLayout(context) {
    private val views = List(2) { ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; addView(this) } }
    private var front = 0
    private var whole = true

    suspend fun load(clip: String, motion: Boolean): Drawable = withContext(Dispatchers.IO) {
        val source = ImageDecoder.createSource(context.assets, "bisik/$clip.webp")
        if (motion) ImageDecoder.decodeDrawable(source) else BitmapDrawable(resources, ImageDecoder.decodeBitmap(source))
    }

    suspend fun show(drawable: Drawable, loop: Boolean, millis: Long) {
        val old = views[front]; val melt = !whole && old.drawable != null && drawable is AnimatedImageDrawable
        if (melt) front = 1 - front
        val view = views[front]
        view.alpha = if (melt) 0f else 1f
        if (melt) view.bringToFront()
        view.setImageDrawable(drawable)
        if (drawable !is AnimatedImageDrawable) { whole = true; clear(views[1 - front]); return }
        drawable.repeatCount = if (loop) AnimatedImageDrawable.REPEAT_INFINITE else 0
        // No framework animation callbacks: queued callbacks can outlive a disposed view.
        whole = false
        drawable.start()
        try {
            coroutineScope {
                val end = launch { if (loop) awaitCancellation() else delay(millis) }
                // The new one covers first and the old one goes then, so he is never seen through.
                if (melt) animate(0f, 1f, animationSpec = tween(MELT_MS, easing = LinearEasing)) { v, _ ->
                    view.alpha = (v * 2).coerceAtMost(1f); old.alpha = (2 - v * 2).coerceIn(0f, 1f)
                }
                clear(views[1 - front])
                end.join()
            }
            whole = true
        } finally {
            drawable.stop()
        }
    }

    private fun clear(view: ImageView) { view.setImageDrawable(null); view.alpha = 1f }
    fun clear() { views.forEach(::clear); whole = true }
    private companion object { const val MELT_MS = 160 }
}

@Composable
internal fun Bisik(state: String, motion: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val stage = remember(context) { BisikStage(context) }
    // His place in the 72 dp header stays 64 dp wide, and the artwork reaches past it (owner, 2027-01-01: larger). All clips
    // use one 256×256 canvas whose margin is empty, so what shows outside the header is at most the tip of an ear or a paw.
    Box(modifier.size(WorkspaceBisikSize).testTag("bisik-header"), contentAlignment = Alignment.Center) {
        AndroidView(factory = { stage }, modifier = Modifier.requiredSize(BisikArtworkSize))
    }
    val latest by rememberUpdatedState(state)
    val routes = remember(context) { mutableMapOf<String, String>() }
    val frames = remember(context) { mutableMapOf<String, Int>() }
    var greeted by remember { mutableStateOf(false) }
    LaunchedEffect(stage, lifecycle, motion) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            withContext(Dispatchers.Main.immediate) {
            try {
                if (routes.isEmpty()) withContext(Dispatchers.IO) {
                    fun read(name: String) = JSONObject(context.assets.open("bisik/$name.json").bufferedReader().use { it.readText() })
                    val lengths = read("clips"); for (key in lengths.keys()) frames[key] = lengths.getInt(key)
                    val states = read("states"); for (key in states.keys()) routes[key] = states.getString(key)
                }
                var laptop = false
                snapshotFlow { routes[latest] ?: "Idle" }.collectLatest { clip ->
                    if (!motion) {
                        stage.show(stage.load(if (clip == "Working") "Typing" else clip, false), false, 0)
                        return@collectLatest
                    }
                    val plan = bisikPlan(clip, laptop, !greeted).iterator()
                    laptop = clip == "Working"
                    if (clip == "Idle") greeted = true
                    coroutineScope {
                        fun next() = if (plan.hasNext()) plan.next().let { it to async { stage.load(it.clip, true) } } else null
                        var coming = next()
                        while (coming != null) {
                            val (step, drawable) = coming
                            val ready = drawable.await()
                            // The next one is decoded while this one plays, so nothing stands still between them.
                            coming = next()
                            stage.show(ready, step.loop, frames.getValue(step.clip) * 1000L / FPS)
                        }
                    }
                }
            } catch (error: java.io.IOException) {
                android.util.Log.w("Bisik", "Unable to decode island asset", error)
            } finally {
                stage.clear()
            }
            }
        }
    }
}

/** The canvas; he himself is about 68 dp high. */
private val BisikArtworkSize = 80.dp

/** The timeline of every clip in tools/living/bisik_acts.py. */
private const val FPS = 32
