package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

data class MessageContextAction(val label:String,val icon:String,val run:()->Unit)

@Composable internal fun MessageContextDialog(actions:List<MessageContextAction>,onClose:()->Unit,onSelect:(MessageContextAction)->Unit){
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            actions.forEach{action->
                val ink=if(action.icon in setOf("trash","stop"))AksaraSemanticColour.error else AksaraUnifiedGlass.primary
                Row(Modifier.fillMaxWidth().height(45.dp).aksaraBouncyClick{onSelect(action)},
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    AksaraGlassSurface(Modifier.size(36.dp),radius=999.dp,shape=CircleShape,role=LiquidGlassRole.Row,border=Color.Transparent){
                        AksaraIcon(action.icon,Modifier.align(Alignment.Center).size(20.dp),ink)
                    }
                    AksaraText(when(action.label){"Stop"->uiLabel("Stop","Henti");"Listen"->uiLabel("Listen","Dengar");"Pause"->uiLabel("Pause","Jeda");"Continue"->uiLabel("Continue","Sambung");"Copy"->uiLabel("Copy","Salin");"Select text"->uiLabel("Select text","Pilih teks");"Edit"->uiLabel("Edit","Sunting");"Reuse"->uiLabel("Reuse","Guna semula");"Regenerate"->uiLabel("Regenerate","Jana semula");"Retry"->uiLabel("Retry","Cuba semula");"Details"->uiLabel("Details","Butiran");"Delete"->uiLabel("Delete","Padam");"Delete local copy"->uiLabel("Delete local copy","Padam salinan tempatan");else->if(action.label.startsWith("Speed "))uiLabel("Speed","Kelajuan")+" "+action.label.removePrefix("Speed ") else action.label},size=14f,line=18f,weight=500,color=ink)
                }
            }
        }
    }
}
