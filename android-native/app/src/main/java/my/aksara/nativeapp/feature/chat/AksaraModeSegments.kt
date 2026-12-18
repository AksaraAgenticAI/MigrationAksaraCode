package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraModeSegments(labels:List<String>,selected:String,enabled:Boolean,onSelect:(String)->Unit)=
    AksaraGlobalSelector(labels,selected,enabled,onSelect=onSelect)

/** Shared selection behavior. Vertical presentation accommodates long labels. */
@Composable
internal fun AksaraGlobalSelector(labels:List<String>,selected:String,enabled:Boolean=true,vertical:Boolean=false,horizontalScroll:Boolean=false,optionEnabled:(String)->Boolean={true},onSelect:(String)->Unit){
    require(labels.isNotEmpty())
    val animated=aksaraMotionAllowed()
    if(vertical){
        val rowHeight=36.dp
        val position by animateDpAsState(rowHeight*labels.indexOf(selected).coerceAtLeast(0),animationSpec=if(animated)spring(dampingRatio=.85f,stiffness=600f) else snap(),label="global vertical selection")
        Box(Modifier.fillMaxWidth().height(rowHeight*labels.size)){
            if(selected in labels)Box(Modifier.offset(y=position).fillMaxWidth().height(rowHeight).padding(2.dp).clip(RoundedCornerShape(12.dp)).background(AksaraUnifiedGlass.primary.copy(alpha=.14f)))
            Column(Modifier.fillMaxSize()){
                labels.forEach{label->Box(Modifier.fillMaxWidth().height(rowHeight).aksaraMotionClick(enabled=enabled&&optionEnabled(label),selected=selected==label){onSelect(label)},contentAlignment=Alignment.Center){AksaraText(label,size=12f,weight=if(selected==label)700 else 500)}}
            }
        }
        return
    }
    if(horizontalScroll){
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(2.dp)){
            labels.forEach{label->Box(Modifier.width(116.dp).height(40.dp).aksaraGlobalSelectionRow(selected==label,enabled&&optionEnabled(label)){onSelect(label)},contentAlignment=Alignment.Center){AksaraText(label,size=12f,weight=if(selected==label)700 else 500)}}
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp)){
        val slot=maxWidth/labels.size
        val position by animateDpAsState(
            slot*labels.indexOf(selected).coerceAtLeast(0),
            animationSpec=if(animated) spring(dampingRatio=.85f,stiffness=600f) else snap(),
            label="global horizontal selection")
        if(selected in labels)Box(Modifier.offset(x=position).width(slot).fillMaxHeight().padding(2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AksaraUnifiedGlass.primary.copy(alpha=.14f)))
        Row(Modifier.fillMaxSize()){
            labels.forEach{label->
                Box(Modifier.weight(1f).fillMaxHeight().aksaraMotionClick(enabled=enabled&&optionEnabled(label),selected=selected==label){onSelect(label)},contentAlignment=Alignment.Center){
                    AksaraText(label,size=12f,weight=if(selected==label)700 else 500)
                }
            }
        }
    }
}

/** For rich or scrollable rows whose variable content cannot share a moving indicator. */
@Composable internal fun Modifier.aksaraGlobalSelectionRow(selected:Boolean,enabled:Boolean=true,onClick:()->Unit):Modifier =
    this.clip(RoundedCornerShape(12.dp)).background(AksaraUnifiedGlass.primary.copy(alpha=if(selected).14f else 0f)).aksaraMotionClick(enabled=enabled,selected=selected,onClick=onClick)

/** Compact settings presentation of the existing global selector. */
@Composable
internal fun AksaraCompactSelector(label:String,labels:List<String>,selected:String,enabled:Boolean=true,onSelect:(String)->Unit){
    require(labels.isNotEmpty())
    var expanded by remember(label){mutableStateOf(false)}
    LaunchedEffect(enabled){if(!enabled)expanded=false}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraText(label,Modifier.weight(1f),size=13f,weight=550)
            AksaraCompactControl(selected,enabled){expanded=!expanded}
        }
        if(expanded&&enabled)AksaraGlobalSelector(labels,selected,enabled=enabled,vertical=true){choice->
            expanded=false
            onSelect(choice)
        }
    }
}

@Composable
internal fun AksaraCompactControl(text:String,enabled:Boolean=true,onClick:()->Unit){
    AksaraGlassSurface(Modifier.width(156.dp).height(AksaraGlassTokens.controlHeight)
        .aksaraBouncyClick(enabled=enabled,onClick=onClick),
        radius=12.dp,role=LiquidGlassRole.Row,border=androidx.compose.ui.graphics.Color.Transparent){
        AksaraText(text,Modifier.align(Alignment.Center).padding(horizontal=8.dp),
            size=12f,line=14f,weight=600,maxLines=2,textAlign=androidx.compose.ui.text.style.TextAlign.Center,
            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
internal fun AksaraCompactAction(label:String,action:String,onClick:()->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraText(label,Modifier.weight(1f),size=13f,weight=550)
        AksaraCompactControl(action,onClick=onClick)
    }
}
