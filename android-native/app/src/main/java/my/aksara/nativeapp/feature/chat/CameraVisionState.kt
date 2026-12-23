@file:OptIn(ExperimentalSessionConfig::class, ExperimentalHighSpeedVideo::class)

package my.aksara.nativeapp.feature.chat

import androidx.camera.core.ExperimentalSessionConfig
import android.content.Context
import android.net.Uri
import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.camera.media3.effect.Media3Effect
import androidx.camera.extensions.ExtensionMode
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.ensureActive
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import java.io.File
import java.util.UUID
import android.view.View
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import androidx.lifecycle.LifecycleOwner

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

/** A live preview answers a connection error. Capture and editing errors stay until the user has seen them. */
internal fun cameraErrorOnStream(shown: String?, connection: String?, live: Boolean): String? =
    if (live && connection != null && shown == connection) null else shown

/**
 * One open camera: what it is bound to, what it is capturing and the image under review. Files in the capture cache are
 * owned here until the chat accepts them or the screen closes.
 */
internal class CameraVisionState(
    val scope: CoroutineScope,
    initialMode: CameraUltimateMode,
    microphoneGranted: Boolean,
    var context: Context,
    var owner: LifecycleOwner,
    var hapticView: View,
    var onClose: () -> Unit,
    var onCaptured: (List<Uri>, String) -> Boolean,
    var availableAttachmentSlots: Int,
) {
    val executor: java.util.concurrent.Executor = ContextCompat.getMainExecutor(context)
    var mic by mutableStateOf(microphoneGranted)
    private var currentMode by mutableStateOf(initialMode)
    /** The open control panel belongs to one mode and closes when the mode changes. */
    var cameraControls by mutableStateOf("")
    var mode: CameraUltimateMode
        get() = currentMode
        set(value) { if (value != currentMode) { currentMode = value; cameraControls = "" } }

    private var shownMedia by mutableStateOf<Uri?>(null)
    var ocrResult by mutableStateOf<String?>(null)
    var ocrLoading by mutableStateOf(false)
    /** The capture or selection under review. Extracted text belongs to one image and is dropped with it. */
    var selected: Uri?
        get() = shownMedia
        set(value) { if (value != shownMedia) { shownMedia = value; ocrResult = null; ocrLoading = false } }

    private var sourceMedia by mutableStateOf<Uri?>(null)
    var studioTab by mutableStateOf(CameraStudioTab.ENHANCE)
    var adjust by mutableStateOf(CameraPhotoAdjustments())
    var beautySmooth by mutableFloatStateOf(0f)
    var beautyLight by mutableFloatStateOf(0f)
    var editRotation by mutableIntStateOf(0)
    var editMirror by mutableStateOf(false)
    var editRatio by mutableStateOf<Float?>(null)
    /** The untouched image behind every edit. A new source starts with fresh edit controls. */
    var originalUri: Uri?
        get() = sourceMedia
        set(value) {
            if (value == sourceMedia) return
            sourceMedia = value
            studioTab = if (mode in READING_MODES) CameraStudioTab.ANALYZE else CameraStudioTab.ENHANCE
            adjust = CameraPhotoAdjustments()
            beautySmooth = 0f; beautyLight = 0f
            editRotation = 0; editMirror = false; editRatio = null
        }

    val beautyRequested get() = liveBeautySmooth > 0f || liveBeautyLight > 0f
    val supportsFilters get() = android.os.Build.VERSION.SDK_INT >= 31
    val filterMode get() = mode in setOf(CameraUltimateMode.PHOTO, CameraUltimateMode.PORTRAIT, CameraUltimateMode.NIGHT, CameraUltimateMode.HDR)
    val selectedRaw get() = selectedOwnedFile?.extension == "dng"
    val displayUri get() = if (comparing) originalUri ?: selected else selected
    /** Nothing else is using the image under review. */
    val reviewIdle get() = !saving && !processing && !ocrLoading && !inspecting && !referenceBusy
    var timerJob: Job? = null

    var front by mutableStateOf(false)
    var canSwitch by mutableStateOf(false)
    var retry by mutableIntStateOf(0)
    var error by mutableStateOf<String?>(null)
    var diagnostic by mutableStateOf(CameraVisionDiagnostics.read(context))
    var view by mutableStateOf<PreviewView?>(null)
    var camera by mutableStateOf<Camera?>(null)
    var cameraProvider by mutableStateOf<ProcessCameraProvider?>(null)
    var capture by mutableStateOf<ImageCapture?>(null)
    var video by mutableStateOf<VideoCapture<Recorder>?>(null)
    var session by mutableStateOf<Any?>(null)
    var streaming by mutableStateOf(false)
    var focusPoint by mutableStateOf<Offset?>(null)
    var focusResult by mutableStateOf<Boolean?>(null)
    var focusSequence by mutableIntStateOf(0)
    var focusLocked by mutableStateOf(false)
    var focusJob by mutableStateOf<Job?>(null)
    var busy by mutableStateOf(false)
    var recording by mutableStateOf<Recording?>(null)
    var stopping by mutableStateOf(false)
    var seconds by mutableLongStateOf(0L)
    var paused by mutableStateOf(false)
    var grid by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    var moreModes by mutableStateOf(false)
    var lastSavedMedia by mutableStateOf<Uri?>(null)
    var filtersOpen by mutableStateOf(false)
    var filter by mutableStateOf(CameraLiveFilter.ORIGINAL)
    var filterJob by mutableStateOf<Job?>(null)
    var liveVideoEnabled by mutableStateOf(false)
    var liveVideoFilter by mutableStateOf(CameraLiveFilter.ORIGINAL)
    var liveCinematic by mutableStateOf(false)
    val focusDemand=java.util.concurrent.atomic.AtomicBoolean(false)
    var cinematicFailed by mutableStateOf(false)
    var directorEnabled by mutableStateOf(false)
    var smartSelfie by mutableStateOf(false)
    var directorSample by mutableIntStateOf(0)
    var stableSelfieSamples by mutableIntStateOf(0)
    var directorAvailable by mutableStateOf(false)
    var directorFace by mutableStateOf<CameraFaceRegion?>(null)
    var liveBeautySmooth by mutableFloatStateOf(0f)
    var liveBeautyLight by mutableFloatStateOf(0f)
    var selfieBeauty by mutableFloatStateOf(0f)
    val beautyFace=java.util.concurrent.atomic.AtomicReference<CameraFaceRegion?>(null)
    val faceDemand=java.util.concurrent.atomic.AtomicBoolean(false)
    val smoothDemand=java.util.concurrent.atomic.AtomicReference(0f)
    val lightDemand=java.util.concurrent.atomic.AtomicReference(0f)
    val beautyEffect=CameraLiveBeauty.effect(
        {beautyFace.get()?.takeIf{android.os.SystemClock.elapsedRealtime()*1000L-it.timeUs in 0L..2_500_000L}},
        {smoothDemand.get()},{lightDemand.get()})
    var videoEffect by mutableStateOf<Media3Effect?>(null)
    var trackingAvailable by mutableStateOf(false)
    var trackingSubject by mutableStateOf(false)
    var liveDepthMode by mutableStateOf<CameraVideoFocusMode?>(null)
    var liveDepthFrames by mutableStateOf<kotlinx.coroutines.channels.Channel<android.graphics.Bitmap>?>(null)
    var liveDepthStatus by mutableStateOf("Off")
    val depthDemand=java.util.concurrent.atomic.AtomicBoolean(false)
    val liveDepthKey=java.util.concurrent.atomic.AtomicReference<CameraDepthKey?>(null)
    val depthSnapshot:()->CameraDepthKey?={liveDepthKey.get()?.takeIf{android.os.SystemClock.elapsedRealtime()*1000L-it.timeUs in 0L..6_000_000L}}
    val depthFocusEffect=CameraDenseDepthVideo.liveEffect(false,depthSnapshot)
    val depthMapEffect=CameraDenseDepthVideo.liveEffect(true,depthSnapshot)
    val liveFocusKey=java.util.concurrent.atomic.AtomicReference<CameraFocusKey?>(null)
    val liveFocusEffect=CameraCinematicVideo.liveFocus{
        liveFocusKey.get()?.takeIf{android.os.SystemClock.elapsedRealtime()*1000L-it.timeUs in 0L..3_000_000L}
    }
    var timer by mutableIntStateOf(0)
    var countdown by mutableIntStateOf(0)
    var liveQuality by mutableStateOf<CameraLiveQuality?>(null)
    var liveObjectEnabled by mutableStateOf(false)
    var liveObjectLabels by mutableStateOf<List<String>>(emptyList())
    var liveObjectUnavailable by mutableStateOf(false)
    var quality by mutableStateOf(Quality.FHD)
    var availableQualities by mutableStateOf<List<Quality>>(emptyList())
    var zoom by mutableFloatStateOf(1f)
    var torch by mutableStateOf(false)
    var exposure by mutableIntStateOf(0)
    var selectedVideo by mutableStateOf(false)
    var selectedOwnedFile by mutableStateOf<File?>(null)
    var originalOwnedFile by mutableStateOf<File?>(null)
    var processedFile by mutableStateOf<File?>(null)
    var processing by mutableStateOf(false)
    var videoEditJob by mutableStateOf<Job?>(null)
    var fusionFrames by mutableIntStateOf(0)
    var rawBurstFiles by mutableStateOf<List<File>>(emptyList())
    var rawSavedFiles by mutableStateOf<Set<File>>(emptySet())
    var rawEv by mutableFloatStateOf(0f)
    var rawCameraWb by mutableStateOf(true)
    var bracketAvailable by mutableStateOf(false)
    var astroAvailable by mutableStateOf(false)
    var focusStackAvailable by mutableStateOf(false)
    var fusionJob by mutableStateOf<Job?>(null)
    var comparing by mutableStateOf(false)
    var comparisonUri by mutableStateOf<Uri?>(null)
    var benchmarkReport by mutableStateOf<String?>(null)
    var referencePanel by mutableStateOf(false)
    var visualReferences by mutableStateOf<List<File>>(emptyList())
    var referenceBusy by mutableStateOf(false)
    var referenceMessage by mutableStateOf<String?>(null)
    var objects by mutableStateOf<List<CameraObjectRegion>?>(null)
    var inspector by mutableStateOf<CameraImageMetrics?>(null)
    var barcode by mutableStateOf<CameraBarcode?>(null)
    var barcodeChecked by mutableStateOf(false)
    var inspecting by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var saved by mutableStateOf(false)
    var extensionAvailable by mutableStateOf<Set<Int>>(emptySet())
    var outputFormats by mutableStateOf(setOf(ImageCapture.OUTPUT_FORMAT_JPEG))
    var sensorProfile by mutableStateOf<CameraSensorProfile?>(null)
    var manualExposure by mutableStateOf(false)
    var iso by mutableIntStateOf(100)
    var shutterNs by mutableLongStateOf(10_000_000L)
    var manualUpdating by mutableStateOf(false)
    var manualFocus by mutableStateOf(false)
    var focusDistance by mutableFloatStateOf(0f)
    var whiteBalance by mutableStateOf<Int?>(null)
    var stabilization by mutableStateOf(true)
    var stabilizationAvailable by mutableStateOf(false)
    var highSpeedAvailable by mutableStateOf(false)
    var highSpeedSession by mutableStateOf<HighSpeedVideoSessionConfig?>(null)
    var requestedFps by mutableIntStateOf(120)
    var supportedFps by mutableStateOf<List<Int>>(emptyList())
    var actualFps by mutableIntStateOf(0)
    var opened by mutableStateOf(true)

    fun fail(stage: String, failure: Throwable) {
        CameraVisionDiagnostics.recordHandled(context, stage, failure)
        diagnostic = CameraVisionDiagnostics.read(context)
        error = failure.message ?: "Camera is unavailable."
    }

    private var connectionError: String? = null

    /** The camera has not shown a preview yet, or lost it. CameraX may still recover on its own. */
    fun failConnection(stage: String, failure: Throwable) { fail(stage, failure); connectionError = error }

    fun onStream(live: Boolean) {
        streaming = live
        error = cameraErrorOnStream(error, connectionError, live)
        if (live) connectionError = null
    }

    /** Reviews media the user picked and releases what was captured before. */
    fun show(uri: Uri) {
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

    fun deliver(uri: Uri, prompt: String) {
        if (availableAttachmentSlots < 1) { error = "Maksimum 4 lampiran bagi satu mesej."; return }
        if (!onCaptured(listOf(uri), prompt)) { error = "Attachment was not accepted yet."; return }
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
        if (availableAttachmentSlots < 2) { error = "Two attachment slots are needed."; return }
        if (!onCaptured(listOf(first,second), "Bandingkan dua imej ini. Jelaskan persamaan, perbezaan dan bukti visual. Jangan reka identiti atau maklumat yang tidak dapat dilihat.")) {
            error = "Attachment was not accepted yet."; return
        }
        rawBurstFiles.filter { it != selectedOwnedFile && it != originalOwnedFile }.forEach { it.delete() }
        rawBurstFiles = emptyList(); rawSavedFiles = emptySet()
        if (originalUri != first && originalUri != second) originalOwnedFile?.delete()
        if (selected != first && selected != second) processedFile?.delete()
        selectedOwnedFile = null
        originalOwnedFile = null
        processedFile = null
    }

    fun retake() {
        rawBurstFiles.forEach { it.delete() }; rawBurstFiles = emptyList(); rawSavedFiles = emptySet()
        selectedOwnedFile?.delete(); originalOwnedFile?.delete(); processedFile?.delete()
        selectedOwnedFile = null; originalOwnedFile = null; originalUri = null; processedFile = null
        comparing = false; inspector = null; selected = null; error = null
    }

    /** Drops the edited copy and returns to the source image. */
    fun showOriginal() {
        selected = originalUri; selectedOwnedFile = originalOwnedFile
        processedFile?.delete(); processedFile = null; saved = false
    }

    fun dispose() {
        opened = false
        videoEditJob?.cancel()
        filterJob?.cancel()
        focusJob?.cancel()
        fusionJob?.cancel()
        recording?.stop()
        if (!saving && !processing && !referenceBusy) {
            (rawBurstFiles + listOfNotNull(selectedOwnedFile,originalOwnedFile,processedFile)).distinct().forEach { it.delete() }
        }
    }

    private companion object {
        val READING_MODES = setOf(CameraUltimateMode.TEXT, CameraUltimateMode.SCAN, CameraUltimateMode.VISION, CameraUltimateMode.SEARCH)
    }
}
