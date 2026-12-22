package my.aksara.nativeapp.feature.chat

import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import my.aksara.nativeapp.core.design.*

@Composable
internal fun CameraVisionState.Viewfinder(permitted: Boolean, onAllowCamera: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (permitted) {
            AndroidView(factory = { ctx -> PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                view = this
            } }, modifier = Modifier.fillMaxSize(), update = { if (view !== it) view = it },
                onRelease = { if (view === it) view = null })
            Box(Modifier.fillMaxSize()
                .pointerInput(camera, view) {
                    detectTapGestures(onTap={focusAt(it,false)},onLongPress={focusAt(it,true)})
                }.pointerInput(camera) {
                    detectTransformGestures { _, _, factor, _ -> setZoom(zoom * factor) }
                })
            focusPoint?.let { point ->
                 Canvas(Modifier.fillMaxSize()) {
                     val radius = 28.dp.toPx()
                     val tint = if (focusResult == false) Color.LightGray else Color.White
                     drawRect(tint, topLeft = Offset(point.x - radius, point.y - radius), size = Size(radius * 2, radius * 2), style = Stroke(1.5.dp.toPx()))
                     if (focusResult == true) drawCircle(tint, radius = 2.dp.toPx(), center = point)
                 }
             }
             if (grid) Canvas(Modifier.fillMaxSize()) {
                val line = Color.White.copy(alpha = 0.35f)
                for (i in 1..2) {
                    val x = size.width * i / 3
                    val y = size.height * i / 3
                    drawLine(line, androidx.compose.ui.geometry.Offset(x, 0f), androidx.compose.ui.geometry.Offset(x, size.height))
                    drawLine(line, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y))
                }
            }
            if (streaming && mode == CameraUltimateMode.VISION && liveObjectEnabled) {
                val labels = liveObjectLabels.joinToString("   ")
                Text(if (liveObjectUnavailable) "Objects unavailable" else labels.ifBlank { "Objects" }, color = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top=70.dp).background(Color.Black.copy(alpha = 0.65f),CircleShape).padding(8.dp))
            }
            if(focusLocked)Text(uiLabel("Focus lock","Kunci fokus"),color=Color.White,modifier=Modifier.align(Alignment.TopCenter).padding(top=108.dp).background(Color.Black.copy(alpha=.6f),CircleShape).padding(8.dp))
             if (streaming) liveQuality?.let { sample ->
                Text(if(smartSelfie)"Auto Selfie: "+CameraDirector.guidance(sample,directorFace,true) else if(directorEnabled)CameraDirector.guidance(sample,directorFace,front) else "Light ${sample.light}%   Detail ${sample.detail}%",
                    color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom=180.dp).background(Color.Black.copy(alpha = 0.65f), CircleShape).padding(8.dp))
            }
            if (countdown > 0) Text(countdown.toString(), color = Color.White, fontSize = 52.sp)
            if (mode in setOf(CameraUltimateMode.FUSION, CameraUltimateMode.HDR_BRACKET, CameraUltimateMode.ASTRO, CameraUltimateMode.FOCUS_STACK, CameraUltimateMode.RAW_BURST) && busy) Text("${mode.label} $fusionFrames/${if (mode == CameraUltimateMode.ASTRO) 5 else 3}", color = Color.White,
                modifier = Modifier.align(Alignment.TopCenter).padding(top=70.dp).background(Color.Black, CircleShape).padding(8.dp))
            if (!streaming && error == null) Text(uiLabel("Preparing camera","Menyediakan kamera"), color = Color.White)
            if (recording != null) Text("%02d:%02d".format(seconds / 60, seconds % 60),
                color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top=70.dp).background(Color(0xFFB00020), CircleShape).padding(8.dp))
        } else AksaraButton(uiLabel("Allow camera","Benarkan kamera"), onAllowCamera)
    }
}
