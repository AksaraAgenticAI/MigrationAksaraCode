package my.aksara.nativeapp.feature.chat

import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.camera.video.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.coroutines.resume
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.unit.Dp

/** Everything below the viewfinder: mode controls, the mode rail and the shutter row. */
@Composable
internal fun CameraVisionState.LiveControls(viewportHeight: Dp, galleryThumbnail: ImageBitmap?, onPick: () -> Unit, onRequestMicrophone: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.58f)))).padding(top=8.dp,bottom=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        Column(Modifier.fillMaxWidth().heightIn(max=viewportHeight*.40f).verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if (settingsOpen) CameraSettings()
            if (supportsFilters && filterMode && !settingsOpen) FilterPicker()
            if (mode == CameraUltimateMode.PRO || mode == CameraUltimateMode.RAW) ProControls()
            if (mode == CameraUltimateMode.VISION) VisionControls()
            if (streaming) ZoomControls()
            if (mode.isVideo) VideoControls(onRequestMicrophone)
        }
        ModePicker()
        ShutterRow(galleryThumbnail, onPick)
    }
}

@Composable
private fun CameraVisionState.CameraSettings() {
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

@Composable
private fun CameraVisionState.FilterPicker() {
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

@Composable
private fun CameraVisionState.ProControls() {
    val range = camera?.cameraInfo?.exposureState?.exposureCompensationRange
    if (cameraControls=="Pro" && !manualExposure && range != null && range.upper > range.lower) {
        CameraProDial("EV",exposure.toString(),value = exposure.toFloat(), onValueChange = {
            exposure = it.toInt().coerceIn(range.lower, range.upper)
            camera?.cameraControl?.setExposureCompensationIndex(exposure)
        }, valueRange = range.lower.toFloat()..range.upper.toFloat(), enabled = streaming && !busy)
    }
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

@Composable
private fun CameraVisionState.VisionControls() {
    AksaraButton(uiLabel("Spatial","Spatial"), {
        close()
        context.startActivity(android.content.Intent(context,CameraSpatialActivity::class.java))
    }, enabled = streaming && !busy && countdown == 0)
    AksaraButton(if (liveObjectEnabled) "Live objects On" else "Live objects Off", {
        liveObjectEnabled = !liveObjectEnabled
    },enabled = streaming && !busy)
}

@Composable
private fun CameraVisionState.ZoomControls() {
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

@Composable
private fun CameraVisionState.VideoControls(onRequestMicrophone: () -> Unit) {
    if (mode == CameraUltimateMode.VIDEO) LiveVideoControls()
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
        modifier = Modifier.clickable(enabled = !busy) { if (mic) mic = false else onRequestMicrophone() }.padding(8.dp))
}

@Composable
private fun CameraVisionState.LiveVideoControls() {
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

/** Only modes this lens supports are offered. */
@Composable
private fun CameraVisionState.ModePicker() {
    Box(Modifier.fillMaxWidth()) {
        val supportedModes = CameraUltimateMode.entries.filter { item ->
            (item.extension == null || item.extension in extensionAvailable) &&
                (!item.isHighSpeed || highSpeedAvailable) &&
                (item != CameraUltimateMode.HDR_BRACKET || bracketAvailable) &&
                (item != CameraUltimateMode.ASTRO || astroAvailable) &&
                (item != CameraUltimateMode.FOCUS_STACK || focusStackAvailable) &&
                (item != CameraUltimateMode.RAW || ImageCapture.OUTPUT_FORMAT_RAW in outputFormats) &&
                (item != CameraUltimateMode.RAW_BURST || ImageCapture.OUTPUT_FORMAT_RAW_JPEG in outputFormats) &&
                (item != CameraUltimateMode.ULTRA_HDR || ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR in outputFormats)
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
}

@Composable
private fun CameraVisionState.ShutterRow(galleryThumbnail: ImageBitmap?, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        val thumbnail = galleryThumbnail
        if(thumbnail==null) CameraControl("gallery", "Gallery", !busy && countdown == 0, onPick)
        else Box(Modifier.size(48.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .clickable(enabled=!busy&&countdown==0,role=Role.Button,onClickLabel="Gallery",onClick=onPick)) {
            Image(thumbnail,contentDescription=uiLabel("Gallery","Galeri"),modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        }
        Box(Modifier.size(76.dp).clip(CircleShape).border(3.dp, Color.White, CircleShape)
            .clickable(enabled = !stopping && (recording != null || (streaming && !busy)), role = Role.Button,
                onClickLabel = if (mode.isVideo) "Record" else "Capture", onClick = { triggerShutter() }),
            contentAlignment = Alignment.Center) {
            val red = mode.isVideo
            Box(Modifier.size(if (recording != null) 34.dp else 60.dp)
                .background(if (red) Color(0xFFE43D45) else Color.White,
                    if (recording != null) androidx.compose.foundation.shape.RoundedCornerShape(8.dp) else CircleShape))
        }
        CameraControl("camera-switch", "Switch camera", canSwitch && !busy && countdown == 0) { front = !front }
    }
}
