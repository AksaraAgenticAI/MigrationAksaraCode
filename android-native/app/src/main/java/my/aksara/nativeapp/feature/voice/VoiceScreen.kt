package my.aksara.nativeapp.feature.voice

import androidx.compose.foundation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.draw.clipToBounds
import dev.chrisbanes.haze.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.engine.voice.VoiceState
import my.aksara.nativeapp.feature.chat.SaraCharacterSlot
import my.aksara.nativeapp.feature.chat.SaraCharacterSurface
import my.aksara.nativeapp.feature.chat.SaraMotionState
import my.aksara.nativeapp.feature.chat.SaraContentCatalog
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Presentation of measured Live Voice operations, never a second audio owner. */
internal fun saraVoiceMotion(state:VoiceState,preview:Boolean=false,actionableError:Boolean=false):SaraMotionState = when {
    preview -> SaraMotionState.IDLE
    actionableError || state.phase=="error" -> SaraMotionState.ERROR
    state.phase=="paused" -> SaraMotionState.INTERRUPTED
    state.phase in setOf("connecting","reconnecting") -> SaraMotionState.WORKING
    !state.ready -> SaraMotionState.IDLE
    state.phase=="speaking" && state.speaker && state.volume>0f && state.playbackWriting -> SaraMotionState.SPEAKING
    state.phase=="thinking" -> SaraMotionState.THINKING
    state.phase=="listening" && state.mic && (!state.pushToTalk || state.talkHeld) && state.capturingAudio -> SaraMotionState.LISTENING
    else -> SaraMotionState.IDLE
}
internal fun saraVoiceWorkspacePhase(state:VoiceState):String = when(state.phase) {
    "listening" -> if(saraVoiceMotion(state)==SaraMotionState.LISTENING) "listening" else "active"
    "speaking" -> if(saraVoiceMotion(state)==SaraMotionState.SPEAKING) "speaking" else "active"
    else -> state.phase
}
internal fun saraVoiceLevel(state:VoiceState,motion:SaraMotionState):Float = when(motion) {
    SaraMotionState.LISTENING -> state.micLevel.coerceIn(0f,1f)
    SaraMotionState.SPEAKING -> (state.playbackLevel * state.volume).coerceIn(0f,1f)
    else -> 0f
}

@Composable fun VoiceScreen(state:VoiceState,onClose:()->Unit,onMic:()->Unit={},onSpeaker:()->Unit={},
    onVolume:(Float)->Unit={},mode:String="cahaya",onMode:(String)->Unit={},style:String="Sara",
    onStyle:(String)->Unit={},onAudioRoute:(Int?)->Unit={},onPushToTalk:(Boolean)->Unit={},
    onTalkHeld:(Boolean)->Unit={},onCorrectCaption:(String)->Boolean={false},
    captionsEnabled:Boolean=false,onCaptions:(Boolean)->Unit={},preview:Boolean=false,initialRoutePicker:Boolean=false,actionableError:String?=null,
    spokenLanguage:String="auto",onSpokenLanguage:(String)->Unit={}){
    val margins=aksaraDeviceMargins()
    val endCallDescription=uiLabel("End call","Tamatkan sesi")
    val latestVolume by rememberUpdatedState(onVolume)
    val voiceBackdrop=remember{HazeState()}
    val flatTheme=aksaraFlatTheme()
    val flatVoiceScene=remember { HazeState() }
    val voiceScene=if(flatTheme) flatVoiceScene else voiceBackdrop
    // UI only: a single exclusive Voice picker, without changing audio/session behavior.
    var voiceDialog by remember{mutableStateOf<String?>(if(initialRoutePicker)"route" else null)}
    val voiceFocus by aksaraModalFocusProgress(voiceDialog!=null)
    val saraOwner=my.aksara.nativeapp.feature.chat.LocalSaraCharacterOwner.current
    DisposableEffect(saraOwner,voiceDialog!=null){
        saraOwner?.voicePickerVisible=voiceDialog!=null
        onDispose{saraOwner?.voicePickerVisible=false}
    }
    val modePicker=voiceDialog=="mode"
    val stylePicker=voiceDialog=="style"
    val spokenLanguageLabels=VoiceSpokenLanguages.associateWith { code -> when(code) {
        "ms-MY" -> uiLabel("Malay","Bahasa Melayu")
        "en" -> uiLabel("English","Bahasa Inggeris")
        else -> uiLabel("Automatic","Automatik")
    }}
    val routePicker=voiceDialog=="route"
    val captionEditor=voiceDialog=="caption"
    val captionsVisible = captionsEnabled
    val pickerBack=fluidityBackProgress(enabled=voiceDialog!=null,animated=aksaraMotionAllowed()){voiceDialog=null}
    var captionDraft by remember { mutableStateOf("") }
    val mascotState=saraVoiceMotion(state,preview,actionableError!=null)
    val context=LocalContext.current.applicationContext
    val voiceCatalogue by produceState<org.json.JSONObject?>(null,context,style){
        value=if(style=="Sara")withContext(Dispatchers.IO){SaraContentCatalog.read(context,"09_voice")}else null
    }
    val voiceCopyId=if(preview||actionableError!=null||style!="Sara")null else when {
        state.phase=="paused"->"sara.voice.silence.pause"
        state.phase=="reconnecting"->"sara.voice.recovery.active"
        state.ready&&state.phase=="listening"&&state.mic&&!state.pushToTalk&&!state.capturingAudio->"sara.voice.listening.ready"
        else->null
    }
    val voiceCopy=voiceCopyId?.let{SaraContentCatalog.entry(voiceCatalogue,it,uiLabel("en","ms")=="en")}?.takeIf{it.isNotBlank()}
    val audioMotion=aksaraMotionAllowed()&&!preview
    val measuredLevel by animateFloatAsState(if(audioMotion)saraVoiceLevel(state,mascotState) else 0f,animationSpec=if(audioMotion)tween(95) else snap(),label="voice-measured-level")
    BoxWithConstraints(Modifier.fillMaxSize()){
        ChatWallpaper(Modifier.fillMaxSize().hazeSource(voiceBackdrop),ocean=true)
        CompositionLocalProvider(LocalBackdrop provides voiceBackdrop,LocalAksaraColorCustomization provides (style!="Sara"&&LocalAksaraColorCustomization.current)){
        val compact=maxWidth<=360.dp
        val side=maxOf(if(compact)8.dp else 11.dp,margins.horizontal)
        Box(Modifier.fillMaxSize().then(if(flatTheme && (voiceDialog!=null || voiceFocus>.001f)) Modifier.hazeSource(voiceScene) else Modifier).aksaraModalForeground(!flatTheme && (voiceDialog!=null || voiceFocus>.001f))) {
         Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top=margins.top,bottom=margins.bottom)){
            // The shared Dynamic Island owns the live session status; reserve its space.
            Spacer(Modifier.height(48.dp))
            Column(Modifier.fillMaxWidth().weight(1f)){
                // Keep motion in its own bounded viewport, clear of captions and call controls.
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clipToBounds(),contentAlignment=Alignment.Center){
                    val mascotWidth=minOf(maxWidth*.52f,maxHeight*.55f*(100f/84f),240.dp)
                    if(mascotWidth>0.dp&&(saraOwner!=null||voiceDialog==null))SaraCharacterSlot(SaraCharacterSurface.VOICE,mascotState,engaged=false,width=mascotWidth,height=mascotWidth*.84f,
                        motionEnabled=audioMotion,audioLevel=measuredLevel,description="Sara")
                }
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,AksaraThemeState.background.copy(alpha=.08f),AksaraThemeState.background.copy(alpha=.24f)))).padding(start=12.dp,end=12.dp,bottom=13.dp,top=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    if(!preview && (actionableError!=null||state.phase=="error"))AksaraText(actionableError?:state.message,size=11f,color=AksaraSemanticColour.error)
                    else if(voiceCopy!=null)AksaraText(voiceCopy,size=12f,line=18f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
                    if(!preview && captionsVisible && (state.lastHeard.isNotBlank() || state.lastSpoken.isNotBlank())) {
                        Spacer(Modifier.height(8.dp))
                        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=38.dp),radius=AksaraGlassTokens.controlRadius,blur=12.dp) {
                            Column(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=7.dp)) {
                                if(state.lastHeard.isNotBlank()) {
                                    Row(verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        AksaraText(uiLabel("You","Kau")+" · " + state.lastHeard.takeLast(125),
                                            Modifier.weight(1f),size=10f,line=14f,color=AksaraColors.text)
                                        AksaraText(uiLabel("Correct","Betulkan"),Modifier.clickable {
                                            captionDraft=state.lastHeard;voiceDialog="caption"
                                        },size=9.5f,color=AksaraColors.foregroundInk)
                                    }
                                }
                                if(state.lastSpoken.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    AksaraText((if(style=="Sara")"Sara" else "Aksara")+" · " + state.lastSpoken.takeLast(125),size=10f,line=14f,color=AksaraColors.muted)
                                }
                                if(state.transcriptWarning.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    AksaraText(state.transcriptWarning,size=10f,line=14f,color=Color(0xffffb49e))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(5.dp))
            AksaraGlassSurface(Modifier.padding(horizontal=side).fillMaxWidth().wrapContentHeight(),radius=20.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
                Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp)){
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Column(Modifier.weight(1f)){AksaraText(uiLabel("Personality","Personaliti"),Modifier.fillMaxWidth(),size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center);Spacer(Modifier.height(4.dp));AksaraButton(style,{voiceDialog="style"},Modifier.fillMaxWidth(),size=if(style.length>16)9.5f else 11f,height=42.dp,radius=17.dp)}
                        Column(Modifier.weight(1f)){AksaraText(uiLabel("Thinking Mode","Mod pemikiran"),Modifier.fillMaxWidth(),size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center);Spacer(Modifier.height(4.dp));AksaraButton(my.aksara.nativeapp.feature.chat.thinkingModeLabel(mode),{voiceDialog="mode"},Modifier.fillMaxWidth(),size=11f,height=42.dp,radius=17.dp)}
                    }
                    Spacer(Modifier.height(8.dp));AksaraText(uiLabel("Volume","Volum"),Modifier.fillMaxWidth(),size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center);Spacer(Modifier.height(4.dp))
                    AksaraGlassSurface(Modifier.fillMaxWidth().height(44.dp),radius=17.dp,blur=10.dp){
                        Row(Modifier.fillMaxSize().padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            val volumeAccent=uiAccent()
                            val volumeDescription=uiLabel("Aksara voice volume","Volum suara Aksara")
                            Canvas(Modifier.weight(1f).height(30.dp).semantics{contentDescription=volumeDescription;progressBarRangeInfo=ProgressBarRangeInfo(state.volume,0f..1f);setProgress{onVolume(it);true}}.pointerInput(Unit){detectDragGestures(onDragStart={if(size.width>0)latestVolume((it.x/size.width).coerceIn(0f,1f))}){change,_->change.consume();if(size.width>0)latestVolume((change.position.x/size.width).coerceIn(0f,1f))}}){
                                val cy=size.height/2
                                val inset=8.dp.toPx().coerceAtMost(size.width/2)
                                val end=size.width-inset
                                val thumb=inset+(end-inset)*state.volume.coerceIn(0f,1f)
                                drawLine(Color(180,185,189,90),Offset(inset,cy),Offset(end,cy),strokeWidth=4.dp.toPx(),cap=StrokeCap.Round)
                                drawLine(volumeAccent,Offset(inset,cy),Offset(thumb,cy),strokeWidth=4.dp.toPx(),cap=StrokeCap.Round)
                                drawCircle(volumeAccent.copy(alpha=.8f),inset,Offset(thumb,cy))
                                drawCircle(volumeAccent,6.dp.toPx().coerceAtMost(inset),Offset(thumb,cy))
                            }
                            AksaraText("${(state.volume*100).toInt()}%",Modifier.width(42.dp),size=12f,line=15.6f,textAlign=TextAlign.End)
                        }
                    }
                    if(state.routeWarning.isNotBlank()) AksaraText(state.routeWarning.take(140),
                        size=9f,line=12f,color=Color(0xffffb49e))
                }
            }
            Spacer(Modifier.height(10.dp))
            // Three primary controls only. PTT and captions remain in Voice & Audio settings.
            AksaraGlassSurface(Modifier.padding(horizontal=side).fillMaxWidth().height(76.dp),
                radius=20.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
                Row(Modifier.align(Alignment.Center),horizontalArrangement=Arrangement.spacedBy(27.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    val holdDescription=uiLabel("Hold to speak","Tekan dan tahan untuk bercakap")
                    val pttDescription=uiLabel("Enable microphone for Push-to-Talk","Aktifkan mikrofon untuk Push-to-Talk")
                    val pttAction=uiLabel("Enable PTT microphone","Aktifkan mikrofon PTT")
                    val micDescription=if(state.mic)uiLabel("Mute microphone","Tutup mikrofon") else uiLabel("Unmute microphone","Buka mikrofon")
                    val speakerDescription=if(state.speaker)uiLabel("Mute speaker","Senyapkan suara") else uiLabel("Unmute speaker","Buka suara")
                    if(state.pushToTalk && !preview) {
                        AksaraGlassSurface(Modifier.size(56.dp)
                            .pointerInput(state.ready,state.mic,state.pushToTalk) {
                                detectTapGestures(onTap={ if(!state.mic)onMic() },onPress={
                                    if(state.ready && state.mic) {
                                        onTalkHeld(true)
                                        try { tryAwaitRelease() } finally { onTalkHeld(false) }
                                    }
                                })
                            }
                            .semantics {
                                contentDescription=if(state.mic)holdDescription else pttDescription
                                testTag="voice-push-to-talk"
                                onClick(label=pttAction) {
                                    if(!state.mic)onMic()
                                    true
                                }
                            },radius=999.dp,blur=12.dp,
                            border=if(state.talkHeld)AksaraColors.foregroundInk else AksaraColors.border) {
                            AksaraIcon("mic",Modifier.align(Alignment.Center).size(24.dp),
                                if(state.talkHeld)AksaraColors.foregroundInk else AksaraColors.text)
                        }
                    } else AksaraButton("",onMic,Modifier.width(56.dp).semantics {
                        contentDescription=micDescription
                    },icon="mic",height=56.dp,radius=999.dp,iconSize=24.dp)
                    AksaraGlassSurface(Modifier.size(56.dp).aksaraBouncyClick(onClick=onClose)
                        .semantics{contentDescription=endCallDescription;testTag="voice-end-session"},
                        radius=999.dp,brush=Brush.linearGradient(listOf(
                            Color(189,75,84,214),Color(105,33,52,214))),
                        border=Color.Transparent,surfaceTint=Color(0xFFB32635),role=LiquidGlassRole.Row) {
                        AksaraIcon("end",Modifier.align(Alignment.Center).size(24.dp),
                            Color.White)
                    }
                    AksaraButton("",onSpeaker,Modifier.width(56.dp).semantics {
                        contentDescription=speakerDescription
                    },icon="speaker",height=56.dp,radius=999.dp,iconSize=24.dp)
                }
            }
            if(state.pushToTalk) {
                AksaraText(if(mascotState==SaraMotionState.LISTENING)uiLabel("Listening to you…",if(style=="Sara")"Mendengar suara awak…" else "Mendengar suara kau…") else
                    uiLabel("PTT active · hold the microphone to speak","PTT aktif · tahan ikon mikrofon untuk bercakap"),
                    Modifier.fillMaxWidth().padding(top=6.dp),size=10.5f,
                    color=AksaraColors.muted)
            }
            Spacer(Modifier.height(9.dp))
        }
        } // Voice scene ends before the picker.
        AksaraModalFocusLayer(voiceScene,voiceFocus,Modifier.fillMaxSize())
        if(voiceDialog!=null)CompositionLocalProvider(LocalBackdrop provides voiceScene,LocalFluidityBackProgress provides pickerBack){
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=.025f)).clickable{voiceDialog=null},contentAlignment=Alignment.Center){
            AksaraGlassSurface(Modifier.padding(24.dp).fillMaxWidth().heightIn(max=540.dp).aksaraModalEntrance().fluidityBackTransform(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
                my.aksara.nativeapp.feature.chat.AksaraModalPages(Modifier.fillMaxWidth().heightIn(max=500.dp).then(if(modePicker || routePicker || stylePicker)Modifier.wrapContentHeight() else Modifier.height(if(captionEditor) 310.dp else 450.dp)).padding(18.dp),enabled=!modePicker){
                    my.aksara.nativeapp.feature.chat.AksaraDialogHeader(
                        if(modePicker)uiLabel("Thinking Mode","Mod pemikiran") else if(captionEditor)uiLabel("Correct Transcript","Betulkan transkripsi") else if(routePicker)uiLabel("Audio Devices","Peranti Audio") else uiLabel("Personality","Personaliti"),
                        onBack={voiceDialog=null},size=17f
                    )
                    
                    if(captionEditor) {
                        Spacer(Modifier.height(9.dp))
                        AksaraText(uiLabel("This sends your confirmed text as a new turn; the original audio is unchanged.","Ini menghantar teks yang kau sahkan sebagai giliran baharu; audio asal tidak diubah."),
                            size=10f,line=15f,color=AksaraColors.muted)
                        Spacer(Modifier.height(12.dp))
                        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=70.dp,max=140.dp),radius=13.dp){
                            BasicTextField(captionDraft,{captionDraft=it.take(700)},
                                Modifier.fillMaxWidth().padding(12.dp),
                                textStyle=AksaraTypography.style(13f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(uiAccent()))
                        }
                        Spacer(Modifier.height(12.dp))
                        AksaraButton(uiLabel("Send correction","Hantar pembetulan"),{
                            if(onCorrectCaption(captionDraft))voiceDialog=null
                        },Modifier.fillMaxWidth(),height=43.dp,radius=15.dp,
                            enabled=captionDraft.isNotBlank() && state.ready)
                    } else if(routePicker){
                        Spacer(Modifier.height(6.dp))
                        val automaticLabel=uiLabel("Automatic","Automatik")
                        val devices=state.routes.mapIndexed{index,device->
                            val name=device.name.take(45)
                            (if(state.routes.count{it.name.take(45)==name}>1||name==automaticLabel)name+" ("+(index+1)+")" else name) to device.id
                        }
                        val labels=listOf(automaticLabel)+devices.map{it.first}
                        val selected=devices.firstOrNull{it.second==state.selectedRouteId}?.first?:automaticLabel
                        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(labels,selected,vertical=true){choice->
                            onAudioRoute(devices.firstOrNull{it.first==choice}?.second)
                            voiceDialog=null
                        }
                        Spacer(Modifier.height(6.dp))
                        var diagnostics by remember{mutableStateOf(false)}
                        AksaraButton(if(diagnostics)uiLabel("Hide diagnostics","Sembunyikan diagnostik") else uiLabel("Audio diagnostics","Diagnostik audio"),{diagnostics=!diagnostics},Modifier.fillMaxWidth(),height=36.dp)
                        if(diagnostics){
                        AksaraText(uiLabel("PCM MIC 16 kHz · output 24 kHz · frame ","PCM MIC 16 kHz · output 24 kHz · bingkai ")+state.captureFrameMs+"ms",
                            size=10f,color=AksaraColors.muted)
                        AksaraText("AEC "+(if(state.echoCancellation)"ON" else uiLabel("Unavailable","Belum tersedia"))+
                            " · Noise "+(if(state.noiseSuppression)"ON" else uiLabel("Unavailable","Belum tersedia"))+
                            " · AGC "+(if(state.automaticGainControl)"ON" else uiLabel("Unavailable","Tidak tersedia"))+
                            uiLabel(" · MIC level "," · Aras MIC ")+(state.micLevel*100).toInt()+"%",
                            size=10f,color=AksaraColors.muted)
                        }
                    } else if(modePicker){
                        my.aksara.nativeapp.feature.chat.ThinkingModeSelector(mode,onMode=onMode)
                    } else {
                        Spacer(Modifier.height(16.dp))
                        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(VoicePersonalities,style,vertical=true){choice->
                            onStyle(choice)
                            voiceDialog=null
                        }
                        Spacer(Modifier.height(12.dp))
                        AksaraText(uiLabel("Spoken language","Bahasa pertuturan"),Modifier.fillMaxWidth(),size=11f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
                        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(VoiceSpokenLanguages.map{spokenLanguageLabels.getValue(it)},spokenLanguageLabels.getValue(restoreVoiceSpokenLanguage(spokenLanguage)),vertical=true){choice->
                            VoiceSpokenLanguages.firstOrNull{spokenLanguageLabels[it]==choice}?.let(onSpokenLanguage)
                            voiceDialog=null
                        }
                    }
                }
            }
        }
        } // Exclusive picker host
        }
    }
}
