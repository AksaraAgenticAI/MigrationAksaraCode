package my.aksara.nativeapp.feature.chat

import androidx.media3.common.Effect
import androidx.camera.video.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import my.aksara.nativeapp.core.design.*

/** Live video effects, depth and the automatic selfie, which follow the camera state. */
@Composable
internal fun CameraVisionState.LiveEffects() {
    LaunchedEffect(focusSequence) {
        if (focusPoint != null && !focusLocked) { delay(1800); focusPoint = null }
    }
    LaunchedEffect(camera, mode, front) {
        focusJob?.cancel(); focusPoint = null; focusResult = null;focusLocked=false
    }
    SideEffect {
        focusDemand.set(liveCinematic)
        smoothDemand.set(liveBeautySmooth); lightDemand.set(liveBeautyLight)
        faceDemand.set(directorEnabled || beautyRequested)
    }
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
    LaunchedEffect(view, filter, filterMode) {
        view?.let { (if(filterMode) filter else CameraLiveFilter.ORIGINAL).applyPreview(it) }
    }
}

/** Follows a recording or selfie that depends on live analysis. */
@Composable
internal fun CameraVisionState.CaptureWatchers() {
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
}
