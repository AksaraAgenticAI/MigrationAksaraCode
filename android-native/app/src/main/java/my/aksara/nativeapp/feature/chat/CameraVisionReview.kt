package my.aksara.nativeapp.feature.chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.widget.VideoView
import androidx.camera.core.Camera
import androidx.camera.video.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import java.io.File
import java.util.UUID
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.unit.Dp

/** The captured or chosen media with its edits, analysis and the ways to keep or send it. */
@Composable
internal fun ColumnScope.CameraReview(vision: CameraVisionState, uri: Uri, viewportHeight: Dp, onPickComparison: () -> Unit) {
    with(vision) {
        val bitmap by produceState<ImageBitmap?>(null, displayUri, selectedVideo, selectedRaw) {
            value = null
            if (!selectedVideo && !selectedRaw) value = displayUri?.let { uri ->
                try { CameraImagePipeline.preview(context, uri).asImageBitmap() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            }
        }
        if (processing && !selectedVideo && filterJob?.isActive == true) WorkingRow(uiLabel("Processing photo", "Memproses foto")) { filterJob?.cancel() }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) { MediaPreview(uri, bitmap) }
        if (selectedVideo) VideoFocus(uri)
        else if (!selectedRaw) {
            PhotoStudio(uri, bitmap, viewportHeight, onPickComparison)
            if (studioTab == CameraStudioTab.ANALYZE) Reading(uri)
        }
        RawTools()
        KeepOrSend(uri)
    }
}

@Composable
private fun WorkingRow(label: String, onCancel: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f))
        AksaraButton(uiLabel("Cancel", "Batal"), onCancel)
    }
}

@Composable
private fun CameraVisionState.MediaPreview(uri: Uri, bitmap: ImageBitmap?) {
    if (selectedVideo) {
        AndroidView(factory = { ctx -> VideoView(ctx).apply {
            tag = uri
            setVideoURI(uri)
            setOnPreparedListener { player -> player.isLooping = true; start() }
            setOnErrorListener { _, _, _ -> error = "Video could not be played."; true }
        } }, modifier = Modifier.fillMaxSize(), update = { player ->
            if (player.tag != uri) { player.tag = uri; player.setVideoURI(uri); player.start() }
        }, onRelease = { it.stopPlayback() })
    } else if (selectedRaw) {
        Text("RAW DNG", color = Color.White, fontSize = 28.sp)
    } else if (bitmap != null) Image(bitmap, "Pratonton", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    else Text(uiLabel("Image preview","Pratonton imej"), color = Color.White)
}

/** Focus effects are rendered into a new file; the recording stays unchanged. */
@Composable
private fun CameraVisionState.VideoFocus(uri: Uri) {
    if (processing) WorkingRow(uiLabel("Processing video", "Memproses video")) { videoEditJob?.cancel() }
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
            showOriginal()
        },enabled=!saving)
    }
}

@Composable
private fun CameraVisionState.PhotoStudio(uri: Uri, bitmap: ImageBitmap?, viewportHeight: Dp, onPickComparison: () -> Unit) {
    val editable=reviewIdle
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        CameraStudioTab.entries.forEach{tab->
            Text(cameraDisplayLabel(tab.label),color=if(studioTab==tab)Color.White else Color.Gray,
                modifier=Modifier.clickable(enabled=editable){studioTab=tab}.padding(10.dp))
        }
    }
    if(processedFile!=null) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center){
        Text(if(comparing)uiLabel("Edited","Disunting") else uiLabel("Original","Asal"),color=Color.White,modifier=Modifier.clickable(enabled=editable){comparing=!comparing;inspector=null}.padding(8.dp))
        Text(uiLabel("Reset","Tetapkan semula"),color=Color.White,modifier=Modifier.clickable(enabled=editable){
            showOriginal()
            comparing=false;inspector=null;adjust=CameraPhotoAdjustments();editRotation=0;editMirror=false;editRatio=null
        }.padding(8.dp))
    }
    Column(Modifier.fillMaxWidth().heightIn(max=viewportHeight*.38f).verticalScroll(rememberScrollState()).padding(horizontal=10.dp)) {
        when (studioTab) {
            CameraStudioTab.ADJUST -> AdjustPanel(uri, editable)
            CameraStudioTab.FILTERS -> FilterPanel(uri, editable)
            CameraStudioTab.BEAUTY -> BeautyPanel(uri, editable)
            CameraStudioTab.CROP -> { CropPanel(uri, editable); EffectRow(uri) }
            CameraStudioTab.AI -> { ComparisonPanel(uri, bitmap, onPickComparison); EffectRow(uri) }
            CameraStudioTab.ENHANCE -> EffectRow(uri)
            CameraStudioTab.ANALYZE -> CodeAndMetrics(uri)
        }
    }
}

@Composable
private fun CameraVisionState.AdjustPanel(uri: Uri, editable: Boolean) {
    CameraStudioSlider("Exposure",adjust.exposure,-1f..1f,editable){adjust=adjust.copy(exposure=it)}
    CameraStudioSlider("Contrast",adjust.contrast,-.6f.. .6f,editable){adjust=adjust.copy(contrast=it)}
    CameraStudioSlider("Saturation",adjust.saturation,-1f..1f,editable){adjust=adjust.copy(saturation=it)}
    CameraStudioSlider("Warmth",adjust.warmth,-1f..1f,editable){adjust=adjust.copy(warmth=it)}
    AksaraButton(uiLabel("Apply","Terapkan"),{val options=adjust;studioEdit(uri){CameraPhotoStudio.adjust(context,uri,it,options)}},Modifier.fillMaxWidth(),enabled=editable)
}

@Composable
private fun CameraVisionState.FilterPanel(uri: Uri, editable: Boolean) {
    CameraLiveFilter.entries.forEach{item->
        Text(cameraDisplayLabel(item.label),color=Color.White,modifier=Modifier.fillMaxWidth().clickable(enabled=editable){
            if(item==CameraLiveFilter.ORIGINAL){
                showOriginal();comparing=false
            }else studioEdit(uri){item.save(context,uri,it)}
        }.padding(10.dp))
    }
}

@Composable
private fun CameraVisionState.BeautyPanel(uri: Uri, editable: Boolean) {
    CameraStudioSlider("Skin smoothing",beautySmooth,0f..1f,editable){beautySmooth=it}
    CameraStudioSlider("Soft light",beautyLight,0f..1f,editable){beautyLight=it}
    AksaraButton(uiLabel("Apply","Terapkan"),{val smooth=beautySmooth;val light=beautyLight;studioEdit(uri){CameraPhotoStudio.beauty(context,uri,it,smooth,light)}},Modifier.fillMaxWidth(),enabled=editable&&(beautySmooth>0f||beautyLight>0f))
}

@Composable
private fun CameraVisionState.CropPanel(uri: Uri, editable: Boolean) {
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

@Composable
private fun CameraVisionState.ComparisonPanel(uri: Uri, bitmap: ImageBitmap?, onPickComparison: () -> Unit) {
    val comparisonBitmap by produceState<ImageBitmap?>(null, comparisonUri) {
        value = null
        comparisonUri?.let { uri ->
            try { value = CameraImagePipeline.preview(context,uri).asImageBitmap() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { value = null }
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(uiLabel("Compare","Banding"), color = Color.White, modifier = Modifier.clickable(enabled = reviewIdle) {
            onPickComparison()
        }.padding(8.dp))
        Text(uiLabel("Remember","Ingat"), color = Color.White, modifier = Modifier.clickable(enabled = reviewIdle) {
            referenceBusy = true
            scope.launch {
                try {
                    CameraVisualReferences.remember(context,uri)
                    referenceMessage = "Reference saved on this device"
                    visualReferences = withContext(Dispatchers.IO) { CameraVisualReferences.list(context) }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) { fail("Visual reference",failure) }
                finally { referenceBusy = false }
            }
        }.padding(8.dp))
        Text(uiLabel("Objects","Objek"), color = Color.White, modifier = Modifier.clickable(enabled = reviewIdle) {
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
        },Modifier.fillMaxWidth(),enabled=reviewIdle && comparisonBitmap!=null)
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
                enabled = reviewIdle && comparisonBitmap != null)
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

@Composable
private fun CameraVisionState.EffectRow(uri: Uri) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val effects=when(studioTab){
            CameraStudioTab.CROP->listOf(CameraImageEffect.PERSPECTIVE,CameraImageEffect.DOCUMENT)
            CameraStudioTab.AI->listOf(CameraImageEffect.SUBJECT_BLUR,CameraImageEffect.SUBJECT_MONO,CameraImageEffect.NEURAL,CameraImageEffect.ESRGAN,CameraImageEffect.ESRGAN_UPSCALE,CameraImageEffect.VULKAN_SR,CameraImageEffect.HALIDE)
            else->listOf(CameraImageEffect.ENHANCE,CameraImageEffect.RESTORE,CameraImageEffect.MONO)
        }
        effects.forEach { effect ->
            Text(cameraDisplayLabel(effect.label), color = Color.White, modifier = Modifier.clickable(enabled = reviewIdle) {
                studioEdit(uri){CameraImagePipeline.process(context,uri,effect,it)}
            }.padding(8.dp))
        }
    }
}

@Composable
private fun CameraVisionState.CodeAndMetrics(uri: Uri) {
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

/** Local text recognition, then the explicit hand-off to the chat. */
@Composable
private fun CameraVisionState.Reading(uri: Uri) {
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AksaraButton(uiLabel("Analyze","Analisis"), { deliver(uri, mode.prompt().ifBlank { CameraUltimateMode.VISION.prompt() }) }, Modifier.weight(1f), enabled = reviewIdle)
        AksaraButton(uiLabel("Search","Cari"), { deliver(uri, CameraUltimateMode.SEARCH.prompt()) }, Modifier.weight(1f), enabled = reviewIdle)
    }
}

@Composable
private fun CameraVisionState.RawTools() {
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
            },Modifier.weight(1f),enabled=reviewIdle)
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
}

@Composable
private fun CameraVisionState.KeepOrSend(uri: Uri) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!selectedRaw) AksaraButton(uiLabel("Attach","Lampirkan"), { deliver(uri, "") }, Modifier.weight(1f), enabled = reviewIdle)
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
            retake()
        }, Modifier.weight(1f), enabled = reviewIdle)
    }
}
