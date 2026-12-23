@file:OptIn(ExperimentalSessionConfig::class, ExperimentalHighSpeedVideo::class)

package my.aksara.nativeapp.feature.chat

import androidx.camera.core.ExperimentalSessionConfig
import android.content.Context
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.DynamicRange
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.CameraEffect
import androidx.camera.media3.effect.Media3Effect
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.repeatOnLifecycle
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import my.aksara.nativeapp.core.design.*
import java.util.concurrent.Executors

internal suspend fun <T> ListenableFuture<T>.awaitCamera(context: Context): T =
    suspendCancellableCoroutine { continuation ->
        addListener({
            try { if (continuation.isActive) continuation.resume(get()) }
            catch (error: Exception) { if (continuation.isActive) continuation.resumeWithException(error) }
        }, ContextCompat.getMainExecutor(context))
    }

/**
 * Binds CameraX for the current mode while the screen is started. Only use cases owned by this screen are bound and
 * released; other camera clients are never touched.
 */
internal suspend fun CameraVisionState.runSession(previewView: PreviewView) {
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
            if (session === token) onStream(it == PreviewView.StreamState.STREAMING)
        }
        val stateObserver = Observer<CameraState> {
            if (session === token && it.error != null) {
                streaming = false
                failConnection("CameraX state", IllegalStateException("CameraX ${it.error?.code}"))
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
                else -> kotlin.error("This device has no camera.")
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
                if (error == null) failConnection("CameraX stream timeout", IllegalStateException("Preview is not active yet."))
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

internal fun CameraVisionState.configurePro(ae: Boolean, focus: Boolean, wb: Int?) {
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
internal fun CameraVisionState.setZoom(value: Float) {
    val c = camera ?: return
    val z = c.cameraInfo.zoomState.value ?: return
    val target = value.coerceIn(z.minZoomRatio, z.maxZoomRatio)
    zoom = target
    c.cameraControl.setZoomRatio(target)
}

internal fun CameraVisionState.focusAt(pos:Offset,lock:Boolean){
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

private fun meterClose(meter: CameraLiveMeter?) { runCatching { meter?.close() } }
