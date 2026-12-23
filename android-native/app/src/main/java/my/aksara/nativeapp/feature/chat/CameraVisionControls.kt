package my.aksara.nativeapp.feature.chat

import androidx.camera.core.Camera
import androidx.camera.video.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collect
import my.aksara.nativeapp.core.design.*

@Composable
internal fun CameraVisionSwitch(checked:Boolean,onCheckedChange:(Boolean)->Unit,enabled:Boolean){
    androidx.compose.material3.Switch(checked=checked,onCheckedChange=onCheckedChange,enabled=enabled,
        colors=androidx.compose.material3.SwitchDefaults.colors(checkedThumbColor=Color.White,checkedTrackColor=Color.White.copy(alpha=.40f),uncheckedThumbColor=Color.White.copy(alpha=.72f),uncheckedTrackColor=Color.Black.copy(alpha=.35f),uncheckedBorderColor=Color.White.copy(alpha=.35f),checkedBorderColor=Color.Transparent))
}

@Composable
internal fun CameraStudioSlider(label:String,value:Float,range:ClosedFloatingPointRange<Float>,enabled:Boolean,onChange:(Float)->Unit){
    Text(cameraDisplayLabel(label)+" ${"%.2f".format(value)}",color=Color.White,fontSize=12.sp)
    CameraVisionSlider(value=value,onValueChange=onChange,valueRange=range,enabled=enabled)
}

@Composable
internal fun CameraVisionSlider(value:Float,onValueChange:(Float)->Unit,valueRange:ClosedFloatingPointRange<Float>,enabled:Boolean){
    Slider(value=value,onValueChange=onValueChange,valueRange=valueRange,enabled=enabled,
        modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp),
        colors=androidx.compose.material3.SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=Color.White,inactiveTrackColor=Color.White.copy(alpha=.25f),disabledThumbColor=Color.LightGray,disabledActiveTrackColor=Color.LightGray.copy(alpha=.45f),disabledInactiveTrackColor=Color.LightGray.copy(alpha=.2f)))
}

/** Compact ruler dial; native Slider owns touch, keyboard and accessibility semantics. */
@Composable
internal fun CameraProDial(label:String,reading:String,value:Float,valueRange:ClosedFloatingPointRange<Float>,enabled:Boolean,onValueChange:(Float)->Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=3.dp)
        .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
        .background(Color.Black.copy(alpha=.28f)).padding(horizontal=12.dp,vertical=4.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            Text(cameraDisplayLabel(label),color=Color.LightGray,fontSize=11.sp)
            Text(reading,color=Color.White,fontSize=12.sp,fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
        val span=valueRange.endInclusive-valueRange.start
        val fraction=if(span>0f)((value-valueRange.start)/span).coerceIn(0f,1f) else 0f
        Canvas(Modifier.fillMaxWidth().padding(horizontal=10.dp).height(14.dp)) {
            for(i in 0..24) {
                val x=size.width*i/24f
                val tall=i%4==0
                drawLine(Color.White.copy(alpha=if(tall).55f else .25f),Offset(x,size.height),Offset(x,if(tall)0f else size.height*.55f),strokeWidth=1.dp.toPx())
            }
            val x=size.width*fraction
            drawLine(Color.White,Offset(x,0f),Offset(x,size.height),strokeWidth=2.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
        }
        Slider(value=value.coerceIn(valueRange.start,valueRange.endInclusive),onValueChange=onValueChange,
            valueRange=valueRange,enabled=enabled,
            colors=androidx.compose.material3.SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=Color.White.copy(alpha=.78f),inactiveTrackColor=Color.White.copy(alpha=.20f)))
    }
}

/** Fixed-size pages keep the active mode on the optical centre of the shutter. */
@Composable
internal fun CameraModeRail(modes:List<CameraUltimateMode>,mode:CameraUltimateMode,enabled:Boolean,modifier:Modifier=Modifier,onSelect:(CameraUltimateMode)->Unit) {
    if(modes.isEmpty()) return
    val animate=aksaraMotionAllowed()
    val latestMode by rememberUpdatedState(mode)
    val latestSelect by rememberUpdatedState(onSelect)
    val latestEnabled by rememberUpdatedState(enabled)
    key(modes) {
        val pager=rememberPagerState(initialPage=modes.indexOf(mode).coerceAtLeast(0),pageCount={modes.size})
        LaunchedEffect(mode,modes) {
            val index=modes.indexOf(mode)
            if(index>=0 && pager.settledPage!=index) {
                if(animate) pager.animateScrollToPage(index,animationSpec=androidx.compose.animation.core.spring(dampingRatio=.88f,stiffness=650f))
                else pager.scrollToPage(index)
            }
        }
        LaunchedEffect(pager,modes) {
            snapshotFlow { pager.settledPage }.drop(1).collect { index ->
                val item=modes.getOrNull(index)
                if(item!=null && item!=latestMode && latestEnabled) latestSelect(item)
            }
        }
        BoxWithConstraints(modifier.height(48.dp)) {
            val pageWidth=if(modes.size>=3)maxWidth/3 else maxWidth
            HorizontalPager(state=pager,pageSize=PageSize.Fixed(pageWidth),contentPadding=PaddingValues(horizontal=(maxWidth-pageWidth)/2),
                userScrollEnabled=enabled,modifier=Modifier.fillMaxSize()) { index ->
                val item=modes[index]
                Box(Modifier.fillMaxSize().aksaraBouncyClick(enabled=enabled){onSelect(item)},contentAlignment=Alignment.Center) {
                    Text(cameraDisplayLabel(item.label),color=if(item==mode)Color.White else Color.LightGray,
                        fontSize=12.sp,maxLines=1,softWrap=false,
                        fontWeight=if(item==mode)androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal)
                    if(item==mode) Box(Modifier.align(Alignment.BottomCenter).padding(bottom=5.dp).size(18.dp,2.dp).background(Color.White,CircleShape))
                }
            }
        }
    }
}

@Composable
internal fun CameraMoreGrid(modes:List<CameraUltimateMode>,selected:CameraUltimateMode,enabled:Boolean,onSelect:(CameraUltimateMode)->Unit) {
    CameraGlassChrome(Modifier.fillMaxWidth().padding(horizontal=12.dp),radius=20.dp) {
    Column(Modifier.fillMaxWidth().heightIn(max=220.dp).verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        modes.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                row.forEach { item ->
                    Box(Modifier.weight(1f).height(66.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .background(if(item==selected)Color.White.copy(alpha=.18f) else Color.White.copy(alpha=.06f))
                        .aksaraBouncyClick(enabled=enabled){onSelect(item)},contentAlignment=Alignment.Center) {
                        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            val icon=when {
                                item.isVideo -> "video"
                                item==CameraUltimateMode.SEARCH -> "search"
                                item==CameraUltimateMode.TEXT || item==CameraUltimateMode.SCAN -> "document-intelligence"
                                else -> "camera"
                            }
                            AksaraIcon(icon,Modifier.size(21.dp),Color.White)
                            Text(cameraDisplayLabel(item.label),color=Color.White,fontSize=11.sp,maxLines=1)
                        }
                    }
                }
                repeat(3-row.size){Spacer(Modifier.weight(1f))}
            }
        }
    }
    }
}

@Composable
internal fun CameraTextControl(label:String,action:()->Unit,modifier:Modifier=Modifier,enabled:Boolean=true){
    CameraGlassChrome(modifier.heightIn(min=40.dp).clickable(enabled=enabled,role=Role.Button,onClick=action),radius=16.dp){
        Text(label,modifier=Modifier.align(Alignment.Center).padding(horizontal=8.dp,vertical=8.dp),color=if(enabled)Color.White else Color.Gray,fontSize=12.sp)
    }
}
@Composable
internal fun CameraControl(icon: String, label: String, enabled: Boolean, action: () -> Unit) {
    val localizedLabel = cameraDisplayLabel(label)
    CameraGlassChrome(Modifier.size(40.dp)
        .clickable(enabled = enabled, role = Role.Button, onClick = action).semantics{contentDescription=localizedLabel},radius=999.dp) {
        // Live camera chrome keeps explicit contrast rather than adopting a wallpaper color.
        CompositionLocalProvider(LocalAksaraColorCustomization provides false){
            AksaraIcon(icon,Modifier.align(Alignment.Center).size(24.dp),if(enabled)Color.White else Color.Gray)
        }
    }
}


/** Camera control names are localized at presentation, never in mode IDs or prompts. */
@Composable internal fun cameraDisplayLabel(label:String):String=when(label){
    "Photo"->uiLabel("Photo","Foto")
    "Video"->uiLabel("Video","Video")
    "High Speed"->uiLabel("High Speed","Kelajuan tinggi")
    "Slow Motion"->uiLabel("Slow Motion","Gerak perlahan")
    "Portrait"->uiLabel("Portrait","Potret")
    "Night"->uiLabel("Night","Malam")
    "Fusion"->uiLabel("Fusion","Gabungan")
    "Focus Stack"->uiLabel("Focus Stack","Tindan fokus")
    "Vision"->uiLabel("Vision","Visi")
    "Text"->uiLabel("Text","Teks")
    "Scan"->uiLabel("Scan","Imbas")
    "Search"->uiLabel("Search","Cari")
    "Close"->uiLabel("Close","Tutup")
    "Settings"->uiLabel("Settings","Tetapan")
    "Timer"->uiLabel("Timer","Pemasa")
    "Flash"->uiLabel("Flash","Denyar")
    "Gallery"->uiLabel("Gallery","Galeri")
    "Switch camera"->uiLabel("Switch camera","Tukar kamera")
    "Exposure"->uiLabel("Exposure","Dedahan")
    "Contrast"->uiLabel("Contrast","Kontras")
    "Saturation"->uiLabel("Saturation","Ketepuan")
    "Warmth"->uiLabel("Warmth","Kehangatan")
    "Skin smoothing"->uiLabel("Skin smoothing","Melicinkan kulit")
    "Soft light"->uiLabel("Soft light","Cahaya lembut")
    "Selfie beauty"->uiLabel("Selfie beauty","Cantik swafoto")
    "Original"->uiLabel("Original","Asal")
    "Adjust"->uiLabel("Adjust","Laras")
    "Filters"->uiLabel("Filters","Penapis")
    "Beauty"->uiLabel("Beauty","Kecantikan")
    "Crop"->uiLabel("Crop","Pangkas")
    "Depth Off"->uiLabel("Depth Off","Kedalaman mati")
    else->label
}
