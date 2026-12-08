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
import androidx.compose.ui.viewinterop.AndroidView
import dev.chrisbanes.haze.*
import my.aksara.nativeapp.core.design.*
import my.aksara.engine.voice.VoiceState
import my.aksara.engine.avatar.VoiceAvatarView

@Composable fun VoiceScreen(state:VoiceState,onClose:()->Unit,onMic:()->Unit={},onSpeaker:()->Unit={},
    onVolume:(Float)->Unit={},mode:String="cahaya",onMode:(String)->Unit={},style:String="Bahasa Santai",
    onStyle:(String)->Unit={},onAudioRoute:(Int?)->Unit={},onPushToTalk:(Boolean)->Unit={},
    onTalkHeld:(Boolean)->Unit={},onCorrectCaption:(String)->Boolean={false},
    captionsEnabled:Boolean=false,onCaptions:(Boolean)->Unit={},preview:Boolean=false,initialRoutePicker:Boolean=false){
    val margins=aksaraDeviceMargins()
    val latestVolume by rememberUpdatedState(onVolume)
    val haze=LocalBackdrop.current
    val voiceBackdrop=remember{HazeState()}
    val flatTheme=aksaraFlatTheme()
    val flatVoiceScene=remember { HazeState() }
    val voiceScene=if(flatTheme) flatVoiceScene else voiceBackdrop
    // UI only: a single exclusive Voice picker, without changing audio/session behavior.
    var voiceDialog by remember{mutableStateOf<String?>(if(initialRoutePicker)"route" else null)}
    val voiceFocus by aksaraModalFocusProgress(voiceDialog!=null)
    val modePicker=voiceDialog=="mode"
    val stylePicker=voiceDialog=="style"
    val routePicker=voiceDialog=="route"
    val captionEditor=voiceDialog=="caption"
    val captionsVisible = captionsEnabled
    val pickerBack=fluidityBackProgress(enabled=voiceDialog!=null,animated=aksaraMotionAllowed()){voiceDialog=null}
    var captionDraft by remember { mutableStateOf("") }
    var seconds by remember{mutableIntStateOf(0)}
    val live = !preview && state.ready && state.phase in setOf("listening","thinking","speaking")
    // Do not run an endless transition when Voice is idle or preview-only.
    // The existing red LIVE pulse is retained whenever the session is live.
    val liveGlow = if (live && aksaraMotionAllowed()) {
        val pulse = rememberInfiniteTransition(label="voice-live")
        val glow by pulse.animateFloat(
            initialValue=.35f,targetValue=1f,
            animationSpec=infiniteRepeatable(animation=tween(900),repeatMode=RepeatMode.Reverse),
            label="live-glow"
        )
        glow
    } else 1f
    val audioMotion=aksaraMotionAllowed()&&!preview&&state.ready&&state.mic&&state.phase=="listening"
    val micPulse by animateFloatAsState(if(audioMotion)state.micLevel.toFloat().coerceIn(0f,1f) else 0f,animationSpec=if(audioMotion)tween(95) else snap(),label="voice-mic-level")
    val voiceGlassStyle=remember(AksaraThemeState.theme) {
        HazeStyle(tints=emptyList(),backgroundColor=AksaraThemeState.background,blurRadius=29.75.dp,noiseFactor=0f)
    }
    LaunchedEffect(state.startedAt){
        if(state.startedAt==null){seconds=0;return@LaunchedEffect}
        while(state.startedAt!=null){seconds=((System.currentTimeMillis()-state.startedAt!!)/1000).toInt();kotlinx.coroutines.delay(1000)}
    }
    BoxWithConstraints(Modifier.fillMaxSize()){
        Box(Modifier.fillMaxSize().hazeSource(voiceBackdrop).hazeEffect(haze,voiceGlassStyle).background(AksaraThemeState.background))
        CompositionLocalProvider(LocalBackdrop provides voiceBackdrop){
        val compact=maxWidth<=360.dp
        val side=maxOf(if(compact)8.dp else 11.dp,margins.horizontal)
        Box(Modifier.fillMaxSize().then(if(flatTheme && (voiceDialog!=null || voiceFocus>.001f)) Modifier.hazeSource(voiceScene) else Modifier).aksaraModalForeground(!flatTheme && (voiceDialog!=null || voiceFocus>.001f))) {
         Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top=margins.top,bottom=margins.bottom)){
            AksaraGlassSurface(Modifier.padding(horizontal=margins.horizontal).fillMaxWidth().height(68.dp),radius=21.dp,blur=13.dp,brush=GlassGradient,border=AksaraColors.border){
                Row(Modifier.fillMaxSize().padding(start=10.dp,end=12.dp),verticalAlignment=Alignment.CenterVertically){
                    AksaraGlassSurface(Modifier.width(73.dp).height(AksaraGlassTokens.capsuleHeight),radius=AksaraGlassTokens.controlRadius,blur=AksaraGlassTokens.capsuleBlur,brush=GlassGradient,border=AksaraColors.border,saturation=1.16f){Column(Modifier.align(Alignment.Center),horizontalAlignment=Alignment.CenterHorizontally){AksaraText("AKSARA",size=13f,line=14.95f,weight=650,tracking=1.17f,family=AksaraTypography.heading);AksaraText("VOICE CHAT",size=7f,line=10.5f,tracking=1f,color=AksaraUnifiedGlass.secondary)}}
                    // Do not give half the available header width to an empty spacer:
                    // the combined status/timer needs the full free width on 360dp.
                    Spacer(Modifier.width(if(compact)4.dp else 6.dp))
                    AksaraGlassSurface(Modifier.weight(1f).height(AksaraGlassTokens.capsuleHeight).semantics {
                        testTag = "voice-status-pill"
                        contentDescription = (if(live)"Gemini Live aktif" else state.phase) +
                            ", tempoh " + "%02d:%02d".format(seconds/60,seconds%60)
                    },radius=AksaraGlassTokens.capsuleRadius,blur=AksaraGlassTokens.capsuleBlur,brush=GlassGradient,border=AksaraColors.border){
                        Row(Modifier.fillMaxSize().padding(horizontal=if(compact)6.dp else 9.dp),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(if(compact)4.dp else 5.dp)){
                            Canvas(Modifier.size(9.dp)){
                                if(live)drawCircle(Color(0xffff425b).copy(alpha=liveGlow*.32f),radius=size.minDimension/2)
                                drawCircle(if(live)Color(0xffff5365) else if(state.phase=="error")Color(0xffe8a06a) else Color(0xff9da0a4),
                                    radius=size.minDimension*(if(live).30f+.14f*micPulse else .24f))
                            }
                            val status=if(preview)"PREVIEW" else if(live)"LIVE" else when(state.phase){
                                "connecting"->"CONNECTING"
                                "reconnecting"->if(compact)"RECONNECT" else "RECONNECTING"
                                "error"->"ERROR"
                                "paused"->"PAUSED"
                                "disconnected"->"OFFLINE"
                                else->"OFFLINE"
                            }
                            AksaraText(status,size=if(compact)8f else 8.5f,line=11f,weight=650,
                                color=if(live)Color(0xffff7583) else AksaraColors.muted,
                                family=AksaraTypography.heading)
                            Spacer(Modifier.weight(1f))
                            AksaraIcon("clock",Modifier.size(11.dp),AksaraColors.muted)
                            androidx.compose.foundation.text.BasicText("%02d:%02d".format(seconds/60,seconds%60),
                                style=AksaraTypography.style(9.5f,12.5f,color=uiTextColor(AksaraUnifiedGlass.secondary)).copy(
                                    fontFeatureSettings="tnum",fontFamily=AksaraTypography.heading))
                        }
                    }
                    Spacer(Modifier.width(if(compact)4.dp else 7.dp))
                    AksaraGlassSurface(Modifier.width(105.dp).height(AksaraGlassTokens.capsuleHeight).aksaraBouncyClick(onClick=onClose).semantics{contentDescription="End Session: Tamatkan Voice Chat"; testTag = "voice-end-session"},radius=AksaraGlassTokens.capsuleRadius,blur=AksaraGlassTokens.capsuleBlur,brush=cssGradient(137f,listOf(Color(174,68,80,72),Color(80,38,57,36))),border=Color(250,169,173,130)){
                        Row(Modifier.align(Alignment.Center),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            AksaraIcon("end",Modifier.size(14.dp),Color(0xffffb9b7))
                            AksaraText("End Session",size=9.5f,line=13f,weight=600,color=Color(0xffffd9d5))
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f)){
                // Portrait viewport crops the original T-pose arms, while keeping the real GLB.
                AndroidView(factory={VoiceAvatarView(it)},
                    modifier=Modifier.align(Alignment.Center).fillMaxWidth(.84f).fillMaxHeight())
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,AksaraThemeState.background.copy(alpha=.08f),AksaraThemeState.background.copy(alpha=.24f)))).padding(start=12.dp,end=12.dp,bottom=13.dp,top=26.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    AksaraIcon("voice",Modifier.size(width=102.dp,height=15.dp).graphicsLayer { scaleY=1f+.18f*micPulse },AksaraThemeState.foreground.copy(alpha=.72f))
                    Spacer(Modifier.height(5.dp));AksaraText(if(preview)"Pratonton" else when(state.phase){"listening"->"Mendengar";"thinking"->"Memproses";"speaking"->"Menjawab";"connecting"->"Menyambung";"reconnecting"->"Menyambung semula";"paused"->"Audio dijeda";"error"->"Ralat Voice";else->"Sedia"},Modifier.aksaraMotionChange(state.phase),size=16f,line=20.8f,weight=600,tracking=.4f,family=AksaraTypography.heading)
                    Spacer(Modifier.height(3.dp));androidx.compose.foundation.text.BasicText(if(preview)"Pratonton reka bentuk sahaja. Mikrofon dan Gemini Live tidak diaktifkan." else state.message,style=AksaraTypography.style(12f,17.4f,color=uiTextColor(AksaraUnifiedGlass.secondary)).copy(textAlign=TextAlign.Center))
                    if(!preview && captionsVisible && (state.lastHeard.isNotBlank() || state.lastSpoken.isNotBlank())) {
                        Spacer(Modifier.height(8.dp))
                        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=38.dp),radius=AksaraGlassTokens.controlRadius,blur=12.dp) {
                            Column(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=7.dp)) {
                                if(state.lastHeard.isNotBlank()) {
                                    Row(verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        AksaraText("Kau · " + state.lastHeard.takeLast(125),
                                            Modifier.weight(1f),size=10f,line=14f,color=AksaraColors.text)
                                        AksaraText("Betulkan",Modifier.clickable {
                                            captionDraft=state.lastHeard;voiceDialog="caption"
                                        },size=9.5f,color=AksaraColors.gold)
                                    }
                                }
                                if(state.lastSpoken.isNotBlank()) {
                                    Spacer(Modifier.height(3.dp))
                                    AksaraText("Aksara · " + state.lastSpoken.takeLast(125),size=10f,line=14f,color=AksaraColors.muted)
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
            AksaraGlassSurface(Modifier.padding(horizontal=side).fillMaxWidth().wrapContentHeight(),radius=20.dp,blur=22.dp,brush=GlassGradient,border=AksaraColors.border,saturation=1.15f){
                Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=12.dp)){
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        Column(Modifier.weight(1f)){AksaraText("Gaya bahasa",size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary);Spacer(Modifier.height(4.dp));AksaraButton(style,{voiceDialog="style"},Modifier.fillMaxWidth(),size=if(style.length>16)9.5f else 11f,height=42.dp,radius=17.dp)}
                        Column(Modifier.weight(1f)){AksaraText("Thinking Mode",size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary);Spacer(Modifier.height(4.dp));AksaraButton(my.aksara.nativeapp.feature.chat.thinkingModeLabel(mode),{voiceDialog="mode"},Modifier.fillMaxWidth(),icon=my.aksara.nativeapp.feature.chat.thinkingModeIcon(mode),size=11f,height=42.dp,radius=17.dp)}
                    }
                    Spacer(Modifier.height(8.dp));AksaraText("Volume",size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary);Spacer(Modifier.height(4.dp))
                    AksaraGlassSurface(Modifier.fillMaxWidth().height(44.dp),radius=17.dp,blur=10.dp){
                        Row(Modifier.fillMaxSize().padding(horizontal=13.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            val volumeAccent=uiAccent()
                            Canvas(Modifier.weight(1f).height(30.dp).semantics{contentDescription="Volume suara Aksara";progressBarRangeInfo=ProgressBarRangeInfo(state.volume,0f..1f);setProgress{onVolume(it);true}}.pointerInput(Unit){detectDragGestures(onDragStart={if(size.width>0)latestVolume((it.x/size.width).coerceIn(0f,1f))}){change,_->change.consume();if(size.width>0)latestVolume((change.position.x/size.width).coerceIn(0f,1f))}}){
                                val cy=size.height/2;drawLine(Color(180,185,189,90),Offset(0f,cy),Offset(size.width,cy),strokeWidth=4.dp.toPx(),cap=StrokeCap.Round);drawLine(volumeAccent,Offset(0f,cy),Offset(size.width*state.volume,cy),strokeWidth=4.dp.toPx(),cap=StrokeCap.Round);drawCircle(volumeAccent.copy(alpha=.8f),8.dp.toPx(),Offset(size.width*state.volume,cy));drawCircle(volumeAccent,6.dp.toPx(),Offset(size.width*state.volume,cy))
                            }
                            AksaraText("${(state.volume*100).toInt()}%",Modifier.width(35.dp),size=12f,line=15.6f)
                        }
                    }
                    if(state.routeWarning.isNotBlank()) AksaraText(state.routeWarning.take(140),
                        size=9f,line=12f,color=Color(0xffffb49e))
                }
            }
            Spacer(Modifier.height(10.dp))
            // Three primary controls only. PTT and captions remain in Voice & Audio settings.
            AksaraGlassSurface(Modifier.padding(horizontal=side).fillMaxWidth().height(76.dp),
                radius=20.dp,blur=22.dp,brush=GlassGradient,
                border=AksaraColors.border,saturation=1.15f) {
                Row(Modifier.align(Alignment.Center),horizontalArrangement=Arrangement.spacedBy(27.dp),
                    verticalAlignment=Alignment.CenterVertically) {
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
                                contentDescription=if(state.mic)"Tekan dan tahan untuk bercakap"
                                    else "Aktifkan mikrofon untuk Push-to-Talk"
                                testTag="voice-push-to-talk"
                                onClick(label="Aktifkan mikrofon PTT") {
                                    if(!state.mic)onMic()
                                    true
                                }
                            },radius=999.dp,blur=12.dp,
                            border=if(state.talkHeld)AksaraColors.gold else AksaraColors.border) {
                            AksaraIcon("mic",Modifier.align(Alignment.Center).size(24.dp),
                                if(state.talkHeld)AksaraColors.gold else AksaraColors.text)
                        }
                    } else AksaraButton("",onMic,Modifier.width(56.dp).semantics {
                        contentDescription=if(state.mic)"Tutup mikrofon" else "Buka mikrofon"
                    },icon="mic",height=56.dp,radius=999.dp,iconSize=24.dp)
                    AksaraGlassSurface(Modifier.size(56.dp).aksaraBouncyClick(onClick=onClose)
                        .semantics{contentDescription="Tamatkan sesi"},
                        radius=999.dp,brush=Brush.linearGradient(listOf(
                            Color(189,75,84,214),Color(105,33,52,214))),
                        border=Color(250,170,170,190)) {
                        AksaraIcon("end",Modifier.align(Alignment.Center).size(24.dp),
                            Color(0xffffeadb))
                    }
                    AksaraButton("",onSpeaker,Modifier.width(56.dp).semantics {
                        contentDescription=if(state.speaker)"Senyapkan suara" else "Buka suara"
                    },icon="speaker",height=56.dp,radius=999.dp,iconSize=24.dp)
                }
            }
            if(state.pushToTalk) {
                AksaraText(if(state.talkHeld)"Mendengar suara kau…" else
                    "PTT aktif · tahan ikon mikrofon untuk bercakap",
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
                my.aksara.nativeapp.feature.chat.AksaraModalPages(Modifier.fillMaxWidth().heightIn(max=500.dp).then(if(modePicker)Modifier.wrapContentHeight() else Modifier.height(if(captionEditor) 310.dp else 450.dp)).padding(18.dp),enabled=!modePicker){
                    my.aksara.nativeapp.feature.chat.AksaraDialogHeader(
                        if(modePicker)"Thinking Mode" else if(captionEditor)uiLabel("Correct Transcript","Betulkan transkripsi") else if(routePicker)uiLabel("Audio Devices","Peranti Audio") else uiLabel("Language Style","Gaya bahasa"),
                        onBack={voiceDialog=null},size=17f
                    )
                    if(stylePicker){Spacer(Modifier.height(5.dp));AksaraText("Pilih Bahasa Santai atau loghat. Menukar gaya akan sambung semula sesi Live.",size=10f,line=15f,color=AksaraColors.muted)}
                    if(captionEditor) {
                        Spacer(Modifier.height(9.dp))
                        AksaraText("Ini menghantar teks yang kau sahkan sebagai giliran baharu; audio asal tidak diubah.",
                            size=10f,line=15f,color=AksaraColors.muted)
                        Spacer(Modifier.height(12.dp))
                        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=70.dp,max=140.dp),radius=13.dp){
                            BasicTextField(captionDraft,{captionDraft=it.take(700)},
                                Modifier.fillMaxWidth().padding(12.dp),
                                textStyle=AksaraTypography.style(13f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(uiAccent()))
                        }
                        Spacer(Modifier.height(12.dp))
                        AksaraButton("Hantar pembetulan",{
                            if(onCorrectCaption(captionDraft))voiceDialog=null
                        },Modifier.fillMaxWidth(),height=43.dp,radius=15.dp,
                            enabled=captionDraft.isNotBlank() && state.ready)
                    } else if(routePicker){
                        Spacer(Modifier.height(6.dp))
                        AksaraButton(if(state.selectedRouteId==null)"✓ Automatik" else "Automatik",
                            {onAudioRoute(null);voiceDialog=null},Modifier.fillMaxWidth(),height=42.dp,radius=16.dp)
                        Spacer(Modifier.height(8.dp))
                        state.routes.forEach { device ->
                            AksaraButton((if(device.selected)"✓  " else "")+device.name.take(45),
                                {onAudioRoute(device.id);voiceDialog=null},Modifier.fillMaxWidth(),height=42.dp,radius=16.dp)
                            Spacer(Modifier.height(8.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        AksaraText("PCM MIC 16 kHz · output 24 kHz · bingkai "+state.captureFrameMs+"ms",
                            size=10f,color=AksaraColors.muted)
                        AksaraText("AEC "+(if(state.echoCancellation)"ON" else "Belum tersedia")+
                            " · Noise "+(if(state.noiseSuppression)"ON" else "Belum tersedia")+
                            " · Aras MIC "+(state.micLevel*100).toInt()+"%",
                            size=10f,color=AksaraColors.muted)
                    } else if(modePicker){
                        my.aksara.nativeapp.feature.chat.ThinkingModeSelector(mode,onMode=onMode)
                    } else {
                        Spacer(Modifier.height(16.dp))
                        VoiceLanguageStyles.forEach{choice->
                            AksaraButton((if(stylePicker&&choice==style)"✓  " else "")+choice,{
                                onStyle(choice)
                                voiceDialog=null
                            },Modifier.fillMaxWidth(),height=42.dp,radius=16.dp)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            }
        }
        } // Exclusive picker host
        }
    }
}
