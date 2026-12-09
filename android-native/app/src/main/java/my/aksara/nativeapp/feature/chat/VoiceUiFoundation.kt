package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** PR1 presentation only. PR2 must bind permission, audio state and real callbacks.
 * No recorder, synthesized transcript, playback or network call is started by these surfaces. */
@Composable internal fun VoiceComposerFoundation(kind:String,onCancel:()->Unit){
    Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton("Cancel",onCancel,height=36.dp)
        AksaraIcon(if(kind=="microphone")"mic" else "headphones",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
        AksaraText(if(kind=="microphone")"Microphone" else "Listening Mode",Modifier.weight(1f),size=13f)
        AksaraButton(if(kind=="microphone")"Done" else "Off",{},height=36.dp,enabled=false)
    }
}

@Composable internal fun VoiceDetailFoundation(notes:Boolean,onClose:()->Unit){
    var reversed by remember { mutableStateOf(false) }
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraDialogHeader(if(notes)"Voice Notes" else "Live Translation",onClose)
            if(notes){
                AksaraText("00:00",size=30f,weight=600)
                AksaraText("Transcript",size=14f,weight=550)
                Spacer(Modifier.height(56.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraButton("Record",{},Modifier.weight(1f),height=40.dp,enabled=false)
                    AksaraButton("Pause",{},Modifier.weight(1f),height=40.dp,enabled=false)
                }
                AksaraButton("Save",{},Modifier.fillMaxWidth(),height=40.dp,enabled=false)
                AksaraButton("Send to Chat",{},Modifier.fillMaxWidth(),height=40.dp,enabled=false)
            }else{
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraText(if(reversed)"English" else "Malay",Modifier.weight(1f),size=14f)
                    AksaraButton("Swap",{reversed=!reversed},height=36.dp)
                    AksaraText(if(reversed)"Malay" else "English",Modifier.weight(1f),size=14f)
                }
                Spacer(Modifier.height(56.dp))
                AksaraButton("Microphone",{},Modifier.fillMaxWidth(),height=40.dp,enabled=false)
            }
        }
    }
}
