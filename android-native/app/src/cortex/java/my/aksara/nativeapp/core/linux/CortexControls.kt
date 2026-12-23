package my.aksara.nativeapp.core.linux

import androidx.compose.foundation.*
import androidx.compose.ui.semantics.contentDescription
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

@Composable
internal fun CortexModal(title:String,onClose:()->Unit,runtimeEmpty:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    val preferred = if(runtimeEmpty) androidx.compose.ui.unit.Dp.Unspecified else when(title) {
        "Settings","System Monitor","About Cortex" -> androidx.compose.ui.unit.Dp.Unspecified
        "SSH" -> androidx.compose.ui.unit.Dp.Unspecified
        "Tutorial Library" -> 620.dp
        "Cortex HUB" -> 310.dp
        "Account","Keyboard","Ubuntu","OpenCode","Hermes","Report a Problem","Smart Clipboard","Diagnostic","Monitor Runtime","Dependency Inventory","Runtime Event Journal" -> 530.dp
        "Privacy" -> 530.dp
        "Storage" -> 515.dp
        "Packages","Doctor" -> 530.dp
        "Runtime","GitHub","Saved Output" -> 445.dp
        else -> 260.dp
    }
    AksaraGlassModal(onClose=onClose,preferredHeight=preferred,border=Color.Transparent,bottomAligned=title=="SSH"&&LocalFluidityIme.current,imeAware=title=="SSH",refinedWallpaperOptics=title in setOf("Settings","Cortex HUB","Tutorial Library","Smart Clipboard","About Cortex"),sound=true) {
        val compact=runtimeEmpty || title in setOf("Settings","System Monitor","About Cortex") || title=="SSH"
        Column((if(compact)Modifier.fillMaxWidth() else Modifier.fillMaxSize()).padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.modalContentGap)) {
            AksaraDialogHeader(if(title=="Doctor")"Cortex Doctor" else if(title=="Runtime")"Cortex Runtime" else if(title=="About Cortex")uiLabel("About","Tentang") else title,onClose,size=19f)
            // Tutorial Library owns a bounded LazyColumn; Smart Clipboard keeps its own scroll behavior.
            val bodyModifier=if(runtimeEmpty) Modifier.fillMaxWidth() else when(title) {
                "System Monitor","Settings","About Cortex" -> Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState())
                "Cortex HUB" -> Modifier.weight(1f,fill=false)
                "Tutorial Library" -> Modifier.weight(1f).fillMaxWidth()
                "SSH" -> Modifier.weight(1f,fill=false).fillMaxWidth()
                "Smart Clipboard" -> Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())
                else -> Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())
            }
            Column(bodyModifier,verticalArrangement=Arrangement.spacedBy(if(title=="System Monitor") 4.dp else 7.dp),content=content)
        }
    }
}

@Composable
internal fun CortexModalAction(label:String,icon:String,onClick:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick),radius=13.dp,blur=4.dp,brush=GlassGradient,border=Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            AksaraIcon(icon,Modifier.size(17.dp),AksaraUnifiedGlass.primary,navigationInk=icon in setOf("opencode","hermes-agent"),directAsset=icon in setOf("opencode","hermes-agent"))
            Text(label,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=12.sp,fontFamily=FluidityTypography.body,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)),modifier=Modifier.weight(1f))
        }
    }
}

@Composable
internal fun CortexMeter(label:String,value:Float?) {
    Row(Modifier.fillMaxWidth()) {
        AksaraText(label,Modifier.weight(1f),size=12f,color=uiTextColor(AksaraUnifiedGlass.primary))
        AksaraText(value?.let { "${(it*100).toInt()}%" } ?: "N/A",size=12f,color=uiAccent())
    }
    if(value!=null) LinearProgressIndicator(progress={value},modifier=Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f),drawStopIndicator={})
}

@Composable
internal fun CortexStatusLine(label:String,value:String,color:Color=AksaraUnifiedGlass.primary) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        AksaraText(label,Modifier.weight(1f),size=12f,color=uiTextColor(AksaraUnifiedGlass.secondary))
        AksaraText(value,size=12f,color=uiTextColor(color),maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CortexSearchField(value:String,onChange:(String)->Unit) {
    AksaraGlobalSearchField(
        value=value,
        onValueChange=onChange,
        modifier=Modifier.fillMaxWidth(),
        contentDescription=uiLabel("Search Cortex","Carian Cortex"),
        maxLength=120
    )
}

@Composable
internal fun CortexRuntimeRequired(runtime:String,onRuntimeSetup:()->Unit){
    val label=when(runtime){
        "Setup"->uiLabel("Install Ubuntu","Pasang Ubuntu")
        "Error"->uiLabel("Repair Runtime","Baiki Runtime")
        "Stopped"->uiLabel("Start Runtime","Mulakan Runtime")
        "Installing"->uiLabel("View Installation","Lihat Pemasangan")
        else->uiLabel("View Runtime","Lihat Runtime")
    }
    CortexModalAction(label,if(runtime=="Setup")"download" else "refresh",onRuntimeSetup)
}

@Composable
internal fun CortexDoctorControl(title:String,action:String,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick(onClick=onClick).padding(vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        AksaraText(title,Modifier.weight(1f),size=13f,weight=500)
        AksaraText(action,size=12f,weight=600,color=AksaraUnifiedGlass.primary)
    }
}

/** Refresh local inventory on foreground return, including Android permission screens. */
@Composable
internal fun CortexResumeTick():Int {
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_RESUME) tick++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return tick
}
