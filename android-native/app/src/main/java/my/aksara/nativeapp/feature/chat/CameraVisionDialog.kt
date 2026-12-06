package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import my.aksara.nativeapp.core.design.*
import java.io.File

/** Native CameraX capture, routed through the same verified image attachment pipeline as Photos. */
@Composable
internal fun CameraVisionDialog(
    onClose: () -> Unit,
    onCaptured: (Uri) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var capturedPhoto by remember { mutableStateOf<File?>(null) }
    val capturedBitmap = remember(capturedPhoto) { capturedPhoto?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() } }
    var active by remember { mutableStateOf(true) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionGranted = granted
        cameraError = if (granted) null else "Akses kamera diperlukan untuk menggunakan Camera Vision."
    }
    LaunchedEffect(Unit) {
        if (!permissionGranted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    DisposableEffect(Unit) {
        onDispose {
            active = false
            cameraProvider?.unbindAll()
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            AksaraGlassSurface(
                Modifier.fillMaxWidth().height(560.dp),
                radius = 27.dp,
                blur = 4.dp,
                role = LiquidGlassRole.Modal,
                border = AksaraModalStyle.border
            ) {
                Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AksaraDialogHeader("Camera Vision", onClose)
                    if (permissionGranted && capturedPhoto == null) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)),
                            factory = { viewContext ->
                                PreviewView(viewContext).apply {
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    val future = ProcessCameraProvider.getInstance(viewContext)
                                    future.addListener({
                                        if (active) {
                                            runCatching {
                                                val provider = future.get()
                                                cameraProvider = provider
                                                val preview = Preview.Builder().build().also {
                                                    it.setSurfaceProvider(surfaceProvider)
                                                }
                                                val capture = ImageCapture.Builder()
                                                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                                    .build()
                                                provider.unbindAll()
                                                provider.bindToLifecycle(
                                                    lifecycleOwner,
                                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                                    preview,
                                                    capture
                                                )
                                                imageCapture = capture
                                                cameraError = null
                                            }.onFailure {
                                                cameraError = it.message ?: "Kamera tidak dapat dimulakan."
                                            }
                                        }
                                    }, ContextCompat.getMainExecutor(viewContext))
                                }
                            }
                        )
                        cameraError?.let {
                            AksaraText(it, size = 11f, line = 16f, color = AksaraColors.muted)
                        }
                        if (imageCapture == null) {
                            AksaraText("Menyediakan kamera…", size = 12f, color = AksaraColors.muted)
                        } else {
                            AksaraButton(
                                "Ambil gambar",
                                onClick = {
                                    val capture = imageCapture ?: return@AksaraButton
                                    val folder = File(context.cacheDir, "camera-vision").apply { mkdirs() }
                                    val photo = File(folder, "aksara-${System.currentTimeMillis()}.jpg")
                                    val output = ImageCapture.OutputFileOptions.Builder(photo).build()
                                    capture.takePicture(
                                        output,
                                        ContextCompat.getMainExecutor(context),
                                        object : ImageCapture.OnImageSavedCallback {
                                            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                                capturedPhoto = photo
                                                cameraError = null
                                            }
                                            override fun onError(exception: ImageCaptureException) {
                                                cameraError = exception.message ?: "Gagal mengambil gambar. Cuba lagi."
                                            }
                                        }
                                    )
                                },
                                Modifier.fillMaxWidth(),
                                height = 44.dp
                            )
                        }
                    } else if (permissionGranted && capturedPhoto != null) {
                        if (capturedBitmap != null) {
                            Image(
                                bitmap = capturedBitmap!!,
                                contentDescription = "Pratonton gambar Camera Vision",
                                modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AksaraButton("Ambil semula", { capturedPhoto = null }, Modifier.weight(1f), height = 42.dp)
                                AksaraButton("Gunakan gambar", {
                                    val photo = capturedPhoto ?: return@AksaraButton
                                    runCatching {
                                        FileProvider.getUriForFile(context, "${context.packageName}.autonomous.files", photo)
                                    }.onSuccess(onCaptured).onFailure {
                                        cameraError = it.message ?: "Gambar tidak dapat dilampirkan."
                                    }
                                }, Modifier.weight(1f), height = 42.dp)
                            }
                        } else {
                            AksaraText("Pratonton gambar tidak dapat dibuka. Ambil semula gambar.", size = 12f, color = AksaraColors.muted)
                            AksaraButton("Ambil semula", { capturedPhoto = null }, Modifier.fillMaxWidth(), height = 42.dp)
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        AksaraText(
                            cameraError ?: "Benarkan akses kamera untuk melihat pratonton dan mengambil gambar.",
                            size = 13f,
                            line = 20f,
                            color = AksaraColors.muted
                        )
                        AksaraButton(
                            "Benarkan kamera",
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            Modifier.fillMaxWidth(),
                            height = 42.dp
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    AksaraButton("Tutup", onClose, Modifier.fillMaxWidth(), height = 40.dp)
                }
            }
        }
    }
}
