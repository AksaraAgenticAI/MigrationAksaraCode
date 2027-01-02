package my.aksara.nativeapp.feature.studio.video

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.feature.studio.StudioEditor
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.studio.StudioConfirm
import my.aksara.nativeapp.feature.studio.StudioInput
import my.aksara.nativeapp.feature.studio.StudioSectionHeader
import java.io.File
import java.util.Locale

private enum class VideoPage { CANVAS, GALLERY, HISTORY, SETTINGS }

/** Drafts survive closing the workspace and process recreation; nothing is generated from a draft automatically. */
private class VideoDraftStore(context: Context) {
    private val prefs = context.getSharedPreferences("aksara-generate-video-v1", Context.MODE_PRIVATE)
    var prompt: String get() = prefs.getString("prompt", "").orEmpty(); set(v) { prefs.edit().putString("prompt", v.take(4000)).apply() }
    var mode: VideoMode get() = runCatching { VideoMode.valueOf(prefs.getString("mode", VideoMode.TEXT_TO_VIDEO.name)!!) }.getOrDefault(VideoMode.TEXT_TO_VIDEO); set(v) { prefs.edit().putString("mode", v.name).apply() }
    var reference: String? get() = prefs.getString("reference", null)?.takeIf { File(it).isFile }; set(v) { prefs.edit().putString("reference", v).apply() }
    var duration: Int get() = prefs.getInt("duration", 0); set(v) { prefs.edit().putInt("duration", v).apply() }
}

private fun formatClock(ms: Long): String { val s = (ms / 1000).coerceAtLeast(0); return String.format(Locale.US, "%d:%02d", s / 60, s % 60) }

/** Shared player for Canvas preview and fullscreen: play/pause, seek and elapsed time on the platform VideoView. */
@Composable
private fun VideoPlayback(path: String, modifier: Modifier, autoPlay: Boolean = false) {
    var view by remember(path) { mutableStateOf<VideoView?>(null) }
    var playing by remember(path) { mutableStateOf(false) }
    var position by remember(path) { mutableLongStateOf(0L) }
    var duration by remember(path) { mutableLongStateOf(0L) }
    LaunchedEffect(view, playing) { while (playing) { view?.let { position = it.currentPosition.toLong() }; delay(250) } }
    DisposableEffect(path) { onDispose { view?.stopPlayback() } }
    Column(modifier) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            AndroidView(factory = { ctx -> VideoView(ctx).apply {
                setVideoPath(path)
                setOnPreparedListener { mp -> duration = mp.duration.toLong(); if (autoPlay) { start(); playing = true } }
                setOnCompletionListener { playing = false; position = duration }
                view = this
            } }, modifier = Modifier.aspectRatio(9f / 16f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AksaraButton("", { view?.let { if (playing) it.pause() else it.start(); playing = !playing } }, Modifier.size(38.dp), icon = if (playing) "pause" else "play")
            Slider(value = if (duration > 0) position.toFloat() / duration else 0f, onValueChange = { f -> position = (f * duration).toLong(); view?.seekTo(position.toInt()) },
                modifier = Modifier.weight(1f), enabled = duration > 0)
            AksaraText(formatClock(position) + " / " + formatClock(duration), size = 10f, color = AksaraColors.muted, tabularNums = true)
        }
    }
}

@Composable
private fun VideoFullscreen(path: String, onClose: () -> Unit) {
    AksaraNativeGlassDialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AksaraGlassSurface(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), radius = 27.dp, role = LiquidGlassRole.Modal, border = Color.Transparent) {
            Column(Modifier.fillMaxSize().padding(15.dp)) {
                my.aksara.nativeapp.feature.chat.AksaraDialogHeader(uiLabel("Video Preview", "Pratonton Video"), onClose, size = 16f)
                VideoPlayback(path, Modifier.fillMaxWidth().weight(1f), autoPlay = true)
            }
        }
    }
}

@Composable
private fun VideoThumb(job: VideoJob, modifier: Modifier) {
    val thumb by produceState<Bitmap?>(null, job.thumbnailPath) {
        value = job.thumbnailPath?.let { p -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = 2 }) }.getOrNull() } }
    }
    Box(modifier.aspectRatio(9f / 16f).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        thumb?.let { Image(it.asImageBitmap(), uiLabel("Video thumbnail", "Lakaran kecil video"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: AksaraIcon("generate-video", Modifier.size(28.dp), AksaraUnifiedGlass.primary)
    }
}

private fun stateLabel(job: VideoJob): String = when (job.state) {
    VideoJobState.QUEUED -> "Queued"
    VideoJobState.SUBMITTING -> "Submitting"
    VideoJobState.RUNNING -> job.progressPercent?.let { "Generating · $it%" } ?: "Generating"
    VideoJobState.DOWNLOADING -> job.progressPercent?.let { "Downloading · $it%" } ?: "Downloading"
    VideoJobState.VALIDATING -> "Validating output"
    VideoJobState.SUCCEEDED -> "Ready"
    VideoJobState.FAILED -> "Failed" + (job.error?.let { " · $it" } ?: "")
    VideoJobState.CANCELLED -> "Cancelled"
}

@Composable
fun GenerateVideoContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drafts = remember(context) { VideoDraftStore(context) }
    val engine = remember(context) { VideoStudioRuntime.engine(context) }
    val jobs by engine.jobs.collectAsState()
    var page by rememberSaveable { mutableStateOf(VideoPage.CANVAS.name) }
    var prompt by rememberSaveable { mutableStateOf(drafts.prompt) }
    var mode by rememberSaveable { mutableStateOf(drafts.mode) }
    var reference by rememberSaveable { mutableStateOf(drafts.reference) }
    var duration by rememberSaveable { mutableIntStateOf(drafts.duration) }
    var message by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf<String?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    val capabilities by produceState<VideoProviderCapabilities?>(null) { value = VideoStudioRuntime.activeCapabilities() }
    LaunchedEffect(prompt) { drafts.prompt = prompt }
    LaunchedEffect(mode) { drafts.mode = mode }
    LaunchedEffect(reference) { drafts.reference = reference }
    LaunchedEffect(duration) { drafts.duration = duration }
    LaunchedEffect(capabilities) { capabilities?.let { c -> if (duration !in c.durationsSeconds) duration = c.durationsSeconds.first() } }
    val active = jobs.firstOrNull { it.state.active }
    my.aksara.nativeapp.feature.chat.RegisterWorkspaceCancellation("Generate Video", active != null) { active?.let { engine.cancel(it.id) } }
    val referencePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            try { reference = VideoStudioRuntime.importReference(context, uri).path; mode = VideoMode.IMAGE_TO_VIDEO; message = "Reference image ready." }
            catch (e: CancellationException) { throw e } catch (e: Exception) { message = e.message.orEmpty() }
        }
    }
    val referenceBitmap by produceState<Bitmap?>(null, reference) {
        value = reference?.let { p -> withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = 4 }) }.getOrNull() } }
    }

    fun generate() {
        val caps = capabilities ?: return
        if (submitting) return
        submitting = true
        val ref = if (mode == VideoMode.IMAGE_TO_VIDEO) reference else null
        val request = VideoGenerationRequest(prompt, mode, ref, ref?.let { File(it).length() } ?: 0, duration, caps.providerId)
        scope.launch {
            try {
                message = when (val result = engine.submit(request)) {
                    is VideoGenerationEngine.SubmitResult.Started -> { selectedId = result.job.id; "Generation started." }
                    is VideoGenerationEngine.SubmitResult.Duplicate -> { selectedId = result.job.id; "This request is already generating." }
                    is VideoGenerationEngine.SubmitResult.Rejected -> result.reasons.joinToString(" · ")
                }
            } finally { submitting = false }
        }
    }
    val editorAvailable = remember(context) { StudioEditor.available(context) }
    val editorFailed = uiLabel("Editor could not be opened.", "Editor tidak dapat dibuka.")
    fun edit(job: VideoJob) {
        val file = job.outputPath?.let(::File)?.takeIf { it.isFile } ?: return
        try { StudioEditor.open(context, file, "video/mp4") } catch (_: Exception) { message = editorFailed }
    }
    fun share(job: VideoJob) {
        val file = File(job.outputPath ?: return)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".autonomous.files", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(VideoPage.CANVAS to uiLabel("Canvas", "Kanvas"), VideoPage.GALLERY to uiLabel("Gallery", "Galeri"), VideoPage.HISTORY to uiLabel("History", "Sejarah"), VideoPage.SETTINGS to uiLabel("Settings", "Tetapan")).forEach { (p, label) ->
            AksaraButton(label, { page = p.name }, Modifier.weight(1f), size = 10f, height = 36.dp, radius = 12.dp, contentColor = if (page == p.name) AksaraColors.foregroundInk else AksaraColors.muted)
        }
    }
    Spacer(Modifier.height(12.dp))
    when (page) {
        VideoPage.CANVAS.name -> {
            val shown = jobs.firstOrNull { it.id == selectedId } ?: active
            AksaraGlassSurface(Modifier.fillMaxWidth().height(300.dp), radius = 22.dp, blur = 5.dp, border = Color.Transparent, role = LiquidGlassRole.Row) {
                val out = shown?.outputPath?.takeIf { shown.state == VideoJobState.SUCCEEDED && File(it).isFile }
                if (out != null) VideoPlayback(out, Modifier.fillMaxSize().padding(6.dp))
                else Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    AksaraIcon("generate-video", Modifier.size(40.dp), AksaraUnifiedGlass.primary)
                    AksaraText(shown?.let { stateLabel(it) } ?: uiLabel("Empty canvas", "Kanvas kosong"), size = 15f, weight = 650)
                    AksaraText("Portrait 9:16 · up to 720×1280", size = 10f, color = AksaraColors.muted)
                }
            }
            if (shown != null && shown.state == VideoJobState.SUCCEEDED) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                AksaraButton(uiLabel("Fullscreen", "Skrin penuh"), { selectedId = shown.id; dialog = "fullscreen" }, Modifier.weight(1f), height = 34.dp, size = 10f)
                AksaraButton(uiLabel("Save", "Simpan"), { scope.launch { message = try { VideoStudioRuntime.export(context, shown); "Saved to Movies/Aksara." } catch (e: CancellationException) { throw e } catch (e: Exception) { e.message.orEmpty() } } }, Modifier.weight(1f), height = 34.dp, size = 10f)
                AksaraButton(uiLabel("Share", "Kongsi"), { share(shown) }, Modifier.weight(1f), height = 34.dp, size = 10f)
            }
            if (shown != null && shown.state == VideoJobState.SUCCEEDED && editorAvailable) {
                Spacer(Modifier.height(5.dp))
                AksaraButton(uiLabel("Edit in Editor", "Sunting dalam Editor"), { edit(shown) }, Modifier.fillMaxWidth(), height = 34.dp, size = 10f)
            }
            Spacer(Modifier.height(11.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(VideoMode.TEXT_TO_VIDEO to uiLabel("Text to Video", "Teks ke Video"), VideoMode.IMAGE_TO_VIDEO to uiLabel("Image to Video", "Imej ke Video")).forEach { (m, label) ->
                    AksaraButton(label, { mode = m }, Modifier.weight(1f), size = 10f, height = 34.dp, contentColor = if (mode == m) AksaraColors.foregroundInk else AksaraColors.muted)
                }
            }
            if (mode == VideoMode.IMAGE_TO_VIDEO) {
                Spacer(Modifier.height(7.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AksaraGlassSurface(Modifier.width(64.dp).aspectRatio(9f / 16f), radius = 10.dp, border = Color.Transparent, role = LiquidGlassRole.Row) {
                        referenceBitmap?.let { Image(it.asImageBitmap(), uiLabel("Reference image", "Imej rujukan"), Modifier.fillMaxSize().aksaraBouncyClick { dialog = "reference" }, contentScale = ContentScale.Crop) }
                            ?: AksaraIcon("image", Modifier.align(Alignment.Center).size(22.dp), AksaraUnifiedGlass.primary)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        AksaraButton(if (reference == null) uiLabel("Select reference", "Pilih rujukan") else uiLabel("Change reference", "Tukar rujukan"), { referencePicker.launch("image/*") }, Modifier.fillMaxWidth(), size = 10f, height = 32.dp)
                        if (reference != null) AksaraButton(uiLabel("Remove reference", "Buang rujukan"), { reference = null }, Modifier.fillMaxWidth(), size = 10f, height = 30.dp)
                    }
                }
            }
            Spacer(Modifier.height(9.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AksaraText(uiLabel("Video prompt", "Arahan video"), Modifier.weight(1f), size = 13f, weight = 650)
                AksaraText(prompt.length.toString() + "/" + (capabilities?.maxPromptChars ?: 2000), size = 10f, color = AksaraColors.muted)
            }
            Spacer(Modifier.height(4.dp))
            StudioInput(prompt, { prompt = it.take(4000) }, uiLabel("Describe the scene and its motion", "Terangkan babak dan gerakannya"), 94.dp)
            Spacer(Modifier.height(7.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                AksaraButton(uiLabel("Video templates", "Templat Video"), { dialog = "templates" }, Modifier.weight(1f), size = 10f, height = 34.dp)
                AksaraButton(uiLabel("Prompt ideas", "Idea Prompt"), { dialog = "ideas" }, Modifier.weight(1f), size = 10f, height = 34.dp)
            }
            capabilities?.let { caps ->
                if (caps.durationsSeconds.size > 1) {
                    Spacer(Modifier.height(7.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        caps.durationsSeconds.forEach { d -> AksaraButton("${d}s", { duration = d }, Modifier.weight(1f), size = 10f, height = 32.dp, contentColor = if (duration == d) AksaraColors.foregroundInk else AksaraColors.muted) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (capabilities == null) {
                // Minimal unavailable state: no fake generation, progress or gallery content.
                AksaraText(uiLabel("Video generation is unavailable until a compatible provider is configured. Your draft is kept.",
                    "Penjanaan video belum tersedia sehingga penyedia serasi dikonfigurasi. Draf disimpan."), size = 10.5f, line = 15f, color = AksaraColors.muted)
            } else if (active != null) {
                AksaraButton(uiLabel("Stop generation", "Hentikan penjanaan"), { engine.cancel(active.id) }, Modifier.fillMaxWidth(), height = 47.dp, size = 14f, contentColor = AksaraSemanticColour.primary)
            } else {
                AksaraButton(uiLabel("Generate Video", "Jana Video"), { generate() }, Modifier.fillMaxWidth(), height = 47.dp, size = 14f,
                    enabled = !submitting && prompt.trim().length >= VideoRequestValidator.MIN_PROMPT && (mode == VideoMode.TEXT_TO_VIDEO || reference != null), contentColor = AksaraSemanticColour.primary)
            }
            if (message.isNotBlank()) { Spacer(Modifier.height(5.dp)); AksaraText(message, size = 10.5f, line = 15f, color = AksaraColors.muted) }
        }
        VideoPage.GALLERY.name, VideoPage.HISTORY.name -> {
            val gallery = page == VideoPage.GALLERY.name
            AksaraText(if (gallery) uiLabel("Video Gallery", "Galeri Video") else uiLabel("Generation History", "Sejarah penjanaan"), size = 14f, weight = 650, family = AksaraTypography.heading)
            Spacer(Modifier.height(8.dp))
            AksaraGlobalSearchField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), contentDescription = uiLabel("Search videos", "Cari video"), maxLength = 100)
            Spacer(Modifier.height(8.dp))
            val found = jobs.filter { (!gallery || it.state == VideoJobState.SUCCEEDED) && (search.isBlank() || it.prompt.contains(search, true)) }
            if (found.isEmpty()) AksaraText(if (gallery) uiLabel("No generated videos yet.", "Belum ada video dijana.") else uiLabel("No generation history yet.", "Belum ada sejarah penjanaan."), size = 11f, color = AksaraColors.muted)
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (gallery) items(found.chunked(2), key = { it.first().id }) { group ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { job ->
                            AksaraGlassSurface(Modifier.weight(1f), radius = 15.dp, blur = 5.dp) {
                                Column(Modifier.padding(7.dp)) {
                                    VideoThumb(job, Modifier.fillMaxWidth().aksaraBouncyClick { selectedId = job.id; dialog = "fullscreen" })
                                    AksaraText(job.width.toString() + "×" + job.height + " · " + formatClock(job.durationMs), size = 10f, color = AksaraColors.muted)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        AksaraButton(uiLabel("Open", "Buka"), { selectedId = job.id; page = VideoPage.CANVAS.name }, Modifier.weight(1f), height = 29.dp, size = 10f)
                                        AksaraButton(uiLabel("Delete", "Padam"), { selectedId = job.id; dialog = "delete" }, Modifier.weight(1f), height = 29.dp, size = 10f)
                                    }
                                }
                            }
                        }
                        if (group.size == 1) Spacer(Modifier.weight(1f))
                    }
                } else items(found, key = { it.id }) { job ->
                    AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 14.dp) {
                        Column(Modifier.padding(10.dp)) {
                            AksaraText(stateLabel(job) + " · " + java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(job.createdAt)), size = 10f, color = AksaraColors.foregroundInk)
                            AksaraText(job.prompt.take(140), size = 11f, line = 15f)
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                AksaraButton(uiLabel("Use prompt", "Guna prompt"), { prompt = job.prompt; mode = job.mode; reference = job.referencePath?.takeIf { File(it).isFile }; page = VideoPage.CANVAS.name }, Modifier.weight(1f), height = 32.dp, size = 10f)
                                if (job.state.active) AksaraButton(uiLabel("Cancel", "Batal"), { engine.cancel(job.id) }, Modifier.weight(1f), height = 32.dp, size = 10f)
                                if (job.state == VideoJobState.FAILED || job.state == VideoJobState.CANCELLED) AksaraButton(uiLabel("Retry", "Cuba semula"), { if (!engine.retry(job.id)) message = "Retry unavailable." }, Modifier.weight(1f), height = 32.dp, size = 10f, enabled = VideoProviderRegistry.get(job.providerId) != null)
                                if (!job.state.active) AksaraButton(uiLabel("Delete", "Padam"), { selectedId = job.id; dialog = "delete" }, Modifier.weight(1f), height = 32.dp, size = 10f)
                            }
                        }
                    }
                }
            }
        }
        else -> {
            StudioSectionHeader(uiLabel("Settings", "Tetapan"))
            AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 13.dp, border = Color.Transparent) {
                Column(Modifier.padding(10.dp)) {
                    AksaraText(uiLabel("Provider", "Penyedia"), size = 13f, weight = 650)
                    AksaraText(capabilities?.displayName ?: uiLabel("No compatible provider configured", "Tiada penyedia serasi dikonfigurasi"), size = 10f, color = AksaraColors.muted)
                }
            }
            Spacer(Modifier.height(6.dp))
            AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 13.dp, border = Color.Transparent) {
                Column(Modifier.padding(10.dp)) {
                    AksaraText(uiLabel("Output", "Output"), size = 13f, weight = 650)
                    AksaraText(uiLabel("Portrait 9:16 · up to 720×1280 HD. Duration follows the provider.", "Potret 9:16 · sehingga 720×1280 HD. Tempoh mengikut penyedia."), size = 10f, color = AksaraColors.muted)
                }
            }
            Spacer(Modifier.height(10.dp))
            AksaraButton(uiLabel("Clear finished history", "Kosongkan sejarah selesai"), { dialog = "clear" }, Modifier.fillMaxWidth(), height = 38.dp, enabled = jobs.any { !it.state.active })
        }
    }
    when (dialog) {
        "fullscreen" -> jobs.firstOrNull { it.id == selectedId }?.outputPath?.takeIf { File(it).isFile }?.let { VideoFullscreen(it) { dialog = null } } ?: run { dialog = null }
        "reference" -> referenceBitmap?.let { bmp -> my.aksara.nativeapp.feature.studio.StudioViewer(bmp, uiLabel("Reference image", "Imej rujukan")) { dialog = null } } ?: run { dialog = null }
        "delete" -> StudioConfirm(uiLabel("Delete this video? Saved copies in Movies are kept.", "Padam video ini? Salinan dalam Movies kekal."), { if (selectedId?.let(engine::delete) == false) message = "The video could not be deleted. Try again." else selectedId = null; dialog = null }, { dialog = null })
        "clear" -> StudioConfirm(uiLabel("Clear finished history? Saved copies in Movies are kept.", "Kosongkan sejarah selesai? Salinan dalam Movies kekal."), { if (jobs.filter { !it.state.active }.count { !engine.delete(it.id) } > 0) message = "Not everything could be deleted. Try again."; dialog = null }, { dialog = null })
        "templates" -> AksaraNativeGlassDialog(onDismissRequest = { dialog = null }) {
            AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 28.dp, role = LiquidGlassRole.Modal, border = Color.Transparent) {
                Column(Modifier.heightIn(max = 580.dp).verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    my.aksara.nativeapp.feature.chat.AksaraDialogHeader(uiLabel("Video Templates", "Templat Video"), { dialog = null })
                    VideoTemplates.all.forEach { t ->
                        AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick { prompt = t.prompt; mode = t.mode; dialog = null; page = VideoPage.CANVAS.name }, radius = 12.dp, blur = 4.dp) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AksaraIcon(t.artwork, Modifier.size(24.dp), AksaraUnifiedGlass.primary)
                                Column { AksaraText(t.title, size = 12f, weight = 650, color = AksaraColors.foregroundInk); AksaraText(t.prompt, size = 10.5f, line = 15f, color = AksaraColors.muted) }
                            }
                        }
                    }
                }
            }
        }
        "ideas" -> AksaraNativeGlassDialog(onDismissRequest = { dialog = null }) {
            var category by remember { mutableStateOf("All") }
            AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 28.dp, role = LiquidGlassRole.Modal, border = Color.Transparent) {
                Column(Modifier.heightIn(max = 580.dp).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    my.aksara.nativeapp.feature.chat.AksaraDialogHeader(uiLabel("Prompt Ideas", "Idea Prompt"), { dialog = null }, size = 17f)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        VideoPromptIdeas.categories.forEach { c -> AksaraButton(c, { category = c }, Modifier.weight(1f), height = 32.dp, size = 10f, contentColor = if (category == c) AksaraColors.foregroundInk else AksaraColors.text) }
                    }
                    VideoPromptIdeas.all.filter { category == "All" || it.category == category }.forEach { idea ->
                        AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick { prompt = idea.prompt; dialog = null; page = VideoPage.CANVAS.name }, radius = 12.dp, blur = 4.dp) {
                            Column(Modifier.padding(10.dp)) { AksaraText(idea.title, size = 12f, weight = 650, color = AksaraColors.foregroundInk); AksaraText(idea.prompt, size = 10.5f, line = 15f, color = AksaraColors.muted) }
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
}

