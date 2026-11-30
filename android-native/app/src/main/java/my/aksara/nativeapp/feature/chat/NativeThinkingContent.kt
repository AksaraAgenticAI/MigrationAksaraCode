package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import kotlin.math.roundToInt

internal val thinkingModeIds=listOf("cahaya","adaptive","gelap")
internal fun thinkingModeLabel(mode:String)=when(mode){"cahaya"->"Light";"gelap"->"Dark";else->"Adaptive"}
internal fun thinkingModeIcon(mode:String)=when(mode){"cahaya"->"sun";"gelap"->"moon";else->"person-outline"}
private val thinkingModePhrases=listOf("Clarity & Precision","Intuitive Intelligence","Depth & Reflection")

@Composable internal fun NativeThinkingContent(state:ChatState,onMode:(String)->Unit){
    ThinkingModeSelector(state.mode,!state.busy,onMode)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun ThinkingModeSelector(mode:String,enabled:Boolean=true,onMode:(String)->Unit){
    val haptic=LocalHapticFeedback.current
    val selectedIndex=thinkingModeIds.indexOf(mode).takeIf{it>=0}?:1
    var position by remember(mode){mutableFloatStateOf(selectedIndex.toFloat())}
    val active=position.roundToInt().coerceIn(0,2)
    fun select(index:Int){
        if(enabled){
            position=index.toFloat()
            if(index!=selectedIndex){haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove);onMode(thinkingModeIds[index])}
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            thinkingModeIds.forEachIndexed{index,id->
                val tint by animateColorAsState(if(active==index)AksaraColors.gold else AksaraColors.muted,animationSpec=spring(dampingRatio=.78f,stiffness=650f),label="Thinking selection")
                Column(Modifier.weight(1f).clickable(enabled=enabled){select(index)}.semantics{selected=active==index}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Box(Modifier.size(42.dp).background(Brush.radialGradient(listOf(tint.copy(alpha=if(active==index).22f else 0f),Color.Transparent)),CircleShape),contentAlignment=Alignment.Center){
                        AksaraIcon(thinkingModeIcon(id),Modifier.size(32.dp),tint)
                    }
                    Text(thinkingModeLabel(id),style=AksaraTypography.style(12f,16f,650,tint),textAlign=TextAlign.Center)
                    Text(thinkingModePhrases[index],Modifier.fillMaxWidth(),style=AksaraTypography.style(9f,12f,400,tint),textAlign=TextAlign.Center)
                }
            }
        }
        Slider(value=position,onValueChange={position=it},onValueChangeFinished={select(position.roundToInt().coerceIn(0,2))},valueRange=0f..2f,steps=1,enabled=enabled,modifier=Modifier.fillMaxWidth().semantics{contentDescription="Thinking Mode"},colors=SliderDefaults.colors(thumbColor=AksaraColors.gold,activeTrackColor=AksaraColors.gold,inactiveTrackColor=AksaraColors.muted.copy(alpha=.32f)),thumb={
            Box(Modifier.size(20.dp).background(if(enabled) AksaraColors.gold else AksaraColors.muted,CircleShape))
        })
    }
}
