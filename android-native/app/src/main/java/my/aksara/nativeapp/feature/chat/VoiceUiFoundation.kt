package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*

/** Gesture state is UI-only; PR2 supplies the recording/send callbacks. */
internal class VoiceHoldGesture(private val cancelDistance:Float){
    private var offset=0f
    var holding=false;private set
    var cancelled=false;private set
    fun start(){offset=0f;holding=true;cancelled=false}
    fun drag(dx:Float){if(holding&&!cancelled){offset+=dx;if(offset<=-cancelDistance)cancelled=true}}
    fun finish():Boolean{val send=holding&&!cancelled;holding=false;cancelled=false;offset=0f;return send}
    fun cancel(){holding=false;cancelled=false;offset=0f}
}

/** PR1 presentation only. PR2 must bind permission, audio state and real callbacks.
 * No recorder, synthesized transcript, playback or network call is started by these surfaces. */
@Composable internal fun VoiceComposerFoundation(kind:String,onCancel:()->Unit){
    var holding by remember{mutableStateOf(false)}
    var cancelling by remember{mutableStateOf(false)}
    Row(Modifier.fillMaxWidth().heightIn(min=40.dp).padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton("Cancel",onCancel,height=36.dp)
        AksaraText(if(kind=="microphone")when{cancelling->"Cancel";holding->"Slide to Cancel";else->"Hold to Send"} else "Listening Mode",Modifier.weight(1f),size=13f)
        if(kind=="microphone") Box(Modifier.size(40.dp).semantics{contentDescription="Hold to Send"}.pointerInput(Unit){
            val gesture=VoiceHoldGesture(72.dp.toPx())
            detectDragGesturesAfterLongPress(onDragStart={gesture.start();holding=true;cancelling=false},onDragEnd={gesture.finish();holding=false;cancelling=false},onDragCancel={gesture.cancel();holding=false;cancelling=false}){change,amount->
                change.consume();gesture.drag(amount.x);cancelling=gesture.cancelled
            }
        },contentAlignment=Alignment.Center){AksaraIcon("mic",Modifier.size(21.dp),AksaraUnifiedGlass.primary)}
        else AksaraIcon("headphones",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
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
