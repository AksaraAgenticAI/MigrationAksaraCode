@file:OptIn(ExperimentalSessionConfig::class, ExperimentalHighSpeedVideo::class)

package my.aksara.nativeapp.feature.chat

import androidx.camera.core.ExperimentalSessionConfig
import android.Manifest
import android.content.pm.PackageManager
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import kotlinx.coroutines.ensureActive
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import java.io.File
import java.util.UUID

/** One press of the shutter: stops a recording, or starts the capture the current mode asks for. */
internal fun CameraVisionState.shutter() {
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
    when {
        mode == CameraUltimateMode.RAW_BURST -> captureRawBurst(token, folder)
        mode in setOf(CameraUltimateMode.FUSION, CameraUltimateMode.HDR_BRACKET, CameraUltimateMode.ASTRO, CameraUltimateMode.FOCUS_STACK) -> captureFusion(token, folder)
        mode.isVideo -> startRecording(token, folder)
        else -> takePhoto(token, folder)
    }
}

/** Three RAW and JPEG pairs. Nothing is kept unless every pair arrived. */
private fun CameraVisionState.captureRawBurst(token: Any, folder: File) {
    val photo = capture ?: return
    busy = true
    fusionFrames = 0
    fusionJob = scope.launch {
        val frames = mutableListOf<File>()
        var retain = false
        try {
            require(folder.usableSpace >= 512L*1024*1024) { "Not enough storage." }
            val power = context.getSystemService(android.os.PowerManager::class.java)
            photo.targetRotation = view?.display?.rotation ?: Surface.ROTATION_0
            repeat(3) {
                check(opened && session === token && streaming) { "Camera session ended." }
                check(power.currentThermalStatus < android.os.PowerManager.THERMAL_STATUS_SEVERE) { "The device is too hot." }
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
}

/** Several frames merged into one; the best single frame stays available for comparison. */
private fun CameraVisionState.captureFusion(token: Any, folder: File) {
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
                check(opened && session === token && streaming) { "Camera session ended." }
                check(power.currentThermalStatus < android.os.PowerManager.THERMAL_STATUS_SEVERE) { "The device is too hot." }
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
            check(opened && session === token) { "Camera session ended." }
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
}

private fun CameraVisionState.startRecording(token: Any, folder: File) {
    val file = File(folder, "aksara-${UUID.randomUUID()}.mp4")
    busy = true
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
                    fail("CameraX video", IllegalStateException("Recording failed (${event.error})."))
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
}

private fun CameraVisionState.takePhoto(token: Any, folder: File) {
    val file = File(folder, "aksara-${UUID.randomUUID()}." + if (mode == CameraUltimateMode.RAW) "dng" else "jpg")
    busy = true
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

/** The shutter button, with the countdown when a timer is set. */
internal fun CameraVisionState.triggerShutter() {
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
