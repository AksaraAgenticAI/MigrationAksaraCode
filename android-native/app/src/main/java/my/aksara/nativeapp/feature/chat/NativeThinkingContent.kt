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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

internal val thinkingModeIds=listOf("cahaya","adaptive","gelap")
internal fun thinkingModeLabel(mode:String)=when(mode){"cahaya"->"Quick Thinking";"gelap"->"Deep Reasoning";else->"Autonomous"}
internal fun thinkingModeIcon(mode:String)=when(mode){"cahaya"->"sun";"gelap"->"moon";else->"person-outline"}


@Composable internal fun NativeThinkingContent(state:ChatState,onMode:(String)->Unit){
    ThinkingModeSelector(state.mode,!state.busy,onMode)
}

@Composable internal fun ThinkingModeSelector(mode:String,enabled:Boolean=true,onMode:(String)->Unit){
    val haptic=LocalHapticFeedback.current
    val active=thinkingModeIds.indexOf(mode).takeIf{it>=0}?:1
    fun select(index:Int){
        if(enabled && index!=active){
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onMode(thinkingModeIds[index])
        }
    }
    Column(Modifier.fillMaxWidth().semantics{contentDescription="Thinking Mode"},verticalArrangement=Arrangement.spacedBy(5.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            thinkingModeIds.forEachIndexed{index,id->
                val tint=aksaraMotionColor(if(active==index)uiAccent() else AksaraColors.muted)
                Column(Modifier.weight(1f).aksaraMotionClick(enabled=enabled,hapticFeedback=false){select(index)}.semantics{selected=active==index}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Box(Modifier.size(42.dp).background(Brush.radialGradient(listOf(tint.copy(alpha=if(active==index).22f else 0f),Color.Transparent)),CircleShape),contentAlignment=Alignment.Center){
                        AksaraIcon(thinkingModeIcon(id),Modifier.size(32.dp),tint)
                    }
                    Text(thinkingModeLabel(id),style=AksaraTypography.style(12f,16f,650,tint),textAlign=TextAlign.Center)

                }
            }
        }
    }
}

/** Text-only entry; the provider identity and processing engine are unchanged. */
@Composable internal fun ComposerThinkingLabel(mode:String,processing:Boolean,onClick:()->Unit){
    Box(Modifier.height(40.dp).widthIn(max=124.dp).aksaraBouncyClick(onClick=onClick).semantics{
        contentDescription="Thinking Mode";stateDescription=thinkingModeLabel(mode)+if(processing)" · Memproses" else " · Sedia";testTag="thinking-glass-button"
    }.padding(horizontal=3.dp),contentAlignment=Alignment.CenterStart){
        AksaraText(thinkingModeLabel(mode),size=11f,weight=600,color=AksaraUnifiedGlass.primary)
    }
}

/** Two distinct glass panels, sharing the existing provider configuration and modal focus. */
@Composable internal fun ComposerThinkingPopover(
    state:ChatState,onRefresh:()->Unit,onDismiss:()->Unit,onMode:(String)->Unit,
    modifier:Modifier=Modifier,closing:Boolean=false,onHybridInfo:(()->Unit)?=null
){
    var expandedId by remember { mutableStateOf("") }
    fun back(){if(expandedId.isNotBlank())expandedId=AdaptiveMenuRoutes.parent(expandedId) else onDismiss()}
    androidx.activity.compose.BackHandler { if(!closing)back() }
    Column(modifier.aksaraAttachmentEntrance(closing,.5f),
        verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(expandedId.isBlank()){
            AksaraGlassSurface(Modifier.fillMaxWidth().testTag("thinking-mode-panel"),radius=20.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
                Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    AksaraText("Thinking Mode",Modifier.align(Alignment.CenterHorizontally),size=13f,weight=650)
                    ThinkingModeSelector(state.mode,!state.busy,onMode)
                }
            }
        }
        AksaraGlassSurface(Modifier.fillMaxWidth().weight(1f,fill=false).testTag("thinking-provider-panel"),radius=20.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
            Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(expandedId.isNotBlank()){
                    AksaraDialogHeader(AdaptiveMenuRoutes.title(expandedId)?: "Hybrid",onBack={back()})
                }
                AdaptiveAccessContent(state,onRefresh,expandedId,{expandedId=it},overviewScrollable=true,onHybridInfo=onHybridInfo)
            }
        }
    }
}
