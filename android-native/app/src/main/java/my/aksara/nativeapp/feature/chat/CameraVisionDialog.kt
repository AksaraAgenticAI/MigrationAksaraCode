package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.rememberAksaraPermission
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.video.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.graphics.asImageBitmap

/** A single foreground-owned camera. Video and photo use cases are mutually exclusive. */
@Composable
internal fun CameraVisionDialog(onClose: () -> Unit, onCaptured: (List<Uri>, String) -> Boolean, availableAttachmentSlots: Int = 4, initialMode:CameraUltimateMode=CameraUltimateMode.PHOTO) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val hapticView=LocalView.current
    val cameraPermission = rememberAksaraPermission(AksaraPermission.CAMERA)
    val permitted = cameraPermission.granted
    val microphone = rememberAksaraPermission(AksaraPermission.MICROPHONE)
    val vision = remember { CameraVisionState(scope, initialMode, microphone.granted, context, owner, hapticView, onClose, onCaptured, availableAttachmentSlots) }
    vision.context = context; vision.owner = owner; vision.hapticView = hapticView
    vision.onClose = onClose; vision.onCaptured = onCaptured; vision.availableAttachmentSlots = availableAttachmentSlots
    with(vision) {
        val galleryThumbnail by produceState<ImageBitmap?>(null,lastSavedMedia) {
            value = withContext(Dispatchers.IO) {
                val uri=lastSavedMedia
                if(uri==null || android.os.Build.VERSION.SDK_INT<29) null else
                    runCatching { context.contentResolver.loadThumbnail(uri,android.util.Size(96,96),null).asImageBitmap() }.getOrNull()
            }
        }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) show(uri) }
        val comparePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null && uri != selected) comparisonUri = uri
        }
        LiveEffects()
        DisposableEffect(Unit) {
            CameraVisionDiagnostics.beginSession()
            onDispose { dispose(); CameraVisionDiagnostics.endSession() }
        }
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) { CameraQualityBenchmark.pruneOldCache(context) }
            if (!permitted) cameraPermission.request(false) {}
        }
        LaunchedEffect(selected) { barcode = null; barcodeChecked = false }
        LaunchedEffect(selected) { comparisonUri = null; referenceMessage = null; objects = null; benchmarkReport = null }
        LaunchedEffect(comparisonUri) { benchmarkReport = null }
        LaunchedEffect(referencePanel) {
            if (referencePanel) try { visualReferences = withContext(Dispatchers.IO) { CameraVisualReferences.list(context) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { fail("Visual reference list",failure) }
        }
        LaunchedEffect(permitted, selected, view, owner, retry, front, mode, quality, stabilization, requestedFps, liveObjectEnabled,liveVideoEnabled,directorEnabled) {
            val previewView = view
            if (!permitted || selected != null || previewView == null) return@LaunchedEffect
            runSession(previewView)
        }
        CaptureWatchers()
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
        // The modal engine keeps the activity's immersive window, so no second window needs its own system-bar handling.
        AksaraNativeGlassDialog(onDismissRequest = { if (!saving && !processing && !referenceBusy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            CompositionLocalProvider(LocalBackdrop provides cameraBackdrop,
                LocalCameraGlassReady provides (glassEnabled && glassReady),
                LocalCameraGlassTint provides glassTint,
                LocalWorkspaceOpticsReady provides (glassEnabled && glassReady && recording==null),
                LocalGlassOutlineAccent provides null) {
            BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
                val cameraViewportHeight=maxHeight
                if(glassEnabled) CameraLiveGlassSource(cameraGlassFrame,cameraBackdrop,Modifier.matchParentSize())
                if(selected==null) {
                        Viewfinder(permitted, { cameraPermission.request(true) {} }, Modifier.matchParentSize())
                    }
            Column(Modifier.fillMaxSize().displayCutoutPadding(),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=4.dp).height(48.dp)) {
                    Box(Modifier.align(Alignment.CenterStart)){CameraControl("close", "Close", !saving && !processing && !referenceBusy) { close() }}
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
                CompositionLocalProvider(LocalWorkspaceIslandOpen provides null) {
                    val currentActivity=cameraActivity(cameraPhase)?.let{entry->
                        if(cameraPhase=="recording")entry.copy(status=entry.status+" · "+"%02d:%02d".format(seconds/60,seconds%60)) else entry
                    }
                    WorkspaceLiveActivity(false,extra=listOfNotNull(currentActivity),forceVisible=true)
                }
                val uri = selected
                    if (uri != null) CameraReview(vision, uri, cameraViewportHeight) {
                        comparePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } else {
                        Spacer(Modifier.weight(1f))
                        LiveControls(cameraViewportHeight, galleryThumbnail, onPick = {
                            picker.launch(PickVisualMediaRequest(if (mode.isVideo) ActivityResultContracts.PickVisualMedia.VideoOnly else ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }, onRequestMicrophone = { microphone.request(true) { mic = it } })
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
}
