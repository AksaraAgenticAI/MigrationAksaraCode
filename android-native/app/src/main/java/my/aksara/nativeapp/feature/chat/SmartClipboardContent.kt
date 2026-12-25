package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** One presentation for Chat and Code. Pasting only changes the caller's draft. */
@Composable internal fun SmartClipboardContent(items:List<String>,target:String,onPaste:(String)->Unit,onClear:()->Unit){
    var confirmClear by remember{mutableStateOf(false)}
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            AksaraText(uiLabel("Select an item to paste into ","Pilih item untuk ditampal ke ")+target,Modifier.weight(1f),size=10f,color=AksaraUnifiedGlass.secondary)
            if(items.isNotEmpty())AksaraButton(uiLabel("Clear","Kosongkan"),{confirmClear=true},height=34.dp,size=10f)
        }
        if(confirmClear){
            AksaraText(uiLabel("Clear all clipboard items?","Kosongkan semua item papan klip?"),size=12f)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                AksaraButton(uiLabel("Cancel","Batal"),{confirmClear=false},Modifier.weight(1f),height=36.dp)
                AksaraButton(uiLabel("Confirm Clear","Sahkan Kosongkan"),{onClear();confirmClear=false},Modifier.weight(1f),height=36.dp)
            }
        }else if(items.isEmpty())AksaraText(uiLabel("Clipboard empty","Papan klip kosong"),size=12f,color=AksaraUnifiedGlass.secondary)
        else items.forEachIndexed{index,item->
            AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick{onPaste(item)},radius=12.dp,blur=2.dp,border=Color.Transparent){
                Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    AksaraText("Clipboard "+(index+1),size=10f,color=AksaraUnifiedGlass.secondary)
                    AksaraText(item,size=11f,maxLines=3)
                    AksaraText(uiLabel("Tap to paste · not sent","Tekan untuk tampal · belum dihantar"),size=10f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
}
