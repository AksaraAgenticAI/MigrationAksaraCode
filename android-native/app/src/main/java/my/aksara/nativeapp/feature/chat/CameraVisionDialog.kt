package my.aksara.nativeapp.feature.chat

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var capturedUri by remember { mutableStateOf<Uri?>(null) }
    var active by remember { mutableStateOf(true) }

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
    LaunchedEffect(capturedUri) {
        if (capturedUri != null) {
            cameraProvider?.unbindAll()
            imageCapture = null
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            active = false
            cameraProvider?.unbindAll()
        }
    }

    fun choosePhoto() {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    fun useImage(uri: Uri, prompt: String) = onCaptured(uri, prompt)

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
                            AksaraButton(
                                "Fahami imej",
                                {
                                    useImage(
                                        selected,
                                        "Terangkan kandungan imej ini. Kenal pasti objek, teks, tempat, konteks dan hubungan yang jelas. Bezakan pemerhatian daripada andaian dan nyatakan perkara yang tidak dapat dipastikan."
                                    )
                                },
                                Modifier.weight(if (BuildConfig.NATIVE_CORE_ENABLED) 1f else 2f),
                                height = 42.dp,
                                size = 11f
                            )
                            if (BuildConfig.NATIVE_CORE_ENABLED) {
                                AksaraButton(
                                    "Cari maklumat",
                                    {
                                        useImage(
                                            selected,
                                            "CAMERA_VISION_SEARCH: Cari maklumat awam berdasarkan subjek utama dalam imej ini. Kenal pasti objek atau tempat yang dapat dikenal pasti secara visual, hasilkan pertanyaan carian awam yang ringkas tanpa maklumat peribadi, kemudian bentangkan sumber yang relevan."
                                        )
                                    },
                                    Modifier.weight(1f),
                                    height = 42.dp,
                                    size = 11f
                                )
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
                        cameraError?.let { AksaraText(it, size = 11f, line = 16f, color = AksaraColors.muted) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                runCatching {
                                                    FileProvider.getUriForFile(context, "${context.packageName}.autonomous.files", photo)
                                                }.onSuccess {
                                                    capturedUri = it
                                                    cameraError = null
                                                }.onFailure {
                                                    cameraError = it.message ?: "Gambar tidak dapat dibuka."
                                                }
                                            }
                                            override fun onError(exception: ImageCaptureException) {
                                                cameraError = exception.message ?: "Gagal mengambil gambar. Cuba lagi."
                                            }
                                        }
                                    )
                                },
                                Modifier.weight(1f),
                                height = 44.dp
                            )
                            AksaraButton("Pilih foto", ::choosePhoto, Modifier.weight(1f), height = 44.dp)
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                        AksaraText(
                            cameraError ?: "Benarkan akses kamera untuk mengambil gambar, atau pilih imej sedia ada.",
                            size = 13f, line = 20f, color = AksaraColors.muted
                        )
                        AksaraButton("Benarkan kamera", { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            Modifier.fillMaxWidth(), height = 42.dp)
                        AksaraButton("Pilih foto", ::choosePhoto, Modifier.fillMaxWidth(), height = 42.dp)
                        Spacer(Modifier.weight(1f))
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
