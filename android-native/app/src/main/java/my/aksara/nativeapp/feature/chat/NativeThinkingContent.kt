package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

internal val thinkingModeIds=listOf("cahaya","adaptive","gelap")
internal fun thinkingModeLabel(mode:String)=when(mode){"cahaya"->"Quick Thinking";"gelap"->"Deep Reasoning";else->"Autonomous"}
internal fun thinkingModeIcon(mode:String)=when(mode){"cahaya"->"sun";"gelap"->"moon";else->"person-outline"}
@Composable internal fun thinkingModeDescription(mode:String)=when(mode){
    "cahaya"->uiLabel("Fast and direct responses for everyday tasks.","Jawapan pantas dan terus untuk tugasan harian.")
    "gelap"->uiLabel("More thorough analysis for complex problems and detailed tasks.","Analisis lebih teliti untuk masalah kompleks dan tugasan terperinci.")
    else->uiLabel("Automatically adapts reasoning to the complexity of your request.","Menyesuaikan penaakulan secara automatik mengikut kerumitan permintaan.")
}


@Composable internal fun NativeThinkingContent(state:ChatState,onMode:(String)->Unit){
    ThinkingModeSelector(state.mode,!state.busy,onMode)
}

@Composable internal fun ThinkingModeSelector(mode:String,enabled:Boolean=true,onMode:(String)->Unit){
    val hapticView=LocalView.current
    val active=thinkingModeIds.indexOf(mode).takeIf{it>=0}?:1
    fun select(index:Int){
        if(enabled && index!=active){
            AksaraHaptics.play(hapticView,AksaraHapticEvent.SELECTION)
            onMode(thinkingModeIds[index])
        }
    }
    val modeDescription=uiLabel("Thinking Mode","Mod pemikiran")
    Column(Modifier.fillMaxWidth().semantics{contentDescription=modeDescription},verticalArrangement=Arrangement.spacedBy(5.dp)){
        thinkingModeIds.forEachIndexed{index,id->
            val tint=aksaraMotionColor(AksaraSemanticColour.status(thinkingModeLabel(id)))
            AksaraGlassSurface(Modifier.fillMaxWidth(),radius=13.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                Row(Modifier.fillMaxWidth().background(if(active==index)tint.copy(alpha=.10f) else Color.Transparent)
                    .aksaraMotionClick(enabled=enabled,hapticFeedback=false){select(index)}
                    .semantics{selected=active==index}.padding(horizontal=10.dp,vertical=11.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    AksaraIcon(thinkingModeIcon(id),Modifier.size(24.dp),tint)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        AksaraText(thinkingModeLabel(id),size=15f,line=19f,weight=650,color=AksaraUnifiedGlass.primary)
                        AksaraText(thinkingModeDescription(id),size=12f,line=16f,color=AksaraUnifiedGlass.secondary)
                    }
                }
            }
        }
    }
}

/** Text-only entry; the provider identity and processing engine are unchanged. */
@Composable internal fun ComposerThinkingLabel(mode:String,processing:Boolean,onClick:()->Unit){
    val modeDescription=uiLabel("Thinking Mode","Mod pemikiran")
    val modeState=thinkingModeLabel(mode)+if(processing)uiLabel(" · Processing"," · Memproses") else uiLabel(" · Ready"," · Sedia")
    Box(Modifier.height(40.dp).widthIn(max=124.dp).aksaraBouncyClick(onClick=onClick).semantics{
        contentDescription=modeDescription;stateDescription=modeState;testTag="thinking-glass-button"
    }.padding(horizontal=3.dp),contentAlignment=Alignment.CenterStart){
        AksaraText(thinkingModeLabel(mode),size=11f,weight=600,color=AksaraUnifiedGlass.primary)
    }
}

/** One glass panel, sharing provider configuration and global thinking selection. */
@Composable internal fun ComposerThinkingPopover(
    state:ChatState,onRefresh:()->Unit,onDismiss:()->Unit,onMode:(String)->Unit,
    modifier:Modifier=Modifier,closing:Boolean=false,onHybridInfo:(()->Unit)?=null
){
    var expandedId by remember { mutableStateOf("") }
    fun back(){if(expandedId.isNotBlank())expandedId=AdaptiveMenuRoutes.parent(expandedId) else onDismiss()}
    androidx.activity.compose.BackHandler { if(!closing)back() }
    Column(modifier.aksaraAttachmentEntrance(closing,.5f),
        verticalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraGlassSurface(Modifier.fillMaxWidth().weight(1f,fill=false).testTag("thinking-provider-panel"),radius=20.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(expandedId.isBlank()){
                    AksaraDialogHeader("Adaptive AI",onBack={back()})
                }else{
                    AksaraDialogHeader(AdaptiveMenuRoutes.title(expandedId)?: "Hybrid",onBack={back()})
                }
                AdaptiveAccessContent(state,onRefresh,expandedId,{expandedId=it},overviewScrollable=true,onHybridInfo=onHybridInfo,onMode=onMode)
            }
        }
    }
}
