package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

internal class WorkspaceNavigation(val navigate:(Int)->Unit) {
    var requestedSlot by mutableStateOf<String?>(null)
        private set
    fun today()=navigate(0)
    fun chat()=navigate(1)
    fun linux(slot:String?=null) { requestedSlot=slot; navigate(2) }
    fun consumeSlot(){requestedSlot=null}
}
internal val LocalWorkspaceNavigation=staticCompositionLocalOf<WorkspaceNavigation?>{null}

@Composable internal fun AksaraWorkspaceSwitch(linux:Boolean,modifier:Modifier=Modifier) {
    val navigation=LocalWorkspaceNavigation.current
    AksaraGlassSurface(modifier.height(40.dp),radius=999.dp,blur=1.dp,role=LiquidGlassRole.Floating,border=Color.Transparent,refractionScale=.35f) {
        Row(Modifier.fillMaxSize().padding(3.dp),verticalAlignment=Alignment.CenterVertically) {
            listOf("Chat","Linux").forEachIndexed { index,label ->
                val selected=(index==1)==linux
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .background(if(selected)AksaraUnifiedGlass.primary.copy(alpha=.15f) else Color.Transparent)
                    .selectable(selected=selected,role=Role.Tab,onClick={
                        if(index==0)navigation?.chat() else if(!linux)navigation?.linux()
                    }),contentAlignment=Alignment.Center) {
                    AksaraText(label,size=12f,weight=500,color=if(selected)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
}

@Composable internal fun WorkspaceHeaderIcon(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    Box(modifier.size(40.dp).clip(CircleShape).aksaraBouncyClick(onClick=onClick)
        .semantics{contentDescription=label},contentAlignment=Alignment.Center) {
        AksaraIcon(icon,Modifier.size(20.dp),AksaraUnifiedGlass.primary)
    }
}
