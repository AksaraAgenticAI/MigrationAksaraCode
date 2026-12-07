package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import my.aksara.nativeapp.BuildConfig
import my.aksara.nativeapp.core.design.*
import java.io.File

/** Camera + photo selection entry for Aksara visual understanding and search. */
@Composable
internal fun CameraVisionDialog(
    onClose: () -> Unit,
    onCaptured: (Uri, String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var previousCrash by remember { mutableStateOf(CameraVisionDiagnostics.read(context)) }
    DisposableEffect(Unit) {
        CameraVisionDiagnostics.beginSession()
        onDispose { CameraVisionDiagnostics.endSession() }
    }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var activeSession by remember { mutableStateOf<Any?>(null) }
    var streaming by remember { mutableStateOf(false) }
    var takingPhoto by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var capturedUri by remember { mutableStateOf<Uri?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        cameraError = if (granted) null else "Akses kamera diperlukan untuk mengambil gambar."
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            capturedUri = uri
            cameraError = null
        }
    }
    val previewBitmap by produceState<ImageBitmap?>(initialValue = null, capturedUri) {
        value = capturedUri?.let { decodeCameraVisionPreview(context, it) }
    }

    LaunchedEffect(Unit) {
        if (!permissionGranted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // The effect owns exactly the use cases it binds. Never unbind through a
    // mutable provider captured by a previous DisposableEffect's onDispose.
    LaunchedEffect(permissionGranted, capturedUri, previewView, lifecycleOwner, retry) {
        val view = previewView
        if (!permissionGranted || capturedUri != null || view == null) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val session = Any()
            activeSession = session
            streaming = false
            takingPhoto = false
            cameraError = null
            var boundProvider: ProcessCameraProvider? = null
            var boundPreview: Preview? = null
            var boundCapture: ImageCapture? = null
            var cameraState: androidx.lifecycle.LiveData<CameraState>? = null
            val streamObserver = Observer<PreviewView.StreamState> { state ->
                if (activeSession === session) {
                    streaming = state == PreviewView.StreamState.STREAMING
                    if (streaming) cameraError = null
                }
            }
            val stateObserver = Observer<CameraState> { state ->
                if (activeSession === session && state.error != null) {
                    streaming = false
                    cameraError = "Kamera tidak tersedia (CameraX " + state.error?.code + "). Cuba lagi."
                    CameraVisionDiagnostics.recordHandled(context, "CameraX camera state", IllegalStateException(cameraError))
                    previousCrash = CameraVisionDiagnostics.read(context)
                }
            }
            try {
                val future = ProcessCameraProvider.getInstance(context)
                val provider = suspendCancellableCoroutine<ProcessCameraProvider> { continuation ->
                    future.addListener({
                        try {
                            if (continuation.isActive) continuation.resume(future.get())
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    }, ContextCompat.getMainExecutor(context))
                }
                val selector = when {
                    provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> throw IllegalStateException("Tiada kamera tersedia pada peranti ini.")
                }
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(view.display?.rotation ?: android.view.Surface.ROTATION_0)
                    .build()
                boundProvider = provider
                boundPreview = preview
                boundCapture = capture
                val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                cameraProvider = provider
                imageCapture = capture
                cameraState = camera.cameraInfo.cameraState
                cameraState.observe(lifecycleOwner, stateObserver)
                view.previewStreamState.observe(lifecycleOwner, streamObserver)
                delay(8000)
                if (activeSession === session && !streaming && cameraError == null) {
                    cameraError = "Pratonton kamera belum aktif. Cuba lagi."
                    CameraVisionDiagnostics.recordHandled(context, "CameraX stream timeout", IllegalStateException(cameraError))
                    previousCrash = CameraVisionDiagnostics.read(context)
                }
                awaitCancellation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CameraVisionDiagnostics.recordHandled(context, "CameraX preview bind", error)
                previousCrash = CameraVisionDiagnostics.read(context)
                cameraError = error.message ?: "Kamera tidak dapat dimulakan."
            } finally {
                view.previewStreamState.removeObserver(streamObserver)
                cameraState?.removeObserver(stateObserver)
                if (activeSession === session) {
                    activeSession = null
                    imageCapture = null
                    cameraProvider = null
                    streaming = false
                    takingPhoto = false
                }
                val preview = boundPreview
                val capture = boundCapture
                if (preview != null && capture != null) {
                    boundProvider?.unbind(preview, capture)
                    preview.setSurfaceProvider(null)
                }
            }
        }
    }

    val canCapture = streaming && !takingPhoto && imageCapture != null && activeSession != null
    fun choosePhoto() {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun useImage(uri: Uri, prompt: String) = onCaptured(uri, prompt)

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            AksaraGlassSurface(
                Modifier.fillMaxWidth().height(560.dp), radius = 27.dp, blur = 4.dp,
                role = LiquidGlassRole.Modal, border = AksaraModalStyle.border
            ) {
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AksaraDialogHeader("Camera Vision", onClose)
                    val selected = capturedUri
                    if (selected != null) {
                        if (previewBitmap != null) {
                            Image(
                                bitmap = previewBitmap!!,
                                contentDescription = "Pratonton imej Camera Vision",
                                modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)),
                                contentScale = ContentScale.Fit
                            )
                        } else {
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                AksaraText("Memuatkan pratonton imej…", size = 12f, color = AksaraColors.muted)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AksaraButton("Fahami imej", {
                                useImage(selected, "Terangkan kandungan imej ini. Kenal pasti objek, teks, tempat, konteks dan hubungan yang jelas. Bezakan pemerhatian daripada andaian dan nyatakan perkara yang tidak dapat dipastikan.")
                            }, Modifier.weight(if (BuildConfig.NATIVE_CORE_ENABLED) 1f else 2f), height = 42.dp, size = 11f)
                            if (BuildConfig.NATIVE_CORE_ENABLED) {
                                AksaraButton("Cari maklumat", {
                                    useImage(selected, "CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama dalam imej ini. Kenal pasti objek atau tempat yang dapat dikenal pasti secara visual, hasilkan pertanyaan carian awam yang ringkas tanpa butiran identiti individu, kemudian bentangkan sumber yang relevan.")
                                }, Modifier.weight(1f), height = 42.dp, size = 11f)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AksaraButton("Pilih foto lain", ::choosePhoto, Modifier.weight(1f), height = 40.dp, size = 11f)
                            AksaraButton("Ambil semula", { capturedUri = null }, Modifier.weight(1f), height = 40.dp, size = 11f)
                        }
                        AksaraButton("Lampirkan sahaja", { useImage(selected, "") }, Modifier.fillMaxWidth(), height = 40.dp, size = 11f)
                    } else if (permissionGranted) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)),
                            factory = { viewContext ->
                                PreviewView(viewContext).apply {
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    previewView = this
                                }
                            },
                            update = { view -> if (previewView !== view) previewView = view },
                            onRelease = { view -> if (previewView === view) previewView = null }
                        )
                        if (!streaming && cameraError == null)
                            AksaraText("Menyediakan kamera…", size = 11f, color = AksaraColors.muted)
                        cameraError?.let {
                            AksaraText(it, size = 11f, line = 16f, color = AksaraColors.muted)
                            AksaraButton("Cuba lagi", { retry++ }, Modifier.fillMaxWidth(), height = 34.dp, enabled = !takingPhoto)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AksaraButton("Ambil gambar", onClick = {
                                val capture = imageCapture ?: return@AksaraButton
                                val session = activeSession ?: return@AksaraButton
                                if (!canCapture || cameraProvider?.isBound(capture) != true ||
                                    previewView?.previewStreamState?.value != PreviewView.StreamState.STREAMING ||
                                    !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                                    cameraError = "Kamera belum aktif. Cuba lagi."
                                    return@AksaraButton
                                }
                                takingPhoto = true
                                capture.targetRotation = previewView?.display?.rotation ?: android.view.Surface.ROTATION_0
                                val folder = File(context.cacheDir, "camera-vision").apply { mkdirs() }
                                val photo = File(folder, "aksara-${System.currentTimeMillis()}.jpg")
                                val output = ImageCapture.OutputFileOptions.Builder(photo).build()
                                runCatching {
                                    capture.takePicture(output, ContextCompat.getMainExecutor(context),
                                        object : ImageCapture.OnImageSavedCallback {
                                            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                                if (activeSession !== session) { photo.delete(); return }
                                                takingPhoto = false
                                                runCatching {
                                                    FileProvider.getUriForFile(context, "${context.packageName}.autonomous.files", photo)
                                                }.onSuccess {
                                                    capturedUri = it
                                                    cameraError = null
                                                }.onFailure {
                                                    photo.delete()
                                                    CameraVisionDiagnostics.recordHandled(context, "CameraX captured file URI", it)
                                                    previousCrash = CameraVisionDiagnostics.read(context)
                                                    cameraError = it.message ?: "Gambar tidak dapat dibuka."
                                                }
                                            }
                                            override fun onError(exception: ImageCaptureException) {
                                                photo.delete()
                                                if (activeSession !== session) return
                                                takingPhoto = false
                                                CameraVisionDiagnostics.recordHandled(context,"CameraX image capture",exception)
                                                previousCrash=CameraVisionDiagnostics.read(context)
                                                cameraError = exception.message ?: "Gagal mengambil gambar. Cuba lagi."
                                            }
                                        })
                                }.onFailure {
                                    photo.delete()
                                    takingPhoto = false
                                    CameraVisionDiagnostics.recordHandled(context, "CameraX image capture", it)
                                    previousCrash = CameraVisionDiagnostics.read(context)
                                    cameraError = it.message ?: "Kamera gagal mengambil gambar."
                                }
                            }, Modifier.weight(1f), height = 44.dp, enabled = canCapture)
                            AksaraButton("Pilih foto", ::choosePhoto, Modifier.weight(1f), height = 44.dp, enabled = !takingPhoto)
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        AksaraText(cameraError ?: "Benarkan akses kamera untuk mengambil gambar, atau pilih imej sedia ada.",
                            size = 13f, line = 20f, color = AksaraColors.muted)
                        AksaraButton("Benarkan kamera", { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            Modifier.fillMaxWidth(), height = 42.dp)
                        AksaraButton("Pilih foto", ::choosePhoto, Modifier.fillMaxWidth(), height = 42.dp)
                        Spacer(Modifier.weight(1f))
                    }
                    previousCrash?.let { diagnostic ->
                        AksaraButton("Salin log diagnostik kamera", {
                            val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Aksara Camera Vision diagnostic",diagnostic))
                            Toast.makeText(context,"Log diagnostik disalin",Toast.LENGTH_SHORT).show()
                        },Modifier.fillMaxWidth(),height=34.dp,size=10f)
                    }
                    AksaraButton("Tutup", onClose, Modifier.fillMaxWidth(), height = 40.dp)
                }
            }
        }
    }
}

private suspend fun decodeCameraVisionPreview(context: Context, uri: Uri): ImageBitmap? =
    withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)?.asImageBitmap()
            }
        }.getOrNull()
    }
