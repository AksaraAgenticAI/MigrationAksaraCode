package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.view.Surface
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ExperimentalSessionConfig
import androidx.camera.core.DynamicRange
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.CameraEffect
import androidx.camera.media3.effect.Media3Effect
import androidx.media3.common.Effect
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.R
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.platform.NativeLocalOcr
import dev.chrisbanes.haze.HazeState
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import androidx.compose.ui.graphics.asImageBitmap

internal enum class CameraUltimateMode(val label: String, val extension: Int? = null) {
    PHOTO("Photo"), VIDEO("Video"), HIGH_SPEED("High Speed"), SLOW_MOTION("Slow Motion"), PORTRAIT("Portrait", ExtensionMode.BOKEH),
    NIGHT("Night", ExtensionMode.NIGHT), HDR("HDR", ExtensionMode.HDR),
    PRO("Pro"), RAW("RAW"), RAW_BURST("RAW Burst"), ULTRA_HDR("Ultra HDR"), FUSION("Fusion"), HDR_BRACKET("HDR Bracket"), ASTRO("Astro"), FOCUS_STACK("Focus Stack"), VISION("Vision"), TEXT("Text"), SCAN("Scan"), SEARCH("Search");

    val isVideo: Boolean get() = this == VIDEO || this == HIGH_SPEED || this == SLOW_MOTION
    val isHighSpeed: Boolean get() = this == HIGH_SPEED || this == SLOW_MOTION

    fun prompt(): String = when (this) {
        VISION -> "Terangkan kandungan imej ini. Bezakan pemerhatian daripada andaian."
        TEXT -> "Ekstrak teks yang kelihatan daripada imej ini. Kekalkan susunan dan nyatakan bahagian yang tidak jelas."
        SCAN -> "Analisis dokumen ini. Susun teks dan maklumat mengikut struktur asal."
        SEARCH -> "CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama imej ini tanpa butiran identiti individu."
        else -> ""
    }
}

private suspend fun <T> ListenableFuture<T>.awaitCamera(context: Context): T =
    suspendCancellableCoroutine { continuation ->
        addListener({
            try { if (continuation.isActive) continuation.resume(get()) }
            catch (error: Exception) { if (continuation.isActive) continuation.resumeWithException(error) }
        }, ContextCompat.getMainExecutor(context))
    }

/** A single foreground-owned camera session. Video and photo use cases are mutually exclusive. */
@OptIn(ExperimentalSessionConfig::class, ExperimentalHighSpeedVideo::class)
@Composable
internal fun CameraVisionDialog(onClose: () -> Unit, onCaptured: (List<Uri>, String) -> Boolean, availableAttachmentSlots: Int = 4, initialMode:CameraUltimateMode=CameraUltimateMode.PHOTO) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val hapticView=LocalView.current
    val executor = remember(context) { ContextCompat.getMainExecutor(context) }
    var permitted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var mic by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var front by remember { mutableStateOf(false) }
    var canSwitch by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var diagnostic by remember { mutableStateOf(CameraVisionDiagnostics.read(context)) }
    var view by remember { mutableStateOf<PreviewView?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    var video by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var session by remember { mutableStateOf<Any?>(null) }
    var streaming by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var focusResult by remember { mutableStateOf<Boolean?>(null) }
    var focusSequence by remember { mutableIntStateOf(0) }
    var focusLocked by remember{mutableStateOf(false)}
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(focusSequence) {
        if (focusPoint != null && !focusLocked) { delay(1800); focusPoint = null }
    }
    LaunchedEffect(camera, mode, front) {
        focusJob?.cancel(); focusPoint = null; focusResult = null;focusLocked=false
    }
    var busy by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf<Recording?>(null) }
    var stopping by remember { mutableStateOf(false) }
    var seconds by remember { mutableLongStateOf(0L) }
    var paused by remember { mutableStateOf(false) }
    var grid by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var cameraControls by remember(mode) { mutableStateOf("") }
    var moreModes by remember { mutableStateOf(false) }
    var lastSavedMedia by remember { mutableStateOf<Uri?>(null) }
    val galleryThumbnail by produceState<ImageBitmap?>(null,lastSavedMedia) {
        value = withContext(Dispatchers.IO) {
            val uri=lastSavedMedia
            if(uri==null || android.os.Build.VERSION.SDK_INT<29) null else
                runCatching { context.contentResolver.loadThumbnail(uri,android.util.Size(96,96),null).asImageBitmap() }.getOrNull()
        }
    }
    var filtersOpen by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(CameraLiveFilter.ORIGINAL) }
    var filterJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var liveVideoEnabled by remember { mutableStateOf(false) }
    var liveVideoFilter by remember { mutableStateOf(CameraLiveFilter.ORIGINAL) }
    var liveCinematic by remember { mutableStateOf(false) }
    val focusDemand=remember{java.util.concurrent.atomic.AtomicBoolean(false)}
    SideEffect{focusDemand.set(liveCinematic)}
    var cinematicFailed by remember { mutableStateOf(false) }
    var directorEnabled by remember { mutableStateOf(false) }
    var smartSelfie by remember { mutableStateOf(false) }
    var directorSample by remember { mutableIntStateOf(0) }
    var stableSelfieSamples by remember { mutableIntStateOf(0) }
    var directorAvailable by remember { mutableStateOf(false) }
    var directorFace by remember { mutableStateOf<CameraFaceRegion?>(null) }
    var liveBeautySmooth by remember { mutableFloatStateOf(0f) }
    var liveBeautyLight by remember { mutableFloatStateOf(0f) }
    var selfieBeauty by remember { mutableFloatStateOf(0f) }
    val beautyFace=remember{java.util.concurrent.atomic.AtomicReference<CameraFaceRegion?>(null)}
    val faceDemand=remember{java.util.concurrent.atomic.AtomicBoolean(false)}
    val smoothDemand=remember{java.util.concurrent.atomic.AtomicReference(0f)}
    val lightDemand=remember{java.util.concurrent.atomic.AtomicReference(0f)}
    val beautyEffect=remember{CameraLiveBeauty.effect(
        {beautyFace.get()?.takeIf{android.os.SystemClock.elapsedRealtime()*1000L-it.timeUs in 0L..2_500_000L}},
        {smoothDemand.get()},{lightDemand.get()})}
    val beautyRequested=liveBeautySmooth>0f||liveBeautyLight>0f
    SideEffect{
        smoothDemand.set(liveBeautySmooth);lightDemand.set(liveBeautyLight)
        faceDemand.set(directorEnabled||beautyRequested)
    }
    var videoEffect by remember { mutableStateOf<Media3Effect?>(null) }
    var trackingAvailable by remember { mutableStateOf(false) }
    var trackingSubject by remember { mutableStateOf(false) }
    var liveDepthMode by remember { mutableStateOf<CameraVideoFocusMode?>(null) }
    var liveDepthFrames by remember { mutableStateOf<kotlinx.coroutines.channels.Channel<android.graphics.Bitmap>?>(null) }
    var liveDepthStatus by remember { mutableStateOf("Off") }
    val depthDemand=remember{java.util.concurrent.atomic.AtomicBoolean(false)}
    val liveDepthKey=remember{java.util.concurrent.atomic.AtomicReference<CameraDepthKey?>(null)}
    val depthSnapshot:()->CameraDepthKey?=remember{{liveDepthKey.get()?.takeIf{android.os.SystemClock.elapsedRealtime()*1000L-it.timeUs in 0L..6_000_000L}}}
    val depthFocusEffect=remember{CameraDenseDepthVideo.liveEffect(false,depthSnapshot)}
    val depthMapEffect=remember{CameraDenseDepthVideo.liveEffect(true,depthSnapshot)}
    LaunchedEffect(liveDepthFrames,liveDepthMode!=null,trackingAvailable){
        val frames=liveDepthFrames
        if(frames==null||liveDepthMode==null||!trackingAvailable){liveDepthStatus="Off";return@LaunchedEffect}
        depthDemand.set(true);liveDepthStatus="Preparing"
        try{
            CameraDenseDepthVideo.live(context,frames){key->
                liveDepthKey.set(key)
                executor.execute{if(depthDemand.get())liveDepthStatus="Ready"}
            }
        }catch(cancelled:CancellationException){throw cancelled}
        catch(failure:Exception){liveDepthStatus="Unavailable";CameraVisionDiagnostics.recordHandled(context,"Live depth",failure)}
        catch(failure:LinkageError){liveDepthStatus="Unavailable";CameraVisionDiagnostics.recordHandled(context,"Live depth",failure)}
        finally{
            depthDemand.set(false);liveDepthKey.set(null)
            while(true){val frame=frames.tryReceive().getOrNull()?:break;frame.recycle()}
        }
    }
    val liveFocusKey=remember{java.util.concurrent.atomic.AtomicReference<CameraFocusKey?>(null)}
    val liveFocusEffect=remember{CameraCinematicVideo.liveFocus{
        liveFocusKey.get()?.takeIf{android.os.SystemClock.elapsedRealtime()*1000L-it.timeUs in 0L..3_000_000L}
    }}
    LaunchedEffect(videoEffect,liveVideoFilter,liveCinematic,trackingAvailable,liveDepthMode,beautyRequested,cinematicFailed){
        val effect=videoEffect ?: return@LaunchedEffect
        val effects=mutableListOf<Effect>()
        if(beautyRequested&&trackingAvailable)effects.add(beautyEffect)
        if(liveVideoFilter!=CameraLiveFilter.ORIGINAL)effects.add(liveVideoFilter.videoEffect())
        if(trackingAvailable)when(liveDepthMode){
            CameraVideoFocusMode.DEPTH_FOCUS->effects.add(depthFocusEffect)
            CameraVideoFocusMode.DEPTH_MAP->effects.add(depthMapEffect)
            else->if(liveCinematic&&!cinematicFailed)effects.add(liveFocusEffect) else Unit
        }
        // Media3 receives a valid pass-through chain even before a filter is selected.
        if(effects.isEmpty()) effects.add(CameraLiveFilter.ORIGINAL.videoEffect())
        try{effect.setEffects(effects)}catch(failure:Exception){
            CameraVisionDiagnostics.recordHandled(context,"Live effect selection",failure)
            if(recording!=null){stopping=true;recording?.stop()}else liveVideoEnabled=false
        }
    }
    val supportsFilters = android.os.Build.VERSION.SDK_INT >= 31
    val filterMode = mode in setOf(CameraUltimateMode.PHOTO, CameraUltimateMode.PORTRAIT, CameraUltimateMode.NIGHT, CameraUltimateMode.HDR)
    LaunchedEffect(view, filter, filterMode) {
        view?.let { (if(filterMode) filter else CameraLiveFilter.ORIGINAL).applyPreview(it) }
    }
    var timer by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableIntStateOf(0) }
    var liveQuality by remember { mutableStateOf<CameraLiveQuality?>(null) }
    var liveObjectEnabled by remember { mutableStateOf(false) }
    var liveObjectLabels by remember { mutableStateOf<List<String>>(emptyList()) }
    var liveObjectUnavailable by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf(Quality.FHD) }
    var availableQualities by remember { mutableStateOf<List<Quality>>(emptyList()) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var torch by remember { mutableStateOf(false) }
    var exposure by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<Uri?>(null) }
    var selectedVideo by remember { mutableStateOf(false) }
    var selectedOwnedFile by remember { mutableStateOf<File?>(null) }
    var originalUri by remember { mutableStateOf<Uri?>(null) }
    var originalOwnedFile by remember { mutableStateOf<File?>(null) }
    var processedFile by remember { mutableStateOf<File?>(null) }
    var studioTab by remember(originalUri) { mutableStateOf(if(mode in setOf(CameraUltimateMode.TEXT,CameraUltimateMode.SCAN,CameraUltimateMode.VISION,CameraUltimateMode.SEARCH))CameraStudioTab.ANALYZE else CameraStudioTab.ENHANCE) }
    var adjust by remember(originalUri) { mutableStateOf(CameraPhotoAdjustments()) }
    var beautySmooth by remember(originalUri) { mutableFloatStateOf(0f) }
    var beautyLight by remember(originalUri) { mutableFloatStateOf(0f) }
    var editRotation by remember(originalUri) { mutableIntStateOf(0) }
    var editMirror by remember(originalUri) { mutableStateOf(false) }
    var editRatio by remember(originalUri) { mutableStateOf<Float?>(null) }
    var processing by remember { mutableStateOf(false) }
    var videoEditJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var fusionFrames by remember { mutableIntStateOf(0) }
    var rawBurstFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var rawSavedFiles by remember { mutableStateOf<Set<File>>(emptySet()) }
    var rawEv by remember { mutableFloatStateOf(0f) }
    var rawCameraWb by remember { mutableStateOf(true) }
    var bracketAvailable by remember { mutableStateOf(false) }
    var astroAvailable by remember { mutableStateOf(false) }
    var focusStackAvailable by remember { mutableStateOf(false) }
    var fusionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var comparing by remember { mutableStateOf(false) }
    var comparisonUri by remember { mutableStateOf<Uri?>(null) }
    var benchmarkReport by remember { mutableStateOf<String?>(null) }
    var referencePanel by remember { mutableStateOf(false) }
    var visualReferences by remember { mutableStateOf<List<File>>(emptyList()) }
    var referenceBusy by remember { mutableStateOf(false) }
    var referenceMessage by remember { mutableStateOf<String?>(null) }
    var objects by remember { mutableStateOf<List<CameraObjectRegion>?>(null) }
    var inspector by remember { mutableStateOf<CameraImageMetrics?>(null) }
    var barcode by remember { mutableStateOf<CameraBarcode?>(null) }
    var barcodeChecked by remember { mutableStateOf(false) }
    var inspecting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var extensionAvailable by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var outputFormats by remember { mutableStateOf(setOf(ImageCapture.OUTPUT_FORMAT_JPEG)) }
    var sensorProfile by remember { mutableStateOf<CameraSensorProfile?>(null) }
    var manualExposure by remember { mutableStateOf(false) }
    var iso by remember { mutableIntStateOf(100) }
    var shutterNs by remember { mutableLongStateOf(10_000_000L) }
    var manualUpdating by remember { mutableStateOf(false) }
    var manualFocus by remember { mutableStateOf(false) }
    var focusDistance by remember { mutableFloatStateOf(0f) }
    var whiteBalance by remember { mutableStateOf<Int?>(null) }
    var stabilization by remember { mutableStateOf(true) }
    var stabilizationAvailable by remember { mutableStateOf(false) }
    var highSpeedAvailable by remember { mutableStateOf(false) }
    var highSpeedSession by remember { mutableStateOf<HighSpeedVideoSessionConfig?>(null) }
    var requestedFps by remember { mutableIntStateOf(120) }
    var supportedFps by remember { mutableStateOf<List<Int>>(emptyList()) }
    var actualFps by remember { mutableIntStateOf(0) }
    var opened by remember { mutableStateOf(true) }

    fun fail(stage: String, failure: Throwable) {
        CameraVisionDiagnostics.recordHandled(context, stage, failure)
        diagnostic = CameraVisionDiagnostics.read(context)
        error = failure.message ?: "Kamera tidak tersedia."
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitted = it }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            rawBurstFiles.forEach { it.delete() }; rawBurstFiles = emptyList(); rawSavedFiles = emptySet()
            selectedOwnedFile?.delete()
            originalOwnedFile?.delete()
            processedFile?.delete()
            selectedOwnedFile = null
            originalOwnedFile = null
            processedFile = null
            originalUri = uri
            comparing = false
            inspector = null
            selectedVideo = context.contentResolver.getType(uri)?.startsWith("video/") == true
            selected = uri
            saved = false
            error = null
        }
    }
    val comparePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && uri != selected) comparisonUri = uri
    }
    val comparisonBitmap by produceState<ImageBitmap?>(null, comparisonUri) {
        value = null
        comparisonUri?.let { uri ->
            try { value = CameraImagePipeline.preview(context,uri).asImageBitmap() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { value = null }
        }
    }
    fun pick() = picker.launch(PickVisualMediaRequest(if (mode.isVideo) ActivityResultContracts.PickVisualMedia.VideoOnly else ActivityResultContracts.PickVisualMedia.ImageOnly))
    fun close() {
        opened = false
        recording?.stop()
        if (!saving && !processing) {
            rawBurstFiles.forEach { it.delete() }
            rawBurstFiles = emptyList()
            rawSavedFiles = emptySet()
            selectedOwnedFile?.delete()
            originalOwnedFile?.delete()
            processedFile?.delete()
        }
        onClose()
    }
    fun publish(file: File, isVideo: Boolean) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.autonomous.files", file)
        selectedOwnedFile = file
        originalOwnedFile = file
        originalUri = uri
        processedFile = null
        comparing = false
        inspector = null
        selectedVideo = isVideo
        selected = uri
        saved = false
        error = null
    }
    fun studioEdit(source:Uri, action:suspend (File)->Unit) {
        if(processing || saving || !opened)return
        processing=true
        filterJob=scope.launch {
            val output=File(File(context.cacheDir,"camera-vision").apply{mkdirs()},"studio-${UUID.randomUUID()}.jpg")
            try{
                action(output)
                coroutineContext.ensureActive()
                if(!opened || selected!=source){output.delete();return@launch}
                val result=FileProvider.getUriForFile(context,"${context.packageName}.autonomous.files",output)
                processedFile?.delete()
                processedFile=output;selectedOwnedFile=output;selected=result
                comparing=false;inspector=null;saved=false;error=null
            }catch(cancelled:CancellationException){output.delete();throw cancelled}
            catch(failure:Exception){output.delete();fail("Photo Studio",failure)}
            catch(failure:LinkageError){output.delete();fail("Photo Studio runtime",failure)}
            finally{processing=false}
        }
    }
    DisposableEffect(Unit) {
        CameraVisionDiagnostics.beginSession()
        onDispose {
            opened = false
            videoEditJob?.cancel()
            filterJob?.cancel()
            focusJob?.cancel()
            fusionJob?.cancel()
            recording?.stop()
            if (!saving && !processing && !referenceBusy) {
                (rawBurstFiles + listOfNotNull(selectedOwnedFile,originalOwnedFile,processedFile)).distinct().forEach { it.delete() }
            }
            CameraVisionDiagnostics.endSession()
        }
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { CameraQualityBenchmark.pruneOldCache(context) }
        if (!permitted) permission.launch(Manifest.permission.CAMERA)
    }
    LaunchedEffect(selected) { barcode = null; barcodeChecked = false }
    var ocrResult by remember(selected) { mutableStateOf<String?>(null) }
    var ocrLoading by remember(selected) { mutableStateOf(false) }
    val selectedRaw = selectedOwnedFile?.extension == "dng"
    val displayUri = if (comparing) originalUri ?: selected else selected
    val bitmap by produceState<ImageBitmap?>(null, displayUri, selectedVideo, selectedRaw) {
        value = null
        if (!selectedVideo && !selectedRaw) value = displayUri?.let { uri ->
            try { CameraImagePipeline.preview(context, uri).asImageBitmap() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }
    }
    fun deliver(uri: Uri, prompt: String) {
        if (availableAttachmentSlots < 1) { error = "Maksimum 4 lampiran bagi satu mesej."; return }
        if (!onCaptured(listOf(uri), prompt)) { error = "Lampiran belum diterima."; return }
        // Transfer the selected cache file only after the chat accepts the handoff.
        rawBurstFiles.filter { it != selectedOwnedFile }.forEach { it.delete() }
        rawBurstFiles = emptyList(); rawSavedFiles = emptySet()
        if (originalUri != uri) originalOwnedFile?.delete()
        if (selected != uri) processedFile?.delete()
        selectedOwnedFile = null
        originalOwnedFile = null
        processedFile = null
    }

    fun deliverComparison(first: Uri, second: Uri) {
        if (first == second) return
        if (availableAttachmentSlots < 2) { error = "Dua slot lampiran diperlukan."; return }
        if (!onCaptured(listOf(first,second), "Bandingkan dua imej ini. Jelaskan persamaan, perbezaan dan bukti visual. Jangan reka identiti atau maklumat yang tidak dapat dilihat.")) {
            error = "Lampiran belum diterima."; return
        }
        rawBurstFiles.filter { it != selectedOwnedFile && it != originalOwnedFile }.forEach { it.delete() }
        rawBurstFiles = emptyList(); rawSavedFiles = emptySet()
        if (originalUri != first && originalUri != second) originalOwnedFile?.delete()
        if (selected != first && selected != second) processedFile?.delete()
        selectedOwnedFile = null
        originalOwnedFile = null
        processedFile = null
    }
    LaunchedEffect(selected) { comparisonUri = null; referenceMessage = null; objects = null; benchmarkReport = null }
    LaunchedEffect(comparisonUri) { benchmarkReport = null }
    LaunchedEffect(referencePanel) {
        if (referencePanel) try { visualReferences = withContext(Dispatchers.IO) { CameraVisualReferences.list(context) } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: Exception) { fail("Visual reference list",failure) }
    }

    // Only bind use cases owned by this screen; never unbind other camera clients.
    LaunchedEffect(permitted, selected, view, owner, retry, front, mode, quality, stabilization, requestedFps, liveObjectEnabled,liveVideoEnabled,directorEnabled) {
        val previewView = view
        if (!permitted || selected != null || previewView == null) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val token = Any()
            session = token
            streaming = false
            busy = false
            stopping = false
            paused = false
            countdown = 0
            liveQuality = null
            liveObjectLabels = emptyList()
            liveObjectUnavailable = false
            torch = false
            exposure = 0
            manualExposure = false
            manualFocus = false
            focusDistance = 0f
            whiteBalance = null
            stabilizationAvailable = false
            supportedFps = emptyList()
            actualFps = 0
            manualUpdating = false
            sensorProfile = null
            bracketAvailable = false
            astroAvailable = false
            focusStackAvailable = false
            error = null
            var provider: ProcessCameraProvider? = null
            val owned = mutableListOf<UseCase>()
            var ownedHighSpeed: HighSpeedVideoSessionConfig? = null
            var analysis: ImageAnalysis? = null
            var analysisExecutor: java.util.concurrent.ExecutorService? = null
            var liveMeter: CameraLiveMeter? = null
            var ownedEffect: Media3Effect? = null
            var ownedDepthFrames:kotlinx.coroutines.channels.Channel<android.graphics.Bitmap>?=null
            cinematicFailed=false
            val liveRequested=mode==CameraUltimateMode.VIDEO && liveVideoEnabled
            val directorRequested=directorEnabled&&!mode.isHighSpeed&&mode.extension==null
            var state: androidx.lifecycle.LiveData<CameraState>? = null
            val streamObserver = Observer<PreviewView.StreamState> {
                if (session === token) streaming = it == PreviewView.StreamState.STREAMING
            }
            val stateObserver = Observer<CameraState> {
                if (session === token && it.error != null) {
                    streaming = false
                    fail("CameraX state", IllegalStateException("CameraX ${it.error?.code}"))
                    if (liveRequested && recording == null) liveVideoEnabled = false
                }
            }
            try {
                val p = ProcessCameraProvider.getInstance(context).awaitCamera(context)
                provider = p
                val back = p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                val hasFront = p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                canSwitch = back && hasFront
                val base = when {
                    front && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                    back -> CameraSelector.DEFAULT_BACK_CAMERA
                    hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> kotlin.error("Tiada kamera pada peranti.")
                }
                // OEM computational modes are advertised only when verified for this lens.
                val extensions = try { ExtensionsManager.getInstanceAsync(context, p).awaitCamera(context) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { null }
                extensionAvailable = listOf(ExtensionMode.BOKEH, ExtensionMode.NIGHT, ExtensionMode.HDR)
                    .filter { extensions != null && runCatching { extensions.isExtensionAvailable(base, it) }.getOrDefault(false) }.toSet()
                val baseInfo = base.filter(p.availableCameraInfos).firstOrNull()
                val highSpeedCaps = baseInfo?.let { Recorder.getHighSpeedVideoCapabilities(it) }
                highSpeedAvailable = highSpeedCaps != null
                if (mode.isHighSpeed && highSpeedCaps == null) { mode = CameraUltimateMode.VIDEO; return@repeatOnLifecycle }
                bracketAvailable = baseInfo?.exposureState?.let { e -> CameraBracketMath.indices(e.exposureCompensationRange.lower, e.exposureCompensationRange.upper, e.exposureCompensationStep.toDouble()) != null } == true
                if (mode == CameraUltimateMode.HDR_BRACKET && !bracketAvailable) { mode = CameraUltimateMode.PHOTO; return@repeatOnLifecycle }
                val physical = baseInfo?.let { runCatching { CameraSensorControl.profile(it) }.getOrNull() }
                astroAvailable = physical?.let { it.manual && it.shutterMax >= 250_000_000L } == true
                focusStackAvailable = physical?.let { it.focusMax > 0f } == true
                if ((mode == CameraUltimateMode.ASTRO && !astroAvailable) ||
                    (mode == CameraUltimateMode.FOCUS_STACK && !focusStackAvailable)) {
                    mode = CameraUltimateMode.PHOTO
                    return@repeatOnLifecycle
                }
                outputFormats = baseInfo?.let { ImageCapture.getImageCaptureCapabilities(it).supportedOutputFormats }
                    ?: setOf(ImageCapture.OUTPUT_FORMAT_JPEG)
                if ((mode == CameraUltimateMode.RAW && ImageCapture.OUTPUT_FORMAT_RAW !in outputFormats) ||
                    (mode == CameraUltimateMode.RAW_BURST && ImageCapture.OUTPUT_FORMAT_RAW_JPEG !in outputFormats) ||
                    (mode == CameraUltimateMode.ULTRA_HDR && ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR !in outputFormats)) {
                    mode = CameraUltimateMode.PHOTO
                    return@repeatOnLifecycle
                }
                val requested = mode.extension
                if (requested != null && requested !in extensionAvailable) {
                    mode = CameraUltimateMode.PHOTO
                    return@repeatOnLifecycle
                }
                val selector = if (requested != null && extensions != null)
                    extensions.getExtensionEnabledCameraSelector(base, requested) else base
                val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                owned.add(preview)
                if (mode.isVideo) {
                    val info = base.filter(p.availableCameraInfos).firstOrNull()
                    val supported = if (mode.isHighSpeed) highSpeedCaps?.getSupportedQualities(DynamicRange.SDR).orEmpty()
                        else info?.let { QualitySelector.getSupportedQualities(it) }.orEmpty()
                    availableQualities = listOf(Quality.UHD, Quality.FHD, Quality.HD, Quality.SD).filter { it in supported }
                    val chosen = if (quality in availableQualities) quality else availableQualities.firstOrNull() ?: Quality.FHD
                    val recorder = Recorder.Builder().setQualitySelector(QualitySelector.fromOrderedList(
                        listOf(chosen), FallbackStrategy.lowerQualityOrHigherThan(chosen))).build()
                    stabilizationAvailable = !mode.isHighSpeed && info?.let { Recorder.getVideoCapabilities(it).isStabilizationSupported } == true &&
                        chosen != Quality.UHD
                    val vc = VideoCapture.Builder(recorder).setTargetRotation(rotation)
                        .setVideoStabilizationEnabled(stabilization && stabilizationAvailable).build()
                    owned.add(vc)
                    video = vc
                    if (mode.isHighSpeed) {
                        val config = HighSpeedVideoSessionConfig.Builder(vc).setPreview(preview)
                            .setSlowMotionEnabled(mode == CameraUltimateMode.SLOW_MOTION)
                        val ranges = requireNotNull(info).getSupportedFrameRateRanges(config.build())
                            .filter { it.lower == it.upper && it.upper >= 120 }.sortedBy { it.upper }
                        if (ranges.isEmpty()) { mode = CameraUltimateMode.VIDEO; return@repeatOnLifecycle }
                        supportedFps = ranges.map { it.upper }.distinct()
                        val fps = ranges.firstOrNull { it.upper == requestedFps } ?: ranges.first()
                        actualFps = fps.upper
                        ownedHighSpeed = config.setFrameRateRange(fps).build()
                    }
                } else {
                    val photoBuilder = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .setTargetRotation(rotation)
                    if (mode == CameraUltimateMode.RAW) photoBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW)
                    if (mode == CameraUltimateMode.RAW_BURST) photoBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_RAW_JPEG)
                    if (mode == CameraUltimateMode.ULTRA_HDR) photoBuilder.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)
                    val photo = photoBuilder.build()
                    owned.add(photo)
                    capture = photo
                }
                if(liveRequested){
                    ownedDepthFrames=kotlinx.coroutines.channels.Channel(kotlinx.coroutines.channels.Channel.CONFLATED,onUndeliveredElement={it.recycle()})
                    ownedEffect=Media3Effect(context,CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,executor){failure->
                        if(session===token){
                            fail("Live video effect",failure)
                            trackingAvailable=false;trackingSubject=false;liveFocusKey.set(null)
                            if(recording!=null){stopping=true;recording?.stop()}else liveVideoEnabled=false
                        }
                    }
                    // Configure a neutral RGB matrix before CameraX requests the processor surfaces.
                    ownedEffect?.setEffects(listOf(liveVideoFilter.videoEffect()))
                }
                if (liveRequested || directorRequested || mode in setOf(CameraUltimateMode.VISION, CameraUltimateMode.TEXT, CameraUltimateMode.SCAN)) {
                    val worker = Executors.newSingleThreadExecutor()
                    analysisExecutor = worker
                    val enabledObjects = mode == CameraUltimateMode.VISION && liveObjectEnabled
                    val meter = CameraLiveMeter(context,
                        onSample = { sample -> executor.execute { if (session === token) {liveQuality = sample;directorSample++} } },
                        onObjects = if (enabledObjects) { labels: List<String> ->
                            executor.execute { if (session === token) liveObjectLabels = labels }
                        } else null,
                        onVisionError = if (enabledObjects || liveRequested) { failure: Throwable ->
                            CameraVisionDiagnostics.recordHandled(context,"Live objects",failure)
                            executor.execute { if (session === token) { liveObjectUnavailable = true; liveObjectLabels = emptyList();cinematicFailed=true;trackingSubject=false;liveFocusKey.set(null) } }
                        } else null,
                        onFocus=if(liveRequested){key:CameraFocusKey?->
                            liveFocusKey.set(key)
                            executor.execute{if(session===token)trackingSubject=key!=null}
                        }else null,
                        focusActive={focusDemand.get()},onDepthError={failure->
                            CameraVisionDiagnostics.recordHandled(context,"Live depth frame",failure)
                            executor.execute{if(session===token){liveDepthStatus="Unavailable";liveDepthKey.set(null)}}
                        },
                        depthActive={depthDemand.get()},onDepthFrame=if(liveRequested){frame:android.graphics.Bitmap->
                            if(ownedDepthFrames?.trySend(frame)?.isSuccess!=true)frame.recycle()
                        }else null,
                         faceActive={faceDemand.get()},onFace=if(liveRequested||directorRequested){face:CameraFaceRegion?->
                             beautyFace.set(face)
                             executor.execute{if(session===token)directorFace=face}
                         }else null)
                    liveMeter = meter
                    val analyzer = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setTargetResolution(android.util.Size(640, 480)).build()
                    analysis = analyzer
                    analyzer.setAnalyzer(worker, meter)
                    owned.add(analyzer)
                }
                fun bindOwned():Camera {
                    val special=ownedHighSpeed
                    val effect=ownedEffect
                    return when{
                        special!=null->p.bindToLifecycle(owner,selector,special)
                        effect!=null->{val group=UseCaseGroup.Builder();owned.forEach{group.addUseCase(it)};group.addEffect(effect);p.bindToLifecycle(owner,selector,group.build())}
                        else->p.bindToLifecycle(owner,selector,*owned.toTypedArray())
                    }
                }
                val bound = try {
                    bindOwned()
                } catch (failure: Exception) {
                    // Some devices cannot bind preview, JPEG and analysis simultaneously.
                    val analyzer = analysis ?: throw failure
                    analyzer.clearAnalyzer()
                    p.unbind(*owned.toTypedArray())
                    owned.remove(analyzer)
                    liveMeter?.stop()
                    analysisExecutor?.execute { meterClose(liveMeter) }
                    analysisExecutor?.shutdown()
                    analysisExecutor = null
                    liveObjectUnavailable = liveObjectEnabled
                    analysis = null
                    bindOwned()
                }
                videoEffect=ownedEffect
                liveDepthFrames=ownedDepthFrames
                trackingAvailable=liveRequested&&analysis!=null
                directorAvailable=(directorRequested||liveRequested)&&analysis!=null
                cameraProvider = p
                highSpeedSession = ownedHighSpeed
                camera = bound
                if (mode == CameraUltimateMode.PRO || mode == CameraUltimateMode.RAW) {
                    sensorProfile = runCatching { CameraSensorControl.profile(bound.cameraInfo) }.getOrNull()
                    sensorProfile?.let { p ->
                        iso = 100.coerceIn(p.isoMin, p.isoMax)
                        shutterNs = 10_000_000L.coerceIn(p.shutterMin, p.shutterMax)
                    }
                }
                zoom = bound.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                state = bound.cameraInfo.cameraState
                state.observe(owner, stateObserver)
                previewView.previewStreamState.observe(owner, streamObserver)
                delay(8000)
                if (session === token && !streaming) {
                    if (error == null) fail("CameraX stream timeout", IllegalStateException("Pratonton belum aktif."))
                    if (liveRequested && recording == null) liveVideoEnabled = false
                }
                awaitCancellation()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                fail("CameraX session", failure)
                if (mode.isHighSpeed) mode=CameraUltimateMode.VIDEO
                if(liveRequested)liveVideoEnabled=false
            }
            finally {
                previewView.previewStreamState.removeObserver(streamObserver)
                state?.removeObserver(stateObserver)
                if (session === token) {
                    session = null
                    fusionJob?.cancel()
                    fusionFrames = 0
                    countdown = 0
                    liveQuality = null
                    directorAvailable=false;directorFace=null;beautyFace.set(null)
                    recording?.stop()
                    recording = null
                    stopping = false
                    cameraProvider = null
                    highSpeedSession = null
                    camera = null
                    capture = null
                    video = null
                    videoEffect=null;liveDepthFrames=null;trackingAvailable=false;trackingSubject=false;liveFocusKey.set(null);liveDepthKey.set(null);depthDemand.set(false)
                    streaming = false
                    busy = false
                }
                analysis?.clearAnalyzer()
                liveMeter?.stop()
                analysisExecutor?.execute { meterClose(liveMeter) }
                analysisExecutor?.shutdown()
                val special = ownedHighSpeed
                if (special != null) provider?.unbind(special)
                else if (owned.isNotEmpty()) provider?.unbind(*owned.toTypedArray())
                owned.filterIsInstance<Preview>().forEach { it.setSurfaceProvider(null) }
                ownedDepthFrames?.cancel()
                ownedEffect?.close()
            }
        }
    }

    fun configurePro(ae: Boolean, focus: Boolean, wb: Int?) {
        val active = camera ?: return
        val token = session ?: return
        if (manualUpdating || busy || !streaming) return
        manualUpdating = true
        scope.launch {
            try {
                CameraSensorControl.configure(active, iso.takeIf { ae }, shutterNs.takeIf { ae },
                    focusDistance.takeIf { focus }, wb).awaitCamera(context)
                if (session === token) {
                    manualExposure = ae
                    manualFocus = focus
                    whiteBalance = wb
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { if (session === token) fail("Manual sensor", failure) }
            finally { if (session === token) manualUpdating = false }
        }
    }
    fun setZoom(value: Float) {
        val c = camera ?: return
        val z = c.cameraInfo.zoomState.value ?: return
        val target = value.coerceIn(z.minZoomRatio, z.maxZoomRatio)
        zoom = target
        c.cameraControl.setZoomRatio(target)
    }
    fun shutter() {
        if (recording != null) {
            if (!stopping) { stopping = true; recording?.stop() }
            return
        }
        val token = session ?: return
        if (!streaming || busy || manualUpdating || !owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) ||
            view?.previewStreamState?.value != PreviewView.StreamState.STREAMING) return
        val boundUseCase = if (mode.isVideo) video else capture
        if (boundUseCase == null) return
        val special = highSpeedSession
        if (special != null) {
            if (cameraProvider?.isBound(special) != true) return
        } else if (cameraProvider?.isBound(boundUseCase) != true) return
        AksaraHaptics.play(hapticView,AksaraHapticEvent.TAP)
        val folder = File(context.cacheDir, "camera-vision").apply { mkdirs() }
        if (mode == CameraUltimateMode.RAW_BURST) {
            val photo = capture ?: return
            busy = true
            fusionFrames = 0
            fusionJob = scope.launch {
                val frames = mutableListOf<File>()
                var retain = false
                try {
                    require(folder.usableSpace >= 512L*1024*1024) { "Storan tidak mencukupi." }
                    val power = context.getSystemService(android.os.PowerManager::class.java)
                    photo.targetRotation = view?.display?.rotation ?: Surface.ROTATION_0
                    repeat(3) {
                        check(opened && session === token && streaming) { "Sesi kamera tamat." }
                        check(power.currentThermalStatus < android.os.PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
                        val id = UUID.randomUUID()
                        val raw = File(folder,"raw-$id.dng")
                        val jpeg = File(folder,"raw-$id.jpg")
                        frames.add(raw); frames.add(jpeg)
                        kotlinx.coroutines.withTimeout(30_000L) { photo.captureRawPair(raw,jpeg,executor) }
                        fusionFrames++
                    }
                    check(opened && session === token)
                    publish(frames.last(),false)
                    rawBurstFiles = frames.toList()
                    rawSavedFiles = emptySet()
                    retain = true
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { if (session === token && opened) fail("RAW burst",failure) }
                finally {
                    if (!retain) frames.forEach { it.delete() }
                    if (session === token) { fusionFrames = 0; busy = false }
                }
            }
            return
        }
        if (mode in setOf(CameraUltimateMode.FUSION, CameraUltimateMode.HDR_BRACKET, CameraUltimateMode.ASTRO, CameraUltimateMode.FOCUS_STACK)) {
            val photo = capture ?: return
            val bracket = mode == CameraUltimateMode.HDR_BRACKET
            val astro = mode == CameraUltimateMode.ASTRO
            val focusStack = mode == CameraUltimateMode.FOCUS_STACK
            val frameCount = if (astro) 5 else 3
            val boundCamera = camera ?: return
            val exposureState = boundCamera.cameraInfo.exposureState
            val indices = if (bracket) CameraBracketMath.indices(exposureState.exposureCompensationRange.lower,
                exposureState.exposureCompensationRange.upper, exposureState.exposureCompensationStep.toDouble()) ?: return else null
            busy = true
            fusionFrames = 0
            fusionJob = scope.launch {
                val frames = mutableListOf<File>()
                val fused = File(folder, "fusion-${UUID.randomUUID()}.jpg")
                var retained: File? = null
                var retainFusion = false
                try {
                    val power = context.getSystemService(android.os.PowerManager::class.java)
                    photo.targetRotation = view?.display?.rotation ?: Surface.ROTATION_0
                    val profile = if (astro || focusStack) CameraSensorControl.profile(boundCamera.cameraInfo) else null
                    if (astro && profile != null) {
                        val sensitivity = 800.coerceIn(profile.isoMin, profile.isoMax)
                        CameraSensorControl.configure(boundCamera, sensitivity, profile.shutterMax, 0f.takeIf { profile.focusMax > 0f }, null).awaitCamera(context)
                        delay(600)
                    }
                    repeat(frameCount) { index ->
                        check(opened && session === token && streaming) { "Sesi kamera tamat." }
                        check(power.currentThermalStatus < android.os.PowerManager.THERMAL_STATUS_SEVERE) { "Peranti terlalu panas." }
                        if (focusStack && profile != null) {
                            val distance = profile.focusMax * index / (frameCount - 1)
                            CameraSensorControl.configure(boundCamera, null, null, distance, null).awaitCamera(context)
                            delay(400)
                        }
                        if (indices != null) {
                            boundCamera.cameraControl.setExposureCompensationIndex(indices[index]).awaitCamera(context)
                            delay(350)
                        }
                        val frame = File(folder, "burst-${UUID.randomUUID()}.jpg")
                        frames.add(frame)
                        photo.captureFusionFrame(frame, executor)
                        fusionFrames = frames.size
                    }
                    val result = if (bracket) CameraExposureFusion.merge(context, frames, fused)
                        else CameraBurstFusion.merge(context, frames, fused, focusStack = focusStack)
                    check(opened && session === token) { "Sesi kamera tamat." }
                    // Publish the full-resolution reference first; retain it for comparison.
                    publish(result.reference, false)
                    retained = result.reference
                    if (result.accepted > 1) {
                        val output = FileProvider.getUriForFile(context, "${context.packageName}.autonomous.files", fused)
                        processedFile = fused
                        selectedOwnedFile = fused
                        selected = output
                        retainFusion = true
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { if (session === token && opened) fail("Computational fusion", failure) }
                finally {
                    if (session === token) {
                        if (bracket) boundCamera.cameraControl.setExposureCompensationIndex(0)
                        if (astro || focusStack) runCatching { CameraSensorControl.configure(boundCamera, null, null, null, null) }
                    }
                    frames.filter { it != retained }.forEach { it.delete() }
                    if (!retainFusion) fused.delete()
                    if (session === token) { fusionFrames = 0; busy = false }
                }
            }
            return
        }
        val isVideo = mode.isVideo
        val file = File(folder, "aksara-${UUID.randomUUID()}." + when { isVideo -> "mp4"; mode == CameraUltimateMode.RAW -> "dng"; else -> "jpg" })
        busy = true
        if (isVideo) {
            val vc = video
            if (vc == null) { busy = false; return }
            seconds = 0L
            try {
                vc.targetRotation = view?.display?.rotation ?: Surface.ROTATION_0
                // Leave space for finalization and the rest of the app, not a fixed recording-size quota.
                val recordingBudget=(folder.usableSpace-128L*1024*1024).coerceAtLeast(0L)
                require(recordingBudget>0){"Insufficient storage for recording"}
                var pending = vc.output.prepareRecording(context, FileOutputOptions.Builder(file)
                    .setFileSizeLimit(recordingBudget).build())
                if (!mode.isHighSpeed && mic && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    pending = pending.withAudioEnabled()
                recording = pending.start(executor) { event ->
                    if (event is VideoRecordEvent.Finalize) {
                        if (session !== token || !opened) { file.delete(); return@start }
                        recording = null
                        busy = false
                        stopping = false
                        paused = false
                        if ((!event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED) && file.length() > 0) {
                            runCatching {
                                publish(file,true)
                                if(event.error==VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED)error="Recording stopped at available storage limit; video saved"
                            }.onFailure { file.delete(); fail("Video URI", it) }
                        } else {
                            file.delete()
                            fail("CameraX video", IllegalStateException("Rakaman gagal (${event.error})."))
                        }
                    } else if (session === token) {
                        if (event is VideoRecordEvent.Pause) paused = true
                        if (event is VideoRecordEvent.Resume) paused = false
                        seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    }
                }
            } catch (failure: Exception) {
                file.delete(); busy = false; fail("CameraX video start", failure)
            }
        } else {
            val photo = capture
            if (photo == null) { busy = false; return }
            photo.targetRotation = view?.display?.rotation ?: Surface.ROTATION_0
            try {
                photo.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), executor,
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                            if (session !== token || !opened) { file.delete(); return }
                            busy = false
                            runCatching {
                                publish(file, false)
                                val chosenFilter = filter
                                val chosenBeauty=if(front&&filterMode)selfieBeauty else 0f
                                val source = originalUri
                                if (filterMode && (supportsFilters&&chosenFilter != CameraLiveFilter.ORIGINAL || chosenBeauty>0f) && source != null) {
                                    processing = true
                                    filterJob = scope.launch {
                                        val output = File(folder, "filter-${UUID.randomUUID()}.jpg")
                                        val intermediate=File(folder,"beauty-${UUID.randomUUID()}.jpg")
                                        try {
                                            val applyFilter=supportsFilters&&chosenFilter!=CameraLiveFilter.ORIGINAL
                                            if(chosenBeauty>0f){
                                                CameraPhotoStudio.beauty(context,source,if(applyFilter)intermediate else output,chosenBeauty,chosenBeauty*.3f)
                                                if(applyFilter)chosenFilter.save(context,FileProvider.getUriForFile(context,"${context.packageName}.autonomous.files",intermediate),output)
                                            }else chosenFilter.save(context, source, output)
                                            coroutineContext.ensureActive()
                                            if (!opened || originalUri != source) { output.delete(); return@launch }
                                            val resultUri = FileProvider.getUriForFile(context, "${context.packageName}.autonomous.files", output)
                                            processedFile = output
                                            selectedOwnedFile = output
                                            selected = resultUri
                                        } catch (cancelled: CancellationException) { output.delete(); throw cancelled }
                                        catch (failure: Exception) { output.delete(); fail("Photo processing", failure) }
                                        finally { intermediate.delete();processing = false }
                                    }
                                }
                            }.onFailure { file.delete(); fail("CameraX photo URI", it) }
                        }
                        override fun onError(exception: ImageCaptureException) {
                            file.delete()
                            if (session !== token || !opened) return
                            busy = false; fail("CameraX image capture", exception)
                        }
                    })
            } catch (failure: Exception) { file.delete(); busy = false; fail("CameraX image capture", failure) }
        }
    }

    var timerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun triggerShutter() {
        if (countdown > 0) { timerJob?.cancel(); countdown = 0; return }
        if(recording==null&&mode==CameraUltimateMode.VIDEO&&liveVideoEnabled&&liveDepthMode!=null&&depthSnapshot()==null){error="Depth is not ready";return}
        smartSelfie=false
        if (timer == 0 || mode.isVideo) { shutter(); return }
        val token = session ?: return
        countdown = timer
        timerJob?.cancel()
        timerJob = scope.launch {
            while (countdown > 0 && session === token) {
                delay(1000)
                if (countdown <= 0 || session !== token) return@launch
                countdown--
                if (countdown == 0) { shutter(); return@launch }
            }
        }
    }

    LaunchedEffect(front,mode,directorEnabled,session){
        stableSelfieSamples=0
        if(!front||mode!=CameraUltimateMode.PHOTO||!directorEnabled)smartSelfie=false
    }
    // Do not silently publish ordinary video if the explicitly selected depth effect loses its map.
    LaunchedEffect(recording,liveDepthMode){
        val activeRecording=recording ?: return@LaunchedEffect
        if(liveDepthMode==null)return@LaunchedEffect
        while(recording===activeRecording && !stopping && liveDepthMode!=null){
            delay(500)
            if(recording===activeRecording && liveDepthMode!=null && depthSnapshot()==null){
                liveDepthStatus="Unavailable"
                error="Live depth unavailable; recording stopped"
                stopping=true
                activeRecording.stop()
                break
            }
        }
    }
    LaunchedEffect(directorSample,smartSelfie){
        if(!smartSelfie||!front||mode!=CameraUltimateMode.PHOTO||!directorAvailable||!streaming||busy||countdown>0||selected!=null){stableSelfieSamples=0;return@LaunchedEffect}
        val sample=liveQuality?:return@LaunchedEffect
        val face=directorFace?.takeIf{android.os.SystemClock.elapsedRealtime()*1000L-it.timeUs in 0L..2_500_000L}
        if(CameraDirector.guidance(sample,face,true)=="Ready")stableSelfieSamples++ else stableSelfieSamples=0
        if(stableSelfieSamples>=3){smartSelfie=false;stableSelfieSamples=0;triggerShutter()}
    }
    fun focusAt(pos:Offset,lock:Boolean){
        val point=view?.meteringPointFactory?.createPoint(pos.x,pos.y)?:return
        val active=camera?:return
        focusJob?.cancel()
        focusLocked=lock;focusPoint=pos;focusResult=null;focusSequence++
        val sequence=focusSequence
        focusJob=scope.launch{
            try{
                if(!lock)active.cameraControl.cancelFocusAndMetering().awaitCamera(context)
                val builder=FocusMeteringAction.Builder(point)
                if(lock)builder.disableAutoCancel()
                val action=builder.build()
                if(!active.cameraInfo.isFocusMeteringSupported(action)){focusLocked=false;focusResult=false;return@launch}
                val result=active.cameraControl.startFocusAndMetering(action).awaitCamera(context)
                if(focusSequence==sequence)focusResult=result.isFocusSuccessful
            }catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){if(focusSequence==sequence){focusResult=false;focusLocked=false}}
        }
    }
    // Heavy capture, depth processing and high-speed video take priority over optional UI optics.
    val glassEnabled=opened && permitted && selected==null && streaming && !stopping && countdown==0 &&
        !mode.isHighSpeed && !liveVideoEnabled && (!busy || recording!=null) && android.os.Build.VERSION.SDK_INT>=31
    val cameraGlassFrame=rememberCameraGlassFrame(context,owner,view,session,glassEnabled,recording!=null)
    val cameraBackdrop=remember { HazeState() }
    val glassReady by remember(cameraGlassFrame) { derivedStateOf { cameraGlassFrame.value!=null } }
    val glassTint=CameraGlassBudget.tint()
    // Publish only the real operation, never preview frames, filenames or capture content.
    var unclear by remember(displayUri){mutableStateOf(false)}
    LaunchedEffect(inspector,displayUri){
        val measured=inspector
        unclear=measured!=null&&measured.detail==0&&measured.contrast==0&&measured.clippedPercent==100
        if(unclear){kotlinx.coroutines.delay(4000);unclear=false}
    }
    val cameraPhase=when {
        saving -> "saving"
        stopping -> "finalizing"
        recording!=null -> "recording"
        processing -> if(selectedVideo)"video" else "photo"
        referenceBusy -> "reference"
        ocrLoading -> "ocr"
        inspecting -> "inspecting"
        busy -> "capturing"
        permitted&&!streaming&&selected==null&&error==null -> "connecting"
        unclear -> "unclear"
        else -> "idle"
    }
    LaunchedEffect(cameraPhase){NativeRuntimeBus.publish("camera.operation",cameraPhase)}
    DisposableEffect(Unit){onDispose{NativeRuntimeBus.publish("camera.operation","idle")}}
    val canStopCamera=(!stopping&&recording!=null)||(processing&&(videoEditJob?.isActive==true||filterJob?.isActive==true))||(busy&&fusionJob?.isActive==true)
    RegisterWorkspaceCancellation("Camera",canStopCamera){
        when {
            recording!=null&&!stopping -> shutter()
            videoEditJob?.isActive==true -> videoEditJob?.cancel()
            filterJob?.isActive==true -> filterJob?.cancel()
            fusionJob?.isActive==true -> fusionJob?.cancel()
        }
    }
    Dialog(onDismissRequest = { if (!saving && !processing && !referenceBusy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            val controller = dialogWindow?.let { WindowCompat.getInsetsController(it, it.decorView) }
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        CompositionLocalProvider(LocalBackdrop provides cameraBackdrop,
            LocalCameraGlassReady provides (glassEnabled && glassReady),
            LocalCameraGlassTint provides glassTint,
            LocalWorkspaceOpticsReady provides (glassEnabled && glassReady && recording==null),
            LocalGlassOutlineAccent provides null) {
        BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
            val cameraViewportHeight=maxHeight
            if(glassEnabled) CameraLiveGlassSource(cameraGlassFrame,cameraBackdrop,Modifier.matchParentSize())
            if(selected==null) {
                Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                    if (permitted) {
                        AndroidView(factory = { ctx -> PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            view = this
                        } }, modifier = Modifier.fillMaxSize(), update = { if (view !== it) view = it },
                            onRelease = { if (view === it) view = null })
                        Box(Modifier.fillMaxSize()
                            .pointerInput(camera, view) {
                                detectTapGestures(onTap={focusAt(it,false)},onLongPress={focusAt(it,true)})
                            }.pointerInput(camera) {
                                detectTransformGestures { _, _, factor, _ -> setZoom(zoom * factor) }
                            })
                        focusPoint?.let { point ->
                             Canvas(Modifier.fillMaxSize()) {
                                 val radius = 28.dp.toPx()
                                 val tint = if (focusResult == false) Color.LightGray else Color.White
                                 drawRect(tint, topLeft = Offset(point.x - radius, point.y - radius), size = Size(radius * 2, radius * 2), style = Stroke(1.5.dp.toPx()))
                                 if (focusResult == true) drawCircle(tint, radius = 2.dp.toPx(), center = point)
                             }
                         }
                         if (grid) Canvas(Modifier.fillMaxSize()) {
                            val line = Color.White.copy(alpha = 0.35f)
                            for (i in 1..2) {
                                val x = size.width * i / 3
                                val y = size.height * i / 3
                                drawLine(line, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height))
                                drawLine(line, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y))
                            }
                        }
                        if (streaming && mode == CameraUltimateMode.VISION && liveObjectEnabled) {
                            val labels = liveObjectLabels.joinToString("   ")
                            Text(if (liveObjectUnavailable) "Objects unavailable" else labels.ifBlank { "Objects" }, color = Color.White,
                                modifier = Modifier.align(Alignment.TopCenter).padding(top=70.dp).background(Color.Black.copy(alpha = 0.65f),CircleShape).padding(8.dp))
                        }
                        if(focusLocked)Text(uiLabel("Focus lock","Kunci fokus"),color=Color.White,modifier=Modifier.align(Alignment.TopCenter).padding(top=108.dp).background(Color.Black.copy(alpha=.6f),CircleShape).padding(8.dp))
                         if (streaming) liveQuality?.let { sample ->
                            Text(if(smartSelfie)"Auto Selfie: "+CameraDirector.guidance(sample,directorFace,true) else if(directorEnabled)CameraDirector.guidance(sample,directorFace,front) else "Light ${sample.light}%   Detail ${sample.detail}%",
                                color = Color.White, fontSize = 12.sp,
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom=180.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape).padding(8.dp))
                        }
                        if (countdown > 0) Text(countdown.toString(), color = Color.White, fontSize = 52.sp)
                        if (mode in setOf(CameraUltimateMode.FUSION, CameraUltimateMode.HDR_BRACKET, CameraUltimateMode.ASTRO, CameraUltimateMode.FOCUS_STACK, CameraUltimateMode.RAW_BURST) && busy) Text("${mode.label} $fusionFrames/${if (mode == CameraUltimateMode.ASTRO) 5 else 3}", color = Color.White,
                            modifier = Modifier.align(Alignment.TopCenter).padding(top=70.dp).background(Color.Black, CircleShape).padding(8.dp))
                        if (!streaming && error == null) Text(uiLabel("Preparing camera","Menyediakan kamera"), color = Color.White)
                        if (recording != null) Text("%02d:%02d".format(seconds / 60, seconds % 60),
                            color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top=70.dp).background(Color(0xFFB00020), CircleShape).padding(8.dp))
                    } else AksaraButton(uiLabel("Allow camera","Benarkan kamera"), { permission.launch(Manifest.permission.CAMERA) })
                }
            }
        Column(Modifier.fillMaxSize().displayCutoutPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp).height(48.dp)) {
                Box(Modifier.align(Alignment.CenterStart)){CameraControl("close", "Close", !saving && !processing && !referenceBusy, ::close)}
                Text("Camera Vision",color=Color.White,fontSize=14.sp,modifier=Modifier.align(Alignment.Center).padding(horizontal=120.dp),maxLines=1,softWrap=false)
                if (selected == null)
                    Row(Modifier.align(Alignment.CenterEnd),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        CameraControl("settings", "Settings", !busy) { settingsOpen = !settingsOpen; filtersOpen = false; moreModes = false }
                        if (!mode.isVideo) {
                            Box(contentAlignment = Alignment.Center) {
                                CameraControl("timer", "Timer", !busy && countdown == 0) {
                                    timer = when (timer) { 0 -> 3; 3 -> 10; else -> 0 }
                                }
                                if (timer > 0) Text(timer.toString(), color = Color.White, fontSize = 9.sp,
                                    modifier = Modifier.align(Alignment.BottomEnd).background(Color.Black, CircleShape).padding(2.dp))
                            }
                        }
                        CameraControl("flash", "Flash", camera?.cameraInfo?.hasFlashUnit() == true && streaming) {
                        val target = !torch
                        camera?.cameraControl?.enableTorch(target)?.addListener({
                            torch = camera?.cameraInfo?.torchState?.value == androidx.camera.core.TorchState.ON
                        }, executor)
                    }
                    }
                else Unit
            }
            // This is a separate Android window; its local island must not open behind it.
            CompositionLocalProvider(LocalWorkspaceIslandOpen provides null,LocalSaraCharacterOwner provides null) {
                val currentActivity=cameraActivity(cameraPhase)?.let{entry->saraCameraActivity(entry,cameraPhase,AksaraThemeState.experience==AksaraExperience.SARA)}?.let{entry->
                    if(cameraPhase=="recording")entry.copy(status=entry.status+" · "+"%02d:%02d".format(seconds/60,seconds%60)) else entry
                }
                WorkspaceLiveActivity(false,extra=listOfNotNull(currentActivity),forceVisible=true)
            }
            val uri = selected
            if (uri != null) {
                if(processing && !selectedVideo && filterJob?.isActive==true) Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(uiLabel("Processing photo","Memproses foto"),color=Color.White,modifier=Modifier.weight(1f))
                    AksaraButton(uiLabel("Cancel","Batal"),{filterJob?.cancel()})
                }
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    if (selectedVideo) {
                        AndroidView(factory = { ctx -> VideoView(ctx).apply {
                            tag = uri
                            setVideoURI(uri)
                            setOnPreparedListener { player -> player.isLooping = true; start() }
                            setOnErrorListener { _, _, _ -> error = "Video tidak dapat dimainkan."; true }
                        } }, modifier = Modifier.fillMaxSize(), update = { player ->
                            if (player.tag != uri) { player.tag = uri; player.setVideoURI(uri); player.start() }
                        }, onRelease = { it.stopPlayback() })
                    } else if (selectedRaw) {
                        Text("RAW DNG", color = Color.White, fontSize = 28.sp)
                    } else if (bitmap != null) Image(bitmap!!, "Pratonton", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else Text(uiLabel("Image preview","Pratonton imej"), color = Color.White)
                }
                if (selectedVideo) {
                     if (processing) {
                         Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                             Text(uiLabel("Processing video","Memproses video"), color = Color.White, modifier = Modifier.weight(1f))
                             AksaraButton(uiLabel("Cancel","Batal"), { videoEditJob?.cancel() })
                         }
                     }
                     Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        CameraVideoFocusMode.entries.forEach { focusMode ->
                        AksaraButton(cameraDisplayLabel(focusMode.label),{
                            processing=true
                            val source=originalUri ?: uri
                            videoEditJob=scope.launch {
                                val file=File(File(context.cacheDir,"camera-vision").apply { mkdirs() },"cinematic-${UUID.randomUUID()}.mp4")
                                try {
                                    CameraCinematicVideo.export(context,source,file,focusMode)
                                    coroutineContext.ensureActive()
                                    val output=FileProvider.getUriForFile(context,"${context.packageName}.autonomous.files",file)
                                    processedFile?.delete()
                                    processedFile=file
                                    selectedOwnedFile=file
                                    selected=output
                                    saved=false
                                } catch(cancelled:CancellationException){file.delete();throw cancelled}
                                catch(failure:Exception){file.delete();fail("Cinematic video",failure)}
                                catch(failure:LinkageError){file.delete();fail("Cinematic runtime",failure)}
                                finally { processing=false }
                            }
                        },enabled=!processing && !saving)
                        }
                        if (!processing && processedFile!=null) AksaraButton(uiLabel("Reset","Tetapkan semula"),{
                            selected=originalUri; selectedOwnedFile=originalOwnedFile
                            processedFile?.delete(); processedFile=null; saved=false
                        },enabled=!saving)
                    }
                }
                if (!selectedVideo && !selectedRaw) {
                    val editable=!saving && !processing && !ocrLoading && !inspecting && !referenceBusy
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        CameraStudioTab.entries.forEach{tab->
                            Text(cameraDisplayLabel(tab.label),color=if(studioTab==tab)Color.White else Color.Gray,
                                modifier=Modifier.clickable(enabled=editable){studioTab=tab}.padding(10.dp))
                        }
                    }
                    if(processedFile!=null) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center){
                        Text(if(comparing)uiLabel("Edited","Disunting") else uiLabel("Original","Asal"),color=Color.White,modifier=Modifier.clickable(enabled=editable){comparing=!comparing;inspector=null}.padding(8.dp))
                        Text(uiLabel("Reset","Tetapkan semula"),color=Color.White,modifier=Modifier.clickable(enabled=editable){
                            selected=originalUri;selectedOwnedFile=originalOwnedFile;processedFile?.delete();processedFile=null
                            comparing=false;inspector=null;saved=false;adjust=CameraPhotoAdjustments();editRotation=0;editMirror=false;editRatio=null
                        }.padding(8.dp))
                    }
                    Column(Modifier.fillMaxWidth().heightIn(max=cameraViewportHeight*.38f).verticalScroll(rememberScrollState()).padding(horizontal=10.dp)) {
                    if(studioTab==CameraStudioTab.ADJUST){
                        CameraStudioSlider("Exposure",adjust.exposure,-1f..1f,editable){adjust=adjust.copy(exposure=it)}
                        CameraStudioSlider("Contrast",adjust.contrast,-.6f.. .6f,editable){adjust=adjust.copy(contrast=it)}
                        CameraStudioSlider("Saturation",adjust.saturation,-1f..1f,editable){adjust=adjust.copy(saturation=it)}
                        CameraStudioSlider("Warmth",adjust.warmth,-1f..1f,editable){adjust=adjust.copy(warmth=it)}
                        AksaraButton(uiLabel("Apply","Terapkan"),{val options=adjust;studioEdit(uri){CameraPhotoStudio.adjust(context,uri,it,options)}},Modifier.fillMaxWidth(),enabled=editable)
                    }
                    if(studioTab==CameraStudioTab.FILTERS){
                        CameraLiveFilter.entries.forEach{item->
                            Text(cameraDisplayLabel(item.label),color=Color.White,modifier=Modifier.fillMaxWidth().clickable(enabled=editable){
                                if(item==CameraLiveFilter.ORIGINAL){
                                    selected=originalUri;selectedOwnedFile=originalOwnedFile;processedFile?.delete();processedFile=null;comparing=false;saved=false
                                }else studioEdit(uri){item.save(context,uri,it)}
                            }.padding(10.dp))
                        }
                    }
                    if(studioTab==CameraStudioTab.BEAUTY){
                        CameraStudioSlider("Skin smoothing",beautySmooth,0f..1f,editable){beautySmooth=it}
                        CameraStudioSlider("Soft light",beautyLight,0f..1f,editable){beautyLight=it}
                        AksaraButton(uiLabel("Apply","Terapkan"),{val smooth=beautySmooth;val light=beautyLight;studioEdit(uri){CameraPhotoStudio.beauty(context,uri,it,smooth,light)}},Modifier.fillMaxWidth(),enabled=editable&&(beautySmooth>0f||beautyLight>0f))
                    }
                    if(studioTab==CameraStudioTab.CROP){
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
                            listOf("Original" to null,"1:1" to 1f,"4:3" to 4f/3f,"16:9" to 16f/9f,"9:16" to 9f/16f).forEach{(label,ratio)->
                                Text(label,color=if(editRatio==ratio)Color.White else Color.Gray,modifier=Modifier.clickable(enabled=editable){editRatio=ratio}.padding(8.dp))
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
                            Text("Rotate ${editRotation}°",color=Color.White,modifier=Modifier.clickable(enabled=editable){editRotation=(editRotation+90)%360}.padding(10.dp))
                            Text(if(editMirror)uiLabel("Mirror On","Cermin hidup") else uiLabel("Mirror Off","Cermin mati"),color=Color.White,modifier=Modifier.clickable(enabled=editable){editMirror=!editMirror}.padding(10.dp))
                        }
                        AksaraButton(uiLabel("Apply","Terapkan"),{val ratio=editRatio;val rotation=editRotation;val mirror=editMirror;studioEdit(uri){CameraPhotoStudio.crop(context,uri,it,ratio,rotation,mirror)}},Modifier.fillMaxWidth(),enabled=editable)
                    }
                    if(studioTab==CameraStudioTab.AI){
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(uiLabel("Compare","Banding"), color = Color.White, modifier = Modifier.clickable(enabled = !processing && !saving && !referenceBusy && !inspecting && !ocrLoading) {
                            comparePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }.padding(8.dp))
                        Text(uiLabel("Remember","Ingat"), color = Color.White, modifier = Modifier.clickable(enabled = !processing && !saving && !referenceBusy && !inspecting && !ocrLoading) {
                            referenceBusy = true
                            scope.launch {
                                try {
                                    CameraVisualReferences.remember(context,uri)
                                    referenceMessage = "Rujukan disimpan setempat"
                                    visualReferences = withContext(Dispatchers.IO) { CameraVisualReferences.list(context) }
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { fail("Visual reference",failure) }
                                finally { referenceBusy = false }
                            }
                        }.padding(8.dp))
                        Text(uiLabel("Objects","Objek"), color = Color.White, modifier = Modifier.clickable(enabled = !processing && !saving && !referenceBusy && !inspecting && !ocrLoading) {
                            inspecting = true
                            scope.launch {
                                try { objects = CameraObjectVision.detect(context,uri) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { fail("Object detection",failure) }
                                catch (failure: LinkageError) { fail("Object runtime",failure) }
                                finally { inspecting = false }
                            }
                        }.padding(8.dp))
                        Text(uiLabel("References","Rujukan"), color = Color.White, modifier = Modifier.clickable(enabled = !referenceBusy) {
                            referencePanel = !referencePanel
                        }.padding(8.dp))
                    }
                    val second = comparisonUri
                    if (second != null) {
                        Row(Modifier.fillMaxWidth().height(100.dp),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            bitmap?.let { Image(it,uiLabel("First image","Imej pertama"),Modifier.weight(1f).fillMaxHeight(),contentScale = ContentScale.Fit) }
                            comparisonBitmap?.let { Image(it,uiLabel("Second image","Imej kedua"),Modifier.weight(1f).fillMaxHeight(),contentScale = ContentScale.Fit) }
                        }
                        AksaraButton(uiLabel("Benchmark","Ujian prestasi"),{
                            inspecting = true
                            scope.launch {
                                try { benchmarkReport = CameraQualityBenchmark.compare(context,uri,second) }
                                catch(cancelled:CancellationException){throw cancelled}
                                catch(failure:Exception){fail("Image benchmark",failure)}
                                finally { inspecting=false }
                            }
                        },Modifier.fillMaxWidth(),enabled=!processing && !saving && !referenceBusy && !inspecting && !ocrLoading && comparisonBitmap!=null)
                        benchmarkReport?.let { report ->
                            Text(report,color=Color.White,fontSize=11.sp,
                                modifier=Modifier.fillMaxWidth().heightIn(max=110.dp).verticalScroll(rememberScrollState()))
                            AksaraButton(uiLabel("Copy benchmark","Salin benchmark"),{
                                (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                    .setPrimaryClip(ClipData.newPlainText("Camera benchmark",report))
                            },Modifier.fillMaxWidth())
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AksaraButton(uiLabel("Compare AI","Banding AI"),{ deliverComparison(uri,second) },Modifier.weight(1f),
                                enabled = !processing && !saving && !referenceBusy && !inspecting && !ocrLoading && comparisonBitmap != null)
                            AksaraButton(uiLabel("Clear","Kosongkan"),{ comparisonUri = null },Modifier.weight(1f),enabled = !referenceBusy && !inspecting)
                        }
                    }
                    if (referencePanel) {
                        Column(Modifier.fillMaxWidth().heightIn(max = 120.dp).verticalScroll(rememberScrollState())) {
                            if (visualReferences.isEmpty()) Text(uiLabel("No references","Tiada rujukan"),color = Color.LightGray)
                            visualReferences.forEach { ref ->
                                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
                                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(ref.lastModified())),
                                        color = Color.White,fontSize = 11.sp,modifier = Modifier.weight(1f))
                                    AksaraButton(uiLabel("Use","Guna"),{
                                        comparisonUri = CameraVisualReferences.uri(context,ref)
                                        referencePanel = false
                                    },enabled = !referenceBusy)
                                    AksaraButton(uiLabel("Delete","Padam"),{
                                        referenceBusy = true
                                        scope.launch {
                                            try {
                                                val target = CameraVisualReferences.uri(context,ref)
                                                if (comparisonUri == target) comparisonUri = null
                                                CameraVisualReferences.delete(context,ref)
                                                visualReferences = withContext(Dispatchers.IO) { CameraVisualReferences.list(context) }
                                            } catch (cancelled: CancellationException) { throw cancelled }
                                            catch (failure: Exception) { fail("Visual reference delete",failure) }
                                            finally { referenceBusy = false }
                                        }
                                    },enabled = !referenceBusy)
                                }
                            }
                        }
                    }
                    objects?.let { regions ->
                        Text(if (regions.isEmpty()) uiLabel("No objects detected","Tiada objek dikesan") else regions.joinToString("   ") { it.label + " " + (it.confidence*100).toInt() + "%" },
                            color = Color.White,fontSize = 12.sp,modifier = Modifier.fillMaxWidth().heightIn(max = 72.dp).verticalScroll(rememberScrollState()))
                    }
                    referenceMessage?.let { Text(it,color = Color.LightGray,fontSize = 11.sp) }
                    }
                    if(studioTab in setOf(CameraStudioTab.ENHANCE,CameraStudioTab.CROP,CameraStudioTab.AI)){
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val effects=when(studioTab){
                            CameraStudioTab.CROP->listOf(CameraImageEffect.PERSPECTIVE,CameraImageEffect.DOCUMENT)
                            CameraStudioTab.AI->listOf(CameraImageEffect.SUBJECT_BLUR,CameraImageEffect.SUBJECT_MONO,CameraImageEffect.NEURAL,CameraImageEffect.ESRGAN,CameraImageEffect.ESRGAN_UPSCALE,CameraImageEffect.VULKAN_SR,CameraImageEffect.HALIDE)
                            else->listOf(CameraImageEffect.ENHANCE,CameraImageEffect.RESTORE,CameraImageEffect.MONO)
                        }
                        effects.forEach { effect ->
                            Text(cameraDisplayLabel(effect.label), color = Color.White, modifier = Modifier.clickable(enabled = !saving && !processing && !ocrLoading && !inspecting && !referenceBusy) {
                                studioEdit(uri){CameraImagePipeline.process(context,uri,effect,it)}
                            }.padding(8.dp))
                        }
                    }
                    }
                    if(studioTab==CameraStudioTab.ANALYZE){
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())){
                        Text("QR / Barcode", color = Color.White, modifier = Modifier.clickable(enabled = !processing && !saving && !inspecting && !ocrLoading) {
                            inspecting = true
                            scope.launch {
                                try { barcode = CameraAdvancedVision.barcode(context, uri); barcodeChecked = true }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { fail("Barcode", failure) }
                                finally { inspecting = false }
                            }
                        }.padding(8.dp))
                        Text(uiLabel("Inspector","Pemeriksa"), color = Color.White, modifier = Modifier.clickable(enabled = !processing && !saving && !inspecting) {
                            inspecting = true
                            scope.launch {
                                try { inspector = CameraImagePipeline.inspect(context, displayUri ?: uri) }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (failure: Exception) { fail("Image inspector", failure) }
                                finally { inspecting = false }
                            }
                        }.padding(8.dp))
                    }
                    if (barcodeChecked) {
                        val result = barcode
                        Text(if (result == null) uiLabel("No code detected","Tiada kod dikesan") else result.format + ": " + result.text,
                            color = Color.White, fontSize = 12.sp,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 80.dp).verticalScroll(rememberScrollState()))
                        if (result != null) AksaraButton(uiLabel("Copy code","Salin kod"), {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("Camera Vision Barcode", result.text))
                        }, Modifier.fillMaxWidth(), enabled = !processing && !saving)
                    }
                    inspector?.let {
                        Text("Light ${it.brightness}%   Contrast ${it.contrast}%   Clip ${it.clippedPercent}%   Detail ${it.detail}%",
                            color = Color.LightGray, fontSize = 11.sp)
                    }
                    }
                    }
                }
                if (!selectedVideo && !selectedRaw && studioTab==CameraStudioTab.ANALYZE) {
                    ocrResult?.let { result ->
                        Text(result, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp).verticalScroll(rememberScrollState()).padding(8.dp))
                        AksaraButton(uiLabel("Copy text","Salin teks"), {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                                .setPrimaryClip(ClipData.newPlainText("Camera Vision OCR", result))
                        }, Modifier.fillMaxWidth())
                    }
                    AksaraButton(if (ocrLoading) "OCR" else uiLabel("Extract text","Ekstrak teks"), {
                        ocrLoading = true
                        scope.launch {
                            try {
                                val result = readCameraOcr(context, uri)
                                if (selected == uri) ocrResult = result
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { if (selected == uri) fail("Local OCR", failure) }
                            finally { if (selected == uri) ocrLoading = false }
                        }
                    }, Modifier.fillMaxWidth(), enabled = !ocrLoading && !saving && !processing && !inspecting)
                }
                if (!selectedVideo && !selectedRaw && studioTab==CameraStudioTab.ANALYZE) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AksaraButton(uiLabel("Analyze","Analisis"), { deliver(uri, mode.prompt().ifBlank { CameraUltimateMode.VISION.prompt() }) }, Modifier.weight(1f), enabled = !saving && !processing && !ocrLoading && !inspecting && !referenceBusy)
                        if (BuildConfig.NATIVE_CORE_ENABLED) AksaraButton(uiLabel("Search","Cari"), { deliver(uri, CameraUltimateMode.SEARCH.prompt()) }, Modifier.weight(1f), enabled = !saving && !processing && !ocrLoading && !inspecting && !referenceBusy)
                    }
                }
                val developSource = if (selectedRaw) selectedOwnedFile else rawBurstFiles.lastOrNull { it.extension == "dng" }
                if (developSource != null) {
                    Text("RAW EV ${"%.1f".format(rawEv)}", color = Color.White, fontSize = 12.sp)
                    CameraVisionSlider(value=rawEv,onValueChange={rawEv=it},valueRange=-2f..2f,enabled=!saving && !processing)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        AksaraButton(if(rawCameraWb) "Camera WB" else "Auto WB",{rawCameraWb=!rawCameraWb},Modifier.weight(1f),enabled=!saving && !processing)
                        AksaraButton(uiLabel("Develop RAW","Proses RAW"),{
                            processing=true
                            scope.launch {
                                val output=File(developSource.parentFile,"develop-${UUID.randomUUID()}.jpg")
                                try {
                                    CameraRawDeveloper.develop(context,developSource,output,rawEv,rawCameraWb)
                                    if (developSource !in rawBurstFiles) rawBurstFiles=rawBurstFiles+developSource
                                    listOfNotNull(selectedOwnedFile,originalOwnedFile,processedFile).distinct()
                                        .filter { it !in rawBurstFiles }.forEach { it.delete() }
                                    publish(output,false)
                                } catch(cancelled:CancellationException){output.delete();throw cancelled}
                                catch(failure:Exception){output.delete();fail("RAW develop",failure)}
                                finally { processing=false }
                            }
                        },Modifier.weight(1f),enabled=!saving && !processing && !referenceBusy && !inspecting && !ocrLoading)
                    }
                }
                if (rawBurstFiles.isNotEmpty()) {
                    val rawLabel=if(rawBurstFiles.size==1) "RAW" else "RAW Burst"
                    AksaraButton(if (rawSavedFiles.size == rawBurstFiles.size) "$rawLabel Saved" else "Save $rawLabel",{
                        saving = true
                        scope.launch {
                            try {
                                for (file in rawBurstFiles.filterNot { it in rawSavedFiles }) {
                                    val item = FileProvider.getUriForFile(context,"${context.packageName}.autonomous.files",file)
                                    saveCameraMedia(context,item,false,file.extension == "dng")
                                    rawSavedFiles = rawSavedFiles + file
                                }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { fail("RAW burst save",failure) }
                            finally { saving = false }
                        }
                    },Modifier.fillMaxWidth(),enabled = !saving && !processing && !referenceBusy && rawSavedFiles.size < rawBurstFiles.size)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!selectedRaw) AksaraButton(uiLabel("Attach","Lampirkan"), { deliver(uri, "") }, Modifier.weight(1f), enabled = !saving && !processing && !ocrLoading && !inspecting && !referenceBusy)
                    AksaraButton(if (saved) uiLabel("Saved","Disimpan") else uiLabel("Save","Simpan"), {
                        saving = true
                        val isVideo = selectedVideo
                        scope.launch {
                            try { lastSavedMedia=saveCameraMedia(context, uri, isVideo, selectedRaw); saved = true }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) { fail("MediaStore save", failure) }
                            finally { saving = false }
                        }
                    }, Modifier.weight(1f), enabled = !saving && !saved && !processing && !ocrLoading && !inspecting)
                    AksaraButton(uiLabel("Retake","Rakam semula"), {
                        rawBurstFiles.forEach { it.delete() }; rawBurstFiles = emptyList(); rawSavedFiles = emptySet()
                        selectedOwnedFile?.delete(); originalOwnedFile?.delete(); processedFile?.delete()
                        selectedOwnedFile = null; originalOwnedFile = null; originalUri = null; processedFile = null
                        comparing = false; inspector = null; selected = null; error = null
                    }, Modifier.weight(1f), enabled = !saving && !processing && !ocrLoading && !inspecting && !referenceBusy)
                }
            } else {
                Spacer(Modifier.weight(1f))
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.58f)))).padding(top=8.dp,bottom=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Column(Modifier.fillMaxWidth().heightIn(max=cameraViewportHeight*.40f).verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
                if (settingsOpen) {
                    Column(Modifier.fillMaxWidth().heightIn(max=220.dp).verticalScroll(rememberScrollState()).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                            Text(uiLabel("Camera Settings","Tetapan kamera"),color=Color.White,fontSize=16.sp)
                            Text(uiLabel("Done","Selesai"),color=Color.White,modifier=Modifier.clickable { settingsOpen=false }.padding(10.dp))
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(uiLabel("Grid","Grid"),color=Color.White)
                            CameraVisionSwitch(checked=grid,onCheckedChange={grid=it},enabled=!busy)
                        }
                        if(!mode.isHighSpeed&&mode.extension==null)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            Text(uiLabel("AI Director","Pengarah AI"),color=Color.White)
                            CameraVisionSwitch(checked=directorEnabled,onCheckedChange={directorEnabled=it},enabled=!busy)
                        }
                        if(directorEnabled&&!directorAvailable)Text(uiLabel("Director unavailable","Pengarah tidak tersedia"),color=Color.LightGray,fontSize=11.sp)
                        if(front&&filterMode)CameraStudioSlider("Selfie beauty",selfieBeauty,0f..1f,!busy){selfieBeauty=it}
                        if(front&&mode==CameraUltimateMode.PHOTO&&directorEnabled&&directorAvailable)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            Text(uiLabel("Auto Selfie","Swafoto auto"),color=Color.White)
                            CameraVisionSwitch(checked=smartSelfie,onCheckedChange={smartSelfie=it;stableSelfieSamples=0;if(it)settingsOpen=false},enabled=!busy&&streaming&&countdown==0)
                        }
                        if (mode.isVideo && stabilizationAvailable) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(uiLabel("Stabilization","Penstabilan"),color=Color.White)
                            CameraVisionSwitch(checked=stabilization,onCheckedChange={stabilization=it},enabled=!busy)
                        }
                        if (!mode.isVideo) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(uiLabel("Timer","Pemasa"),color=Color.White)
                            listOf(0,3,10).forEach { value ->
                                Text(if(value==0)"Off" else "${value}s",color=if(timer==value)Color.White else Color.Gray,
                                    modifier=Modifier.clickable(enabled=!busy&&countdown==0){timer=value}.padding(8.dp))
                            }
                        }
                        val range=camera?.cameraInfo?.exposureState?.exposureCompensationRange
                        if(!manualExposure && range!=null && range.upper>range.lower) {
                            Text("Exposure  $exposure",color=Color.White)
                            CameraVisionSlider(value=exposure.toFloat(),onValueChange={ value ->
                                val next=value.toInt().coerceIn(range.lower,range.upper)
                                exposure=next
                                camera?.cameraControl?.setExposureCompensationIndex(next)
                            },valueRange=range.lower.toFloat()..range.upper.toFloat(),enabled=streaming&&!busy)
                        }
                    }
                }
                if (supportsFilters && filterMode && !settingsOpen) {
                    CameraGlassChrome(radius=999.dp){
                        Text(uiLabel("Filters","Penapis"),color=Color.White,modifier=Modifier.clickable(enabled=!busy){filtersOpen=!filtersOpen}.padding(horizontal=16.dp,vertical=7.dp))
                    }
                    if(filtersOpen) CameraGlassChrome(Modifier.padding(horizontal=12.dp),radius=999.dp) {
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                            CameraLiveFilter.entries.forEach { item ->
                                Text(cameraDisplayLabel(item.label),color=if(filter==item)Color.White else Color.LightGray,modifier=Modifier.clickable(enabled=!busy){filter=item}.padding(8.dp))
                            }
                        }
                    }
                }
                if (mode == CameraUltimateMode.PRO || mode == CameraUltimateMode.RAW) {
                    val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                    if (cameraControls=="Pro" && !manualExposure && range != null && range.upper > range.lower) {
                        CameraProDial("EV",exposure.toString(),value = exposure.toFloat(), onValueChange = {
                            exposure = it.toInt().coerceIn(range.lower, range.upper)
                            camera?.cameraControl?.setExposureCompensationIndex(exposure)
                        }, valueRange = range.lower.toFloat()..range.upper.toFloat(), enabled = streaming && !busy)
                    }
                }
                if (mode == CameraUltimateMode.PRO || mode == CameraUltimateMode.RAW) {
                    CameraGlassChrome(radius=16.dp){Text(uiLabel("Controls","Kawalan"),color=Color.White,modifier=Modifier.aksaraBouncyClick{cameraControls=if(cameraControls=="Pro")"" else "Pro"}.padding(horizontal=18.dp,vertical=9.dp))}
                    if(cameraControls=="Pro")sensorProfile?.let { profile ->
                        Text(profile.summary, color = Color.LightGray, fontSize = 11.sp)
                        if (profile.focusMax > 0f) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CameraTextControl(if (manualFocus) "Auto AF" else "Manual AF", {
                                    configurePro(manualExposure, !manualFocus, whiteBalance)
                                }, Modifier.weight(1f), enabled = streaming && !busy && !manualUpdating)
                                if (manualFocus) CameraTextControl(uiLabel("Apply focus","Terapkan fokus"), {
                                    configurePro(manualExposure, true, whiteBalance)
                                }, Modifier.weight(1f), enabled = streaming && !busy && !manualUpdating)
                            }
                            if (manualFocus) {
                                CameraProDial("Focus","${"%.2f".format(focusDistance)} D",value = focusDistance, onValueChange = { focusDistance = it },
                                    valueRange = 0f..profile.focusMax, enabled = !busy && !manualUpdating)
                            }
                        }
                        if (profile.whiteBalanceModes.isNotEmpty()) {
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("WB", color = Color.LightGray, modifier = Modifier.padding(6.dp))
                                profile.whiteBalanceModes.forEach { wb ->
                                    val auto = wb == android.hardware.camera2.CaptureRequest.CONTROL_AWB_MODE_AUTO
                                    Text(CameraWhiteBalance.labels[wb].orEmpty(),
                                        color = if (whiteBalance == wb || (whiteBalance == null && auto)) Color.White else Color.Gray,
                                        modifier = Modifier.clickable(enabled = streaming && !busy && !manualUpdating) {
                                            configurePro(manualExposure, manualFocus, wb.takeUnless { auto })
                                        }.padding(6.dp))
                                }
                            }
                        }
                        if (profile.manual && profile.isoMin < profile.isoMax && profile.shutterMin < profile.shutterMax) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CameraTextControl(if (manualExposure) "Auto AE" else "Manual AE", {
                                    configurePro(!manualExposure, manualFocus, whiteBalance)
                                }, Modifier.weight(1f), enabled = streaming && !busy && !manualUpdating)
                                if (manualExposure) CameraTextControl(uiLabel("Apply","Terapkan"), {
                                    configurePro(manualExposure, manualFocus, whiteBalance)
                                }, Modifier.weight(1f), enabled = !busy && !manualUpdating)
                            }
                            if (manualExposure) {
                                CameraProDial("ISO",iso.toString(),value = iso.toFloat(), onValueChange = { iso = it.toInt() },
                                    valueRange = profile.isoMin.toFloat()..profile.isoMax.toFloat(), enabled = !busy && !manualUpdating)
                                CameraProDial("Shutter","${"%.2f".format(shutterNs / 1_000_000.0)} ms",value = kotlin.math.ln(shutterNs.toDouble()).toFloat(),
                                    onValueChange = { shutterNs = kotlin.math.exp(it.toDouble()).toLong().coerceIn(profile.shutterMin, profile.shutterMax) },
                                    valueRange = kotlin.math.ln(profile.shutterMin.toDouble()).toFloat()..kotlin.math.ln(profile.shutterMax.toDouble()).toFloat(),
                                    enabled = !busy && !manualUpdating)
                            }
                        }
                    }
                }
                if (mode == CameraUltimateMode.VISION) {
                    AksaraButton(uiLabel("Spatial","Spatial"), {
                        close()
                        context.startActivity(android.content.Intent(context,CameraSpatialActivity::class.java))
                    }, enabled = streaming && !busy && countdown == 0)
                    AksaraButton(if (liveObjectEnabled) "Live objects On" else "Live objects Off", {
                        liveObjectEnabled = !liveObjectEnabled
                    },enabled = streaming && !busy)
                }
                if (streaming) {
                    val zs = camera?.cameraInfo?.zoomState?.value
                    CameraGlassChrome(radius=999.dp) {
                    Row(Modifier.padding(horizontal=4.dp),horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(0.5f, 1f, 2f, 3f).filter { zs != null && it >= zs.minZoomRatio && it <= zs.maxZoomRatio }.forEach { ratio ->
                            Text("${ratio}x", color = if (kotlin.math.abs(zoom - ratio) < 0.05f) Color.White else Color.LightGray,
                                modifier = Modifier.clip(CircleShape).background(if(kotlin.math.abs(zoom-ratio)<.05f) Color.White.copy(alpha=.22f) else Color.Transparent).clickable { setZoom(ratio) }.padding(horizontal=12.dp,vertical=9.dp))
                        }
                    }
                    }
                }
                if (mode.isVideo) {
                    if(mode==CameraUltimateMode.VIDEO){
                        CameraGlassChrome(radius=18.dp){Row(Modifier.padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                            listOf("Effects","Focus","Controls").forEach{panel->Text(cameraDisplayLabel(panel),color=if(cameraControls==panel)Color.White else Color.LightGray,modifier=Modifier.aksaraBouncyClick{cameraControls=if(cameraControls==panel)"" else panel}.padding(9.dp))}
                        }}
                        if(cameraControls=="Effects")Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                            Text(uiLabel("Live Effects","Kesan langsung"),color=Color.White)
                            CameraVisionSwitch(checked=liveVideoEnabled,onCheckedChange={liveVideoEnabled=it},enabled=!busy)
                        }
                        if(liveVideoEnabled&&videoEffect!=null&&cameraControls in setOf("Effects","Focus")){
                            if(cameraControls=="Effects")Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                CameraLiveFilter.entries.forEach{item->
                                    Text(cameraDisplayLabel(item.label),color=if(liveVideoFilter==item)Color.White else Color.Gray,
                                        modifier=Modifier.clickable(enabled=!stopping){liveVideoFilter=item}.padding(8.dp))
                                }
                            }
                            if(cameraControls=="Focus")Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                                Text(if(cinematicFailed)"Cinematic Focus unavailable" else if(liveCinematic&&liveDepthMode==null&&!trackingSubject)"Cinematic Focus - searching" else "Cinematic Focus",color=Color.White)
                                CameraVisionSwitch(checked=liveCinematic&&liveDepthMode==null,onCheckedChange={liveCinematic=it;if(it)liveDepthMode=null},enabled=trackingAvailable&&!cinematicFailed&&!stopping)
                            }
                            if(cameraControls=="Focus")Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),horizontalArrangement=Arrangement.SpaceEvenly){
                                listOf(null,CameraVideoFocusMode.DEPTH_FOCUS,CameraVideoFocusMode.DEPTH_MAP).forEach{item->
                                    Text(item?.label?:"Depth Off",color=if(liveDepthMode==item)Color.White else Color.Gray,
                                        modifier=Modifier.clickable(enabled=trackingAvailable&&!stopping){liveDepthMode=item;if(item!=null)liveCinematic=false}.padding(8.dp))
                                }
                            }
                            if(cameraControls=="Focus"&&liveDepthMode!=null)Text("Depth: $liveDepthStatus",color=Color.LightGray,fontSize=11.sp)
                            if(cameraControls=="Effects"&&trackingAvailable){
                                CameraStudioSlider("Skin smoothing",liveBeautySmooth,0f..1f,!stopping){liveBeautySmooth=it}
                                CameraStudioSlider("Soft light",liveBeautyLight,0f..1f,!stopping){liveBeautyLight=it}
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        availableQualities.forEach { option ->
                            val label = when (option) {
                                Quality.UHD -> "4K"
                                Quality.FHD -> "1080p"
                                Quality.HD -> "720p"
                                else -> "480p"
                            }
                            val activeQuality = if (quality in availableQualities) quality else availableQualities.firstOrNull()
                            Text(label, color = if (option == activeQuality) Color.White else Color.Gray,
                                modifier = Modifier.clickable(enabled = !busy) { quality = option }.padding(6.dp))
                        }
                        if (recording != null && !stopping) {
                            Text(if (paused) uiLabel("Resume","Sambung") else uiLabel("Pause","Jeda"), color = Color.White, modifier = Modifier.clickable {
                                if (paused) recording?.resume() else recording?.pause()
                            }.padding(6.dp))
                        }
                    }
                    if (stabilizationAvailable && (mode!=CameraUltimateMode.VIDEO||cameraControls=="Controls")) Text(if (stabilization) "Stabilization On" else "Stabilization Off",
                        color = Color.White, modifier = Modifier.clickable(enabled = !busy) { stabilization = !stabilization }.padding(6.dp))
                    if (mode.isHighSpeed) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            supportedFps.forEach { fps ->
                                Text("$fps fps", color = if (fps == actualFps) Color.White else Color.Gray,
                                    modifier = Modifier.clickable(enabled = !busy) { requestedFps = fps }.padding(6.dp))
                            }
                        }
                    } else if(mode!=CameraUltimateMode.VIDEO||cameraControls=="Controls")Text(if (mic) uiLabel("Audio on","Audio aktif") else uiLabel("Audio off","Audio tidak aktif"), color = Color.LightGray,
                        modifier = Modifier.clickable(enabled = !busy) { if (mic) mic = false else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) mic = true else microphone.launch(Manifest.permission.RECORD_AUDIO) }.padding(8.dp))
                }
                }
                Box(Modifier.fillMaxWidth()) {
                    val supportedModes = CameraUltimateMode.entries.filter { item ->
                        (item.extension == null || item.extension in extensionAvailable) &&
                            (!item.isHighSpeed || highSpeedAvailable) &&
                            (item != CameraUltimateMode.HDR_BRACKET || bracketAvailable) &&
                            (item != CameraUltimateMode.ASTRO || astroAvailable) &&
                            (item != CameraUltimateMode.FOCUS_STACK || focusStackAvailable) &&
                            (item != CameraUltimateMode.RAW || ImageCapture.OUTPUT_FORMAT_RAW in outputFormats) &&
                            (item != CameraUltimateMode.RAW_BURST || ImageCapture.OUTPUT_FORMAT_RAW_JPEG in outputFormats) &&
                            (item != CameraUltimateMode.ULTRA_HDR || ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR in outputFormats) &&
                            (item != CameraUltimateMode.SEARCH || BuildConfig.NATIVE_CORE_ENABLED)
                    }
                    val mainModes = listOf(CameraUltimateMode.VIDEO,CameraUltimateMode.PHOTO,CameraUltimateMode.PORTRAIT,CameraUltimateMode.NIGHT,CameraUltimateMode.PRO)
                    val primary=mainModes.filter{it in supportedModes}
                    val extras=supportedModes.filterNot{it in mainModes}
                    val rail=(primary+listOf(mode).filter{it !in primary}).distinct()
                    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
                        if(moreModes) CameraMoreGrid(extras,mode,!busy&&countdown==0) { item ->
                            mode=item; filtersOpen=false; moreModes=false
                        }
                        Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
                            CameraModeRail(rail,mode,!busy&&countdown==0,Modifier.fillMaxWidth().padding(horizontal=56.dp)) { item ->
                                mode=item; filtersOpen=false; moreModes=false
                            }
                            if(extras.isNotEmpty()) Text(if(moreModes)uiLabel("Main","Utama") else uiLabel("More","Lagi"),color=Color.White,
                                modifier=Modifier.align(Alignment.CenterEnd).width(56.dp).aksaraBouncyClick(enabled=!busy&&countdown==0){moreModes=!moreModes;filtersOpen=false}.padding(vertical=12.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    val thumbnail=galleryThumbnail
                    if(thumbnail==null) CameraControl("gallery", "Gallery", !busy && countdown == 0, ::pick)
                    else Box(Modifier.size(48.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .clickable(enabled=!busy&&countdown==0,role=Role.Button,onClickLabel="Gallery",onClick=::pick)) {
                        Image(thumbnail,contentDescription=uiLabel("Gallery","Galeri"),modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
                    }
                    Box(Modifier.size(76.dp).clip(CircleShape).border(3.dp, Color.White, CircleShape)
                        .clickable(enabled = !stopping && (recording != null || (streaming && !busy)), role = Role.Button,
                            onClickLabel = if (mode.isVideo) "Record" else "Capture", onClick = ::triggerShutter),
                        contentAlignment = Alignment.Center) {
                        val red = mode.isVideo
                        Box(Modifier.size(if (recording != null) 34.dp else 60.dp)
                            .background(if (red) Color(0xFFE43D45) else Color.White,
                                if (recording != null) androidx.compose.foundation.shape.RoundedCornerShape(8.dp) else CircleShape))
                    }
                    CameraControl("camera-switch", "Switch camera", canSwitch && !busy && countdown == 0) { front = !front }
                }
                }

            }
            error?.let {
                Text(it, color = Color.White, fontSize = 12.sp)
                if (selected == null && permitted && !busy) AksaraButton(uiLabel("Retry","Cuba lagi"), { retry++ })
                val diagnosticCopiedLabel=uiLabel("Log copied","Log disalin")
                if (diagnostic != null) AksaraButton(uiLabel("Copy camera diagnostic log","Salin log diagnostik kamera"), {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText("Aksara Camera Vision diagnostic", diagnostic))
                    Toast.makeText(context, diagnosticCopiedLabel, Toast.LENGTH_SHORT).show()
                })
            }
        }
        }
        }
    }
}

@Composable
private fun CameraVisionSwitch(checked:Boolean,onCheckedChange:(Boolean)->Unit,enabled:Boolean){
    androidx.compose.material3.Switch(checked=checked,onCheckedChange=onCheckedChange,enabled=enabled,
        colors=androidx.compose.material3.SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color.White.copy(alpha=.40f),uncheckedThumbColor=Color.White.copy(alpha=.72f),uncheckedTrackColor=Color.Black.copy(alpha=.35f),uncheckedBorderColor=Color.White.copy(alpha=.35f),checkedBorderColor=Color.Transparent))
}

@Composable
private fun CameraStudioSlider(label:String,value:Float,range:ClosedFloatingPointRange<Float>,enabled:Boolean,onChange:(Float)->Unit){
    Text(cameraDisplayLabel(label)+" ${"%.2f".format(value)}",color=Color.White,fontSize=12.sp)
    CameraVisionSlider(value=value,onValueChange=onChange,valueRange=range,enabled=enabled)
}

@Composable
private fun CameraVisionSlider(value:Float,onValueChange:(Float)->Unit,valueRange:ClosedFloatingPointRange<Float>,enabled:Boolean){
    Slider(value=value,onValueChange=onValueChange,valueRange=valueRange,enabled=enabled,
        modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp),
        colors=androidx.compose.material3.SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=Color.White,inactiveTrackColor=Color.White.copy(alpha=.25f),disabledThumbColor=Color.LightGray,disabledActiveTrackColor=Color.LightGray.copy(alpha=.45f),disabledInactiveTrackColor=Color.LightGray.copy(alpha=.2f)))
}

/** Compact ruler dial; native Slider owns touch, keyboard and accessibility semantics. */
@Composable
private fun CameraProDial(label:String,reading:String,value:Float,valueRange:ClosedFloatingPointRange<Float>,enabled:Boolean,onValueChange:(Float)->Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=3.dp)
        .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
        .background(Color.Black.copy(alpha=.28f)).padding(horizontal=12.dp,vertical=4.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(cameraDisplayLabel(label),color=Color.LightGray,fontSize=11.sp)
            Text(reading,color=Color.White,fontSize=12.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
        val span=valueRange.endInclusive-valueRange.start
        val fraction=if(span>0f)((value-valueRange.start)/span).coerceIn(0f,1f) else 0f
        Canvas(Modifier.fillMaxWidth().padding(horizontal=10.dp).height(14.dp)) {
            for(i in 0..24) {
                val x=size.width*i/24f
                val tall=i%4==0
                drawLine(Color.White.copy(alpha=if(tall).55f else .25f),Offset(x,size.height),Offset(x,if(tall)0f else size.height*.55f),strokeWidth=1.dp.toPx())
            }
            val x=size.width*fraction
            drawLine(Color.White,Offset(x,0f),Offset(x,size.height),strokeWidth=2.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
        }
        Slider(value=value.coerceIn(valueRange.start,valueRange.endInclusive),onValueChange=onValueChange,
            valueRange=valueRange,enabled=enabled,
            colors=androidx.compose.material3.SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=Color.White.copy(alpha=.78f),inactiveTrackColor=Color.White.copy(alpha=.20f)))
    }
}

/** Fixed-size pages keep the active mode on the optical centre of the shutter. */
@Composable
private fun CameraModeRail(modes:List<CameraUltimateMode>,mode:CameraUltimateMode,enabled:Boolean,modifier:Modifier=Modifier,onSelect:(CameraUltimateMode)->Unit) {
    if(modes.isEmpty()) return
    val animate=aksaraMotionAllowed()
    val latestMode by rememberUpdatedState(mode)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestEnabled by rememberUpdatedState(enabled)
    key(modes) {
        val pager=rememberPagerState(initialPage=modes.indexOf(mode).coerceAtLeast(0),pageCount={modes.size})
        LaunchedEffect(mode,modes) {
            val index=modes.indexOf(mode)
            if(index>=0 && pager.settledPage!=index) {
                if(animate) pager.animateScrollToPage(index,animationSpec=androidx.compose.animation.core.spring(dampingRatio=.88f,stiffness=650f))
                else pager.scrollToPage(index)
            }
        }
        LaunchedEffect(pager,modes) {
            snapshotFlow { pager.settledPage }.drop(1).collect { index ->
                val item=modes.getOrNull(index)
                if(item!=null && item!=latestMode && latestEnabled) latestSelect(item)
            }
        }
        BoxWithConstraints(modifier.height(48.dp)) {
            val pageWidth=if(modes.size>=3)maxWidth/3 else maxWidth
            HorizontalPager(state=pager,pageSize=PageSize.Fixed(pageWidth),contentPadding=PaddingValues(horizontal=(maxWidth-pageWidth)/2),
                userScrollEnabled=enabled,modifier=Modifier.fillMaxSize()) { index ->
                val item=modes[index]
                Box(Modifier.fillMaxSize().aksaraBouncyClick(enabled=enabled){onSelect(item)},contentAlignment=Alignment.Center) {
                    Text(cameraDisplayLabel(item.label),color=if(item==mode)Color.White else Color.LightGray,
                        fontSize=12.sp,maxLines=1,softWrap=false,
                        fontWeight=if(item==mode)androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal)
                    if(item==mode) Box(Modifier.align(Alignment.BottomCenter).padding(bottom=5.dp).size(18.dp,2.dp).background(Color.White,CircleShape))
                }
            }
        }
    }
}

@Composable
private fun CameraMoreGrid(modes:List<CameraUltimateMode>,selected:CameraUltimateMode,enabled:Boolean,onSelect:(CameraUltimateMode)->Unit) {
    CameraGlassChrome(Modifier.fillMaxWidth().padding(horizontal=12.dp),radius=20.dp) {
    Column(Modifier.fillMaxWidth().heightIn(max=220.dp).verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        modes.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                row.forEach { item ->
                    Box(Modifier.weight(1f).height(66.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(if(item==selected)Color.White.copy(alpha=.18f) else Color.White.copy(alpha=.06f))
                        .aksaraBouncyClick(enabled=enabled){onSelect(item)},contentAlignment=Alignment.Center) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            val icon=when {
                                item.isVideo -> "video"
                                item==CameraUltimateMode.SEARCH -> "search"
                                item==CameraUltimateMode.TEXT || item==CameraUltimateMode.SCAN -> "document-intelligence"
                                else -> "camera"
                            }
                            AksaraIcon(icon,Modifier.size(21.dp),Color.White)
                            Text(cameraDisplayLabel(item.label),color=Color.White,fontSize=11.sp,maxLines=1)
                        }
                    }
                }
                repeat(3-row.size){Spacer(Modifier.weight(1f))}
            }
        }
    }
    }
}

@Composable
private fun CameraTextControl(label:String,action:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true){
    CameraGlassChrome(modifier.heightIn(min=40.dp).clickable(enabled=enabled,role=Role.Button,onClick=action),radius=16.dp){
        Text(label,modifier=Modifier.align(Alignment.Center).padding(horizontal=8.dp,vertical=8.dp),color=if(enabled)Color.White else Color.Gray,fontSize=12.sp)
    }
}
@Composable
private fun CameraControl(icon: String, label: String, enabled: Boolean, action: () -> Unit) {
    val localizedLabel = cameraDisplayLabel(label)
    CameraGlassChrome(Modifier.size(40.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = action).semantics{contentDescription=localizedLabel},radius=999.dp) {
        // Live camera chrome keeps explicit contrast rather than adopting a wallpaper color.
        CompositionLocalProvider(LocalAksaraColorCustomization provides false){
            AksaraIcon(icon,Modifier.align(Alignment.Center).size(24.dp),if(enabled)Color.White else Color.Gray)
        }
    }
}

/** Bridge selected media to the existing bounded OCR engine. No upload or duplicate ML runtime. */
private suspend fun readCameraOcr(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    val mime = context.contentResolver.getType(uri)
    val suffix = when (mime) {
        "image/jpeg", "image/jpg" -> ".jpg"
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        "image/bmp", "image/x-ms-bmp" -> ".bmp"
        else -> kotlin.error("Format OCR tidak disokong.")
    }
    val temp = File.createTempFile("camera-ocr-", suffix, context.cacheDir)
    try {
        val limit = 22L * 1024L * 1024L
        context.contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= limit) { "Had OCR 22 MiB." }
                    output.write(buffer, 0, count)
                }
            }
        } ?: kotlin.error("Imej tidak dapat dibaca.")
        NativeLocalOcr.read(context, temp)
    } finally { temp.delete() }
}

private suspend fun saveCameraMedia(context: Context, uri: Uri, video: Boolean, raw: Boolean = false) = withContext(Dispatchers.IO) {
    val resolver = context.contentResolver
    val mime = if (raw) "image/x-adobe-dng" else resolver.getType(uri) ?: if (video) "video/mp4" else "image/jpeg"
    val suffix = if (raw) "dng" else android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: if (video) "mp4" else "jpg"
    val target = resolver.insert(
        if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Aksara-${UUID.randomUUID()}.$suffix")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/Aksara" else "Pictures/Aksara")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: error("MediaStore tidak tersedia.")
    try {
        resolver.openInputStream(uri)?.use { input ->
            resolver.openOutputStream(target)?.use { output -> input.copyTo(output) } ?: error("Gagal menulis media.")
        } ?: error("Gagal membaca media.")
        check(resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) > 0)
        target
    } catch (failure: Throwable) { resolver.delete(target, null, null); throw failure }
}

private fun meterClose(meter: CameraLiveMeter?) { runCatching { meter?.close() } }

/** Camera control names are localized at presentation, never in mode IDs or prompts. */
@Composable private fun cameraDisplayLabel(label:String):String=when(label){
    "Photo"->uiLabel("Photo","Foto")
    "Video"->uiLabel("Video","Video")
    "High Speed"->uiLabel("High Speed","Kelajuan tinggi")
    "Slow Motion"->uiLabel("Slow Motion","Gerak perlahan")
    "Portrait"->uiLabel("Portrait","Potret")
    "Night"->uiLabel("Night","Malam")
    "Fusion"->uiLabel("Fusion","Gabungan")
    "Focus Stack"->uiLabel("Focus Stack","Tindan fokus")
    "Vision"->uiLabel("Vision","Visi")
    "Text"->uiLabel("Text","Teks")
    "Scan"->uiLabel("Scan","Imbas")
    "Search"->uiLabel("Search","Cari")
    "Close"->uiLabel("Close","Tutup")
    "Settings"->uiLabel("Settings","Tetapan")
    "Timer"->uiLabel("Timer","Pemasa")
    "Flash"->uiLabel("Flash","Denyar")
    "Gallery"->uiLabel("Gallery","Galeri")
    "Switch camera"->uiLabel("Switch camera","Tukar kamera")
    "Exposure"->uiLabel("Exposure","Dedahan")
    "Contrast"->uiLabel("Contrast","Kontras")
    "Saturation"->uiLabel("Saturation","Ketepuan")
    "Warmth"->uiLabel("Warmth","Kehangatan")
    "Skin smoothing"->uiLabel("Skin smoothing","Melicinkan kulit")
    "Soft light"->uiLabel("Soft light","Cahaya lembut")
    "Selfie beauty"->uiLabel("Selfie beauty","Cantik swafoto")
    "Original"->uiLabel("Original","Asal")
    "Adjust"->uiLabel("Adjust","Laras")
    "Filters"->uiLabel("Filters","Penapis")
    "Beauty"->uiLabel("Beauty","Kecantikan")
    "Crop"->uiLabel("Crop","Pangkas")
    "Depth Off"->uiLabel("Depth Off","Kedalaman mati")
    else->label
}
