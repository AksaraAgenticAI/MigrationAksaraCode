package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** Which match of a search the chat shows, with a step to the one before and after it. */
@Composable internal fun ChatFoundBar(found:ChatFound,onMove:(Int)->Unit,onClose:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp).height(40.dp).testTag("chat-found"),radius=999.dp,border=Color.Transparent) {
        Row(Modifier.fillMaxSize().padding(start=16.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically) {
            AksaraText(uiLabel("Result ${found.at+1} of ${found.ids.size}","Hasil ${found.at+1} daripada ${found.ids.size}"),Modifier.weight(1f),
                size=12f,line=16f,weight=550,color=AksaraUnifiedGlass.primary,maxLines=1)
            if(found.ids.size>1) {
                FoundStep("up",uiLabel("Previous result","Hasil sebelumnya"),found.at>0){onMove(found.at-1)}
                FoundStep("down",uiLabel("Next result","Hasil seterusnya"),found.at<found.ids.lastIndex){onMove(found.at+1)}
            }
            FoundStep("close",uiLabel("Close search","Tutup carian"),true,onClose)
        }
    }
}

@Composable private fun FoundStep(icon:String,label:String,enabled:Boolean,onClick:()->Unit) {
    Box(Modifier.size(36.dp).aksaraBouncyClick(enabled=enabled,onClick=onClick).semantics{contentDescription=label},contentAlignment=Alignment.Center) {
        AksaraIcon(icon,Modifier.size(15.dp),if(enabled)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.muted)
    }
}

/** A soft light behind the found message, without an edge. */
@Composable internal fun Modifier.foundLight(strength:()->Float):Modifier {
    val accent=uiAccent()
    return drawBehind {
        val light=strength()
        if(light>0f)drawRoundRect(accent.copy(alpha=.2f*light),cornerRadius=CornerRadius(20.dp.toPx()))
    }
}
