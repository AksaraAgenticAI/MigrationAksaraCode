package my.aksara.nativeapp.feature.voice

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import my.aksara.engine.voice.VoiceState
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.library.EditorialEnd

/** What the middle of the bar says in place of the sound, and null while the sound itself is seen. */
internal enum class VoiceBarWord { MUTED,PAUSED,RETRY,HOLD }
internal fun voiceBarWord(state:VoiceState):VoiceBarWord?=when{
    state.phase=="error"->VoiceBarWord.RETRY
    state.parked->VoiceBarWord.PAUSED
    !state.mic->VoiceBarWord.MUTED
    state.phase=="paused"->VoiceBarWord.PAUSED
    state.pushToTalk&&!state.talkHeld&&state.phase!="speaking"->VoiceBarWord.HOLD
    else->null
}

/**
 * Settings, the sound, and the microphone, which is red while it is muted (owner decision 2027-01-02). Stop in the
 * Dynamic Island ends the conversation.
 */
@Composable internal fun VoiceBar(state:VoiceState,level:()->Float,motion:Boolean,preview:Boolean,settingsOpen:Boolean,
    onSettings:()->Unit,onMic:()->Unit,onTalkHeld:(Boolean)->Unit,modifier:Modifier=Modifier){
    val word=if(preview)null else voiceBarWord(state)
    val ink=AksaraUnifiedGlass.primary
    val settings=uiLabel("Voice settings","Tetapan suara")
    val resume=when(word){
        VoiceBarWord.RETRY->uiLabel("Try again","Cuba lagi")
        VoiceBarWord.PAUSED->uiLabel("Continue","Sambung")
        else->null
    }
    val micLabel=resume?:if(state.mic)uiLabel("Mute microphone","Tutup mikrofon") else uiLabel("Unmute microphone","Buka mikrofon")
    val pillLabel=resume?:if(state.mic&&state.pushToTalk)uiLabel("Hold to speak","Tekan dan tahan untuk bercakap")
        else if(state.mic)uiLabel("Sound","Bunyi") else uiLabel("Muted","Senyap")
    val fill=if(AksaraThemeState.isDefault)null else AksaraThemeState.secondarySurface
    AksaraGlassSurface(modifier.fillMaxWidth().height(76.dp),radius=999.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
        Row(Modifier.fillMaxSize().padding(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically){
            AksaraGlassSurface(Modifier.size(52.dp).aksaraBouncyClick(onClick=onSettings).semantics{contentDescription=settings;testTag="voice-tune";selected=settingsOpen},
                radius=999.dp,role=LiquidGlassRole.Row,border=Color.Transparent,surfaceTint=fill){
                if(settingsOpen)Box(Modifier.matchParentSize().background(ink.copy(alpha=.14f)))
                AksaraIcon("tune",Modifier.align(Alignment.Center).size(22.dp),ink)
            }
            val hold=state.pushToTalk&&state.mic&&!preview&&word!=VoiceBarWord.RETRY&&!state.parked
            val touch=if(hold)Modifier.pointerInput(state.ready,state.phase){
                detectTapGestures(onPress={
                    if(state.ready||state.phase in setOf("paused","thinking","speaking")){
                        onTalkHeld(true)
                        try{tryAwaitRelease()}finally{onTalkHeld(false)}
                    }
                })
            } else if(resume!=null)Modifier.aksaraBouncyClick(onClick=onMic) else Modifier
            AksaraGlassSurface(Modifier.weight(1f).height(56.dp).then(touch).semantics{
                contentDescription=pillLabel
                testTag=if(state.pushToTalk)"voice-push-to-talk" else "voice-sound"
            },radius=999.dp,role=LiquidGlassRole.Row,border=Color.Transparent,surfaceTint=fill){
                if(state.talkHeld)Box(Modifier.matchParentSize().background(ink.copy(alpha=.10f)))
                if(word==null)VoiceBars(level,motion,ink,Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal=20.dp).height(34.dp).semantics{testTag="voice-bars"})
                // The red microphone says it; the sound is only a row of dots.
                else if(word==VoiceBarWord.MUTED)Dots(ink.copy(alpha=.5f),Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal=20.dp).semantics{testTag="voice-dots"},20)
                else Row(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal=14.dp).clearAndSetSemantics{},verticalAlignment=Alignment.CenterVertically){
                    val quiet=ink.copy(alpha=.5f)
                    Dots(quiet,Modifier.weight(1f))
                    AksaraText(when(word){
                        VoiceBarWord.PAUSED->uiLabel("Paused","Dijeda")
                        VoiceBarWord.RETRY->uiLabel("Try Again","Cuba Lagi")
                        else->uiLabel("Hold to Speak","Tahan & Cakap")
                    },Modifier.padding(horizontal=12.dp),size=14f,line=19f,weight=600,color=AksaraUnifiedGlass.secondary,maxLines=1)
                    Dots(quiet,Modifier.weight(1f))
                }
            }
            val mic=Modifier.semantics{testTag="voice-mute"}
            if(word==VoiceBarWord.MUTED)EditorialEnd("mic",micLabel,onMic,mic,size=56.dp,iconSize=24.dp)
            else AksaraGlassSurface(mic.size(56.dp).aksaraBouncyClick(onClick=onMic).semantics{contentDescription=micLabel},
                radius=999.dp,role=LiquidGlassRole.Row,border=Color.Transparent,surfaceTint=fill){
                AksaraIcon("mic",Modifier.align(Alignment.Center).size(24.dp),ink)
            }
        }
    }
}

@Composable private fun Dots(ink:Color,modifier:Modifier,most:Int=6)=Canvas(modifier.height(4.dp)){
    val dot=1.5.dp.toPx();val step=7.dp.toPx()
    val count=((size.width-dot*2)/step).toInt().coerceIn(0,most)+1
    val from=(size.width-(count-1)*step)/2
    for(n in 0 until count)drawCircle(ink,dot,Offset(from+n*step,size.height/2))
}

/** The sound that is heard now in the middle, and what was heard just before to both sides of it. Silence is a row of dots. */
@Composable internal fun VoiceBars(level:()->Float,motion:Boolean,ink:Color,modifier:Modifier=Modifier){
    val line=remember{InkLine()}
    var frame by remember{mutableLongStateOf(0L)}
    val latest by rememberUpdatedState(level)
    if(motion)LaunchedEffect(line){
        while(true){
            var last=withFrameNanos{it}
            do withFrameNanos{now->line.write((now-last)/1e9,latest());last=now;frame=now} while(!line.still||latest()>.004f)
            snapshotFlow{latest()}.first{it>.004f}
        }
    }
    Canvas(modifier){
        frame
        val wide=3.5.dp.toPx();val step=8.dp.toPx()
        val side=((size.width/2-wide)/step).toInt().coerceIn(1,10)
        for(n in -side..side){
            val loud=line.loudness(abs(n)*1.6f).coerceIn(0f,1f)
            // A quiet voice is a small number; its bars are seen all the same.
            val high=(wide+(size.height-wide)*kotlin.math.sqrt(loud)*(1f-.045f*abs(n))).coerceIn(wide,size.height)
            drawRoundRect(ink,Offset(size.width/2+n*step-wide/2,(size.height-high)/2),Size(wide,high),CornerRadius(wide/2))
        }
    }
}
