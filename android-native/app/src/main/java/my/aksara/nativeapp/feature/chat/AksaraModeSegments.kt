package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

@Composable
internal fun AksaraModeSegments(labels:List<String>,selected:String,enabled:Boolean,onSelect:(String)->Unit){
    require(labels.isNotEmpty())
    val animated=aksaraMotionAllowed()
    BoxWithConstraints(Modifier.fillMaxWidth().height(40.dp)){
        val slot=maxWidth/labels.size
        val position by animateDpAsState(
            slot*labels.indexOf(selected).coerceAtLeast(0),
            animationSpec=if(animated) spring(dampingRatio=.85f,stiffness=600f) else snap(),
            label="provider access selection")
        Box(Modifier.offset(x=position).width(slot).fillMaxHeight().padding(2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AksaraUnifiedGlass.primary.copy(alpha=.14f)))
        Row(Modifier.fillMaxSize()){
            labels.forEach{label->
                Box(Modifier.weight(1f).fillMaxHeight().aksaraMotionClick(enabled=enabled,selected=selected==label){onSelect(label)},contentAlignment=Alignment.Center){
                    AksaraText(label,size=12f,weight=if(selected==label)700 else 500)
                }
            }
        }
    }
}
