package my.aksara.nativeapp.feature.voice

import androidx.compose.foundation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import dev.chrisbanes.haze.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.engine.voice.VoiceState
import androidx.compose.ui.platform.LocalContext
import my.aksara.nativeapp.feature.chat.follow
import my.aksara.nativeapp.feature.sara.*

internal fun voiceWorkspacePhase(state:VoiceState):String = when(state.phase) {
    "listening" -> if(state.ready && state.mic && (!state.pushToTalk || state.talkHeld) && state.capturingAudio) "listening" else "active"
    "speaking" -> if(state.speaker && state.volume>0f && state.playbackWriting) "speaking" else "active"
    else -> state.phase
}

@Composable fun VoiceScreen(state:VoiceState,onClose:()->Unit,onMic:()->Unit={},onSpeaker:()->Unit={},
    onVolume:(Float)->Unit={},mode:String="cahaya",onMode:(String)->Unit={},
    onAudioRoute:(Int?)->Unit={},onPushToTalk:(Boolean)->Unit={},
    onTalkHeld:(Boolean)->Unit={},onCorrectCaption:(String)->Boolean={false},
    captionsEnabled:Boolean=false,onCaptions:(Boolean)->Unit={},preview:Boolean=false,initialRoutePicker:Boolean=false,actionableError:String?=null,
    spokenLanguage:String="ms-MY",onSpokenLanguage:(String)->Unit={},selectedVoice:String="voice_1",onVoice:(String)->Unit={},mouth:((FloatArray)->Float)?=null){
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
    val modePicker=voiceDialog=="mode"
    val languagePicker=voiceDialog=="language"
    val voicePicker=voiceDialog=="voice"
    val tuning=voiceDialog=="tune"
    // Thinking Mode and language are opened from the voice settings and return there.
    fun closeDialog(){voiceDialog=if(voiceDialog=="mode"||voiceDialog=="language"||voiceDialog=="voice")"tune" else null}
    val spokenLanguageLabels=VoiceSpokenLanguages.associateWith { code -> when(code) {
        "ms-MY" -> uiLabel("Malay","Bahasa Melayu")
        "en" -> uiLabel("English","Bahasa Inggeris")
        "zh" -> uiLabel("Mandarin","Mandarin")
        else -> uiLabel("Malay","Bahasa Melayu")
    }}
    val voiceLabels=listOf(
        uiLabel("Voice 1 · Female","Suara 1 · Wanita"),uiLabel("Voice 2 · Male","Suara 2 · Lelaki"),
        uiLabel("Voice 3 · Higher-pitched Male","Suara 3 · Lelaki nada tinggi"),uiLabel("Voice 4 · Brighter Female","Suara 4 · Wanita cerah"),
        uiLabel("Voice 5 · Alternate Male","Suara 5 · Lelaki alternatif"))
    val voiceIds=my.aksara.engine.voice.IlmuVoiceTransport.VOICES
    val routePicker=voiceDialog=="route"
    val captionEditor=voiceDialog=="caption"
    val captionsVisible = captionsEnabled
    val pickerBack=fluidityBackProgress(enabled=voiceDialog!=null,animated=aksaraMotionAllowed()){closeDialog()}
    var captionDraft by remember { mutableStateOf("") }
    val audioMotion=aksaraEffectsAllowed()&&!preview
    val phase=voiceWorkspacePhase(state)
    // The kittens hold on to the right edge, so what is written stands beside them.
    val wallpaper=LocalAksaraAppearance.current?.state?.wallpaper?:fallbackWallpaperId
    val peeking=!flatTheme&&liveWallpaperBase(wallpaper)=="a_parliament_of_kittens"
    val level=when(voiceWorkspacePhase(state)){
        "listening"->state.micLevel.coerceIn(0f,1f)
        "speaking"->(state.playbackLevel * state.volume).coerceIn(0f,1f)
        else->0f
    }
    val measuredLevel by animateFloatAsState(if(audioMotion)level else 0f,animationSpec=if(audioMotion)tween(95) else snap(),label="voice-measured-level")
    // The voice has a body: Sara, or the person's own character. Without her the ink speaks.
    val context=LocalContext.current
    val character=SaraCharacter.load(context).choice
    var bodiless by remember(character){mutableStateOf(false)}
    val embodied=character.voice&&!preview&&!bodiless
    val mood=remember(state.lastSpoken,phase){if(phase=="speaking"||state.phase=="speaking")SaraFeeling.of(state.lastSpoken.takeLast(140)) else Mood.CALM}
    val said by rememberUpdatedState(state)
    val feeling by rememberUpdatedState(mood)
    val lips by rememberUpdatedState(mouth)
    // A song that plays during the session: she dances to it while nobody speaks.
    val song=if(embodied&&character.sing)my.aksara.nativeapp.feature.chat.SongOnStage.song else null
    val playing by rememberUpdatedState(song)
    val lyrics=remember(song?.lyrics){SaraSong(song?.lyrics.orEmpty())}
    val sung by rememberUpdatedState(lyrics)
    BoxWithConstraints(Modifier.fillMaxSize()){
        ChatWallpaper(Modifier.fillMaxSize().hazeSource(voiceBackdrop))
        // Sara renders its own character material; ordinary voice chrome still inherits the global swatches.
        CompositionLocalProvider(LocalBackdrop provides voiceBackdrop){
        val compact=maxWidth<=360.dp
        val wide=maxHeight<520.dp&&maxWidth>maxHeight
        val side=maxOf(if(compact)8.dp else 11.dp,margins.horizontal)
        Box(Modifier.fillMaxSize().then(if(flatTheme && (voiceDialog!=null || voiceFocus>.001f)) Modifier.hazeSource(voiceScene) else Modifier).aksaraModalForeground(!flatTheme && (voiceDialog!=null || voiceFocus>.001f))) {
         Column(Modifier.fillMaxSize().safeDrawingPadding().padding(top=margins.top,bottom=margins.bottom)){
            // The shared Dynamic Island owns the live session status; reserve its space.
            Spacer(Modifier.height(48.dp))
            // A short, wide window puts the session on the left and the controls, scrolling if needed, on the right.
            VoicePanes(sideBySide=wide,modifier=Modifier.weight(1f),stage={stage->
            if(embodied)Box(stage){
                val source=remember(character){SaraCharacter.source(context,character)}
                val world=remember(wallpaper,flatTheme){SaraWorld.of(context,wallpaper,flatTheme)}
                // She stands beside the kittens. Room is kept for the words, so white letters never lie on a light dress and she does not move when they come.
                SaraFigure(source,SaraShot.WAIST,.16f,world,if(character.imported)character.name else "Sara",
                    Modifier.align(if(peeking)Alignment.BottomStart else Alignment.BottomCenter).fillMaxWidth(if(peeking).78f else 1f).fillMaxHeight().padding(bottom=if(captionsVisible&&!wide)108.dp else 0.dp),
                    instead={LaunchedEffect(Unit){bodiless=true}}){her->
                    val now=said
                    val workspace=voiceWorkspacePhase(now)
                    // The whole of her while it is quiet; whoever speaks sees her face from near.
                    her.room=!wide;her.near=now.phase=="thinking"||now.phase=="speaking"||workspace=="listening"&&now.micLevel>.15f
                    val tune=playing?.takeIf{it.moves&&!her.near}
                    if(tune!=null){her.listening=false;her.thinking=false;her.follow(tune,sung);return@SaraFigure}
                    her.music=false;her.singing=false;her.beat=Double.NaN
                    her.speaking=now.phase=="speaking"&&now.speaker&&now.volume>0f
                    her.listening=workspace=="listening"
                    her.thinking=now.phase=="thinking"
                    her.mood=feeling
                    val open=if(her.speaking)lips?.invoke(her.mouth)?:0f else 0f
                    if(open==0f)her.mouth.fill(0f)
                    her.level=open
                }
                val warning=listOf(uiStatusLabel(state.routeWarning),state.transcriptWarning).filter{it.isNotBlank()}
                val failure=if(actionableError!=null||state.phase in setOf("error","paused","reconnecting"))actionableError?:state.message else ""
                val words=captionsVisible&&(state.lastSpoken.isNotBlank()||state.lastHeard.isNotBlank())
                if(words||warning.isNotEmpty()||failure.isNotBlank())AksaraGlassSurface(Modifier.align(Alignment.BottomCenter).padding(horizontal=side).padding(bottom=12.dp).widthIn(max=420.dp).fillMaxWidth().semantics{testTag="voice-words"},
                    radius=26.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
                    Column(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=14.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        if(words&&state.lastSpoken.isNotBlank())AksaraText(voiceCaption(state.lastSpoken,if(wide)70 else 130),size=if(wide)15f else 18f,line=if(wide)21f else 25f,weight=600,color=AksaraColors.text)
                        if(words&&state.lastHeard.isNotBlank())Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            AksaraText(uiLabel("You","Kau")+" · "+voiceCaption(state.lastHeard,110),Modifier.weight(1f),size=12f,line=17f,color=AksaraColors.muted)
                            AksaraText(uiLabel("Correct","Betulkan"),Modifier.aksaraBouncyClick{captionDraft=state.lastHeard;voiceDialog="caption"}.padding(vertical=6.dp),size=12f,line=17f,weight=600,color=AksaraColors.foregroundInk)
                        }
                        warning.forEach{AksaraText(it,size=11f,line=15f,color=AksaraSemanticColour.warning)}
                        if(failure.isNotBlank())AksaraText(failure,size=12f,line=17f,color=AksaraSemanticColour.error)
                    }
                }
            } else Column(stage.padding(horizontal=if(peeking)20.dp else 26.dp),horizontalAlignment=if(peeking)Alignment.Start else Alignment.CenterHorizontally){
                Spacer(Modifier.weight(1f))
                androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(my.aksara.nativeapp.R.drawable.bisik_brand),"Aksara",Modifier.size(if(wide)64.dp else 96.dp).graphicsLayer{ scaleX=1f+measuredLevel*.1f;scaleY=scaleX })
                Spacer(Modifier.height(8.dp))
                VoiceInk({measuredLevel},audioMotion,if(flatTheme)AksaraColors.text else VoiceInkColour,if(flatTheme)Color.Transparent else VoiceInkHalo,
                    Modifier.fillMaxWidth(if(peeking).68f else .86f).height(if(wide)56.dp else 96.dp).semantics{testTag="voice-ink"})
                Column(Modifier.fillMaxWidth(if(peeking).56f else 1f).padding(top=8.dp),horizontalAlignment=if(peeking)Alignment.Start else Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                    val side=if(peeking)TextAlign.Start else TextAlign.Center
                    if(!preview && captionsVisible) {
                        if(state.lastSpoken.isNotBlank())AksaraText(voiceCaption(state.lastSpoken,if(wide)70 else 130),size=if(wide)15f else 19f,line=if(wide)21f else 27f,weight=600,color=AksaraColors.text,textAlign=side)
                        if(state.lastHeard.isNotBlank()) {
                            AksaraText(uiLabel("You","Kau")+" · " + voiceCaption(state.lastHeard,110),size=12f,line=17f,color=AksaraColors.muted,textAlign=side)
                            AksaraText(uiLabel("Correct","Betulkan"),Modifier.aksaraBouncyClick {
                                captionDraft=state.lastHeard;voiceDialog="caption"
                            }.padding(vertical=6.dp),size=12f,line=17f,weight=600,color=AksaraColors.foregroundInk)
                        }
                    }
                    if(!preview&&state.transcriptWarning.isNotBlank())AksaraText(state.transcriptWarning,size=11f,line=15f,color=AksaraSemanticColour.warning,textAlign=side)
                    if(state.routeWarning.isNotBlank()) AksaraText(uiStatusLabel(state.routeWarning),size=11f,line=15f,color=AksaraSemanticColour.warning,textAlign=side)
                    if(!preview && (actionableError!=null||state.phase in setOf("error","paused","reconnecting")))AksaraText(actionableError?:state.message,size=12f,line=17f,color=AksaraSemanticColour.error,textAlign=side)
                }
                Spacer(Modifier.weight(1.4f))
            }
            },controls={
            // One bar: settings, microphone, end, speaker, captions. Push-to-Talk stays in Settings > Audio.
            AksaraGlassSurface(Modifier.padding(horizontal=side).widthIn(max=420.dp).fillMaxWidth().height(76.dp),
                radius=999.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
                Row(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal=14.dp),horizontalArrangement=Arrangement.SpaceBetween,
                    verticalAlignment=Alignment.CenterVertically) {
                    my.aksara.nativeapp.feature.library.EditorialAction("tune",uiLabel("Voice settings","Tetapan suara"),{voiceDialog="tune"},Modifier.semantics{testTag="voice-tune"})
                    val holdDescription=uiLabel("Hold to speak","Tekan dan tahan untuk bercakap")
                    val pttDescription=uiLabel("Enable microphone for Push-to-Talk","Aktifkan mikrofon untuk Push-to-Talk")
                    val pttAction=uiLabel("Enable PTT microphone","Aktifkan mikrofon PTT")
                    val micDescription=if(state.mic)uiLabel("Mute microphone","Tutup mikrofon") else uiLabel("Unmute microphone","Buka mikrofon")
                    val speakerDescription=if(state.speaker)uiLabel("Mute speaker","Senyapkan suara") else uiLabel("Unmute speaker","Buka suara")
                    if(state.pushToTalk && !preview) {
                        AksaraGlassSurface(Modifier.size(56.dp)
                            .pointerInput(state.ready,state.mic,state.pushToTalk) {
                                detectTapGestures(onTap={ if(!state.mic)onMic() },onPress={
                                    if((state.ready||state.phase in setOf("paused","thinking","speaking")) && state.mic) {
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
                    my.aksara.nativeapp.feature.library.EditorialEnd("end",endCallDescription,onClose,Modifier.semantics{testTag="voice-end-session"},size=56.dp,iconSize=24.dp)
                    AksaraButton("",onSpeaker,Modifier.width(56.dp).semantics {
                        contentDescription=speakerDescription
                    },icon="speaker",height=56.dp,radius=999.dp,iconSize=24.dp)
                    my.aksara.nativeapp.feature.library.EditorialAction("captions",if(captionsVisible)uiLabel("Hide captions","Tutup sari kata") else uiLabel("Show captions","Tunjuk sari kata"),{onCaptions(!captionsVisible)},Modifier.semantics{testTag="voice-captions"},active=captionsVisible)
                }
            }
            if(state.pushToTalk) {
                AksaraText(if(voiceWorkspacePhase(state)=="listening")uiLabel("Listening to you…","Mendengar suara awak…") else
                    uiLabel("PTT active · hold the microphone to speak","PTT aktif · tahan ikon mikrofon untuk bercakap"),
                    Modifier.fillMaxWidth().padding(top=6.dp),size=10.5f,
                    color=AksaraColors.muted)
            }
            Spacer(Modifier.height(9.dp))
            })
        }
        } // Voice scene ends before the picker.
        val focused=AksaraModalFocusLayer(voiceScene,voiceFocus,Modifier.fillMaxSize())
        if(voiceDialog!=null)CompositionLocalProvider(LocalBackdrop provides voiceScene,LocalFocusedGlassBackdrop provides focused,LocalFluidityBackProgress provides pickerBack){
        Box(Modifier.fillMaxSize().aksaraQuietClick{voiceDialog=null},contentAlignment=Alignment.Center){
            AksaraGlassSurface(Modifier.padding(24.dp).widthIn(max=600.dp).fillMaxWidth().heightIn(max=540.dp).aksaraModalEntrance().fluidityBackTransform(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
                my.aksara.nativeapp.feature.chat.AksaraModalPages(Modifier.fillMaxWidth().heightIn(max=500.dp).then(if(tuning || modePicker || routePicker || languagePicker || voicePicker)Modifier.wrapContentHeight() else Modifier.height(if(captionEditor) 310.dp else 450.dp)).padding(18.dp),enabled=!modePicker||wide){
                    my.aksara.nativeapp.feature.chat.AksaraDialogHeader(
                        if(modePicker)uiLabel("Thinking Mode","Mod pemikiran") else if(captionEditor)uiLabel("Correct Transcript","Betulkan transkripsi") else if(languagePicker)uiLabel("Language","Bahasa") else if(tuning||voicePicker)uiLabel("Voice","Suara") else if(routePicker)uiLabel("Audio Devices","Peranti Audio") else uiLabel("Voice","Suara"),
                        onBack={closeDialog()},size=17f
                    )
                    
                    if(captionEditor) {
                        Spacer(Modifier.height(9.dp))
                        AksaraText(uiLabel("This sends your confirmed text as a new turn; the original audio is unchanged.","Ini menghantar teks yang kau sahkan sebagai giliran baharu; audio asal tidak diubah."),
                            size=10f,line=15f,color=AksaraColors.muted)
                        Spacer(Modifier.height(12.dp))
                        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=70.dp,max=140.dp),radius=13.dp){
                            BasicTextField(captionDraft,{captionDraft=it.take(32_000)},
                                Modifier.fillMaxWidth().padding(12.dp),
                                textStyle=AksaraTypography.style(13f,18f,color=uiTextColor(AksaraUnifiedGlass.primary)).copy(fontFamily=FluidityTypography.body),cursorBrush=SolidColor(uiAccent()))
                        }
                        Spacer(Modifier.height(12.dp))
                        AksaraButton(uiLabel("Send correction","Hantar pembetulan"),{
                            if(onCorrectCaption(captionDraft))voiceDialog=null
                        },Modifier.fillMaxWidth(),height=43.dp,radius=15.dp,
                            enabled=captionDraft.isNotBlank() && state.ready)
                    } else if(tuning){
                        Spacer(Modifier.height(9.dp))
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            Column(Modifier.weight(1f)){AksaraText(uiLabel("Thinking Mode","Mod pemikiran"),Modifier.fillMaxWidth(),size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center);Spacer(Modifier.height(4.dp));AksaraButton(my.aksara.nativeapp.feature.chat.thinkingModeLabel(mode),{voiceDialog="mode"},Modifier.fillMaxWidth(),size=11f,height=42.dp,radius=17.dp)}
                        }
                        Spacer(Modifier.height(8.dp))
                        AksaraText(uiLabel("Language","Bahasa"),Modifier.fillMaxWidth(),size=10f,line=14.5f,color=AksaraUnifiedGlass.secondary,textAlign=TextAlign.Center)
                        Spacer(Modifier.height(4.dp))
                        AksaraButton(spokenLanguageLabels.getValue(restoreVoiceSpokenLanguage(spokenLanguage)),{voiceDialog="language"},Modifier.fillMaxWidth().semantics{testTag="voice-language"},size=11f,height=42.dp,radius=17.dp)
                        Spacer(Modifier.height(8.dp))
                        AksaraButton(voiceLabels[voiceIds.indexOf(selectedVoice).coerceAtLeast(0)],{voiceDialog="voice"},Modifier.fillMaxWidth(),size=11f,height=42.dp,radius=17.dp)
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
                    } else if(voicePicker){
                        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(voiceLabels,voiceLabels[voiceIds.indexOf(selectedVoice).coerceAtLeast(0)],vertical=true){choice->
                            val next=voiceLabels.indexOf(choice)
                            if(next>=0)onVoice(voiceIds[next])
                            voiceDialog="tune"
                        }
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
                        AksaraText(uiLabel("PCM MIC 16 kHz · output 48 kHz · frame ","PCM MIC 16 kHz · output 48 kHz · bingkai ")+state.captureFrameMs+"ms",
                            size=10f,color=AksaraColors.muted)
                        AksaraText("AEC "+(if(state.echoCancellation)"ON" else uiLabel("Unavailable","Belum tersedia"))+
                            " · Noise "+(if(state.noiseSuppression)"ON" else "OFF")+
                            " · AGC "+(if(state.automaticGainControl)"ON" else "OFF")+
                            uiLabel(" · MIC level "," · Aras MIC ")+(state.micLevel*100).toInt()+"%",
                            size=10f,color=AksaraColors.muted)
                        val trace=state.trace;val turns=trace.turns
                        AksaraText(uiLabel("Turns · this conversation","Giliran · perbualan ini"),size=12f,weight=600)
                        AksaraText(uiLabel("Microphones / connections / recordings on this phone","Mikrofon / sambungan / rakaman pada telefon")+": "+trace.captures+" / "+trace.connections+" / "+trace.androidRecordings,size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Voice likelihood / room noise / device rate","Kemungkinan suara / bunyi bilik / kadar peranti")+": "+(trace.speechProbability*100).toInt()+"% / "+trace.noiseFloorDb.toInt()+" dBFS / "+(trace.deviceSampleRate?.let{"$it Hz"}?:uiLabel("Unavailable","Tiada ukuran")),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Heard / sent / asked","Didengar / dihantar / ditanya")+": "+turns.opened+" / "+turns.committed+" / "+turns.submitted,size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Not speech / doubtful text / late results","Bukan suara / teks diragui / keputusan lewat")+": "+turns.notSpeech+" / "+turns.doubtful+" / "+turns.stale,size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Interruptions / answers resumed / route changes","Pencelahan / jawapan disambung / tukar laluan")+": "+turns.held+" / "+turns.resumed+" / "+trace.routeChanges,size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Sound lost / longest wait","Bunyi hilang / tunggu paling lama")+": "+trace.soundLost+" / "+trace.longestReadGapMs+" ms",size=10f,color=AksaraColors.muted)
                        trace.transitions.takeLast(8).let{recent->
                            val last=recent.lastOrNull()?.atMs?:0L
                            recent.forEach{AksaraText("-"+(last-it.atMs)+" ms · "+it.from.wire+" → "+it.to.wire+" · "+it.why.take(60),size=10f,color=AksaraColors.muted)}
                        }
                        val latency=state.latency
                        val asr=state.asrMetrics
                        val unavailable=uiLabel("Unavailable","Tiada ukuran")
                        fun ms(value:Long?)=value?.let{"${it}ms"}?:unavailable
                        fun count(value:Long?)=value?.toString()?:unavailable
                        AksaraText(uiLabel("Voice latency · current turn","Latensi suara · giliran semasa"),size=12f,weight=600)
                        AksaraText(uiLabel("ASR setup / gateway admission","Persediaan ASR / kemasukan gateway")+": "+ms(asr.setupMs)+" / "+ms(asr.admissionMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Speech stop → transcript / upstream final","Pertuturan berhenti → transkrip / akhir upstream")+": "+ms(latency.asrFinalMs)+" / "+ms(latency.gatewayAsrFinalMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Transcript → first text / model done","Transkrip → teks pertama / model siap")+": "+ms(latency.firstModelTextMs)+" / "+ms(latency.modelCompleteMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("GLM gateway admission / provider first / total","Kemasukan gateway GLM / teks provider / jumlah")+": "+ms(latency.gatewayGlmAdmissionMs)+" / "+ms(latency.gatewayGlmFirstTextMs)+" / "+ms(latency.gatewayGlmCompletionMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Transcript → TTS dispatch / TTS → first PCM","Transkrip → hantar TTS / TTS → PCM pertama")+": "+ms(latency.firstTtsRequestMs)+" / "+ms(latency.firstPcmMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("TTS gateway admission / upstream headers / PCM","Kemasukan gateway TTS / header upstream / PCM")+": "+ms(latency.gatewayAdmissionMs)+" / "+ms(latency.gatewayTtsHeaderMs)+" / "+ms(latency.gatewayFirstPcmMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Transcript → native write / playback head","Transkrip → tulis audio / kepala playback")+": "+ms(latency.firstNativeWriteMs)+" / "+ms(latency.firstPlaybackMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("Speech stop → native playback (not acoustic)","Pertuturan berhenti → playback native (bukan akustik)")+": "+ms(latency.endToPlaybackMs),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("ASR socket commits / finals / PCM frames","Commit ASR / final / bingkai PCM")+": "+count(asr.commitCount)+" / "+count(asr.finalCount)+" / "+count(asr.pcmFrameCount),size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("GLM provider dispatches / TTS requests","Penghantaran provider GLM / permintaan TTS")+": "+(latency.glmDispatchCount?.toString()?:uiLabel("Unavailable","Tiada ukuran"))+" / "+latency.ttsRequests,size=10f,color=AksaraColors.muted)
                        AksaraText(uiLabel("TTS input characters / last upstream completion / playback underruns","Aksara input TTS / akhir upstream / gangguan playback")+": "+latency.ttsRequestedCharacters+" / "+ms(latency.lastTtsUpstreamCompleteMs)+" / "+(latency.playbackUnderruns?.toString()?:uiLabel("Unavailable","Tiada ukuran")),size=10f,color=AksaraColors.muted)
                        }
                    } else if(modePicker){
                        my.aksara.nativeapp.feature.chat.ThinkingModeSelector(mode,onMode=onMode)
                    } else if(languagePicker){
                        my.aksara.nativeapp.feature.chat.AksaraGlobalSelector(VoiceSpokenLanguages.map{spokenLanguageLabels.getValue(it)},spokenLanguageLabels.getValue(restoreVoiceSpokenLanguage(spokenLanguage)),vertical=true){choice->
                            VoiceSpokenLanguages.firstOrNull{spokenLanguageLabels[it]==choice}?.let(onSpokenLanguage)
                            voiceDialog="tune"
                        }
                    }
                }
            }
        }
        } // Exclusive picker host
        }
    }
}

/** Ink on a picture: dark as in Aksara's mark, with a breath of light around it so that it is seen on a dark one too. */
private val VoiceInkColour=Color(0xFF241A14)
private val VoiceInkHalo=Color(0x2EFFF1DE)
/** The end of what was said, from the start of a word. */
internal fun voiceCaption(text:String,limit:Int):String {
    val said=text.trim()
    return if(said.length<=limit)said else said.takeLast(limit).let{it.substring(it.indexOf(' ')+1)}
}

@Composable private fun VoicePanes(sideBySide:Boolean,modifier:Modifier,stage:@Composable (Modifier)->Unit,controls:@Composable ColumnScope.()->Unit) {
    if(sideBySide) Row(modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        stage(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),content=controls)
    } else Column(modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally) {
        stage(Modifier.fillMaxWidth().weight(1f))
        Column(Modifier.widthIn(max=600.dp).fillMaxWidth(),content=controls)
    }
}
