package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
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
    Row(Modifier.fillMaxWidth().heightIn(min=40.dp).padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        AksaraButton("Cancel",onCancel,height=36.dp)
        AksaraIcon(if(kind=="microphone")"mic" else "headphones",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
        if(kind=="microphone") VoiceIdleWaveform(Modifier.weight(1f).height(20.dp))
        else AksaraText("Listening Mode",Modifier.weight(1f),size=13f)
        AksaraButton(if(kind=="microphone")"Done" else "Off",onCancel,height=36.dp)
    }
}

/** Zero-amplitude baseline until PR2 supplies real audio levels. */
@Composable private fun VoiceIdleWaveform(modifier:Modifier){
    val ink=AksaraUnifiedGlass.secondary
    Canvas(modifier){drawLine(ink,Offset(0f,center.y),Offset(size.width,center.y),strokeWidth=1.dp.toPx(),cap=StrokeCap.Round)}
}

@Composable internal fun VoiceDetailFoundation(notes:Boolean,onClose:()->Unit){
    var reversed by remember { mutableStateOf(false) }
    var languagePicker by remember { mutableStateOf(0) }
    AksaraGlassModal(onClose=onClose,preferredHeight=Dp.Unspecified,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(12.dp)){
            AksaraDialogHeader(if(notes)"Voice Notes" else "Live Translation",onClose)
            Column(Modifier.fillMaxWidth().heightIn(max=400.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
            if(notes){
                AksaraText("00:00",size=30f,weight=600)
                VoiceIdleWaveform(Modifier.fillMaxWidth().height(24.dp))
                AksaraText("Transcript",size=14f,weight=550)
                Spacer(Modifier.height(56.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraButton("Record",{},Modifier.weight(1f),height=40.dp,enabled=false)
                    AksaraButton("Pause",{},Modifier.weight(1f),height=40.dp,enabled=false)
                    AksaraButton("Stop",{},Modifier.weight(1f),height=40.dp,enabled=false)
                }
                AksaraButton("Save",{},Modifier.fillMaxWidth(),height=40.dp,enabled=false)
                AksaraButton("Send to Chat",{},Modifier.fillMaxWidth(),height=40.dp,enabled=false)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    AksaraButton("Summary",{},Modifier.weight(1f),height=36.dp,enabled=false)
                    AksaraButton("Key Points",{},Modifier.weight(1f),height=36.dp,enabled=false)
                    AksaraButton("History",{},Modifier.weight(1f),height=36.dp,enabled=false)
                }
            }else{
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                        AksaraButton(if(reversed)"English" else "Malay",{languagePicker=if(languagePicker==1)0 else 1},Modifier.fillMaxWidth(),height=40.dp)
                    }
                    AksaraButton("",{reversed=!reversed;languagePicker=0},Modifier.width(44.dp).semantics{contentDescription="Swap languages"},icon="repeat",height=44.dp)
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                        AksaraButton(if(reversed)"Malay" else "English",{languagePicker=if(languagePicker==2)0 else 2},Modifier.fillMaxWidth(),height=40.dp)
                    }
                }
                if(languagePicker!=0)AksaraGlobalSelector(listOf("Malay","English"),if((languagePicker==1)==reversed)"English" else "Malay"){choice->
                    reversed=if(languagePicker==1)choice=="English" else choice=="Malay";languagePicker=0
                }
                AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
                    AksaraText("Original",Modifier.padding(12.dp),size=13f,weight=550)
                }
                AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=72.dp),radius=14.dp,border=Color.Transparent){
                    AksaraText("Translation",Modifier.padding(12.dp),size=13f,weight=550)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    AksaraButton(if(reversed)"English" else "Malay",{},Modifier.weight(1f),icon="mic",height=40.dp,enabled=false)
                    AksaraButton(if(reversed)"Malay" else "English",{},Modifier.weight(1f),icon="mic",height=40.dp,enabled=false)
                }
                AksaraButton("Read Aloud",{},Modifier.fillMaxWidth(),height=36.dp,enabled=false)
                AksaraButton("Auto Conversation",{},Modifier.fillMaxWidth(),height=36.dp,enabled=false)
            }
            }
        }
    }
}
