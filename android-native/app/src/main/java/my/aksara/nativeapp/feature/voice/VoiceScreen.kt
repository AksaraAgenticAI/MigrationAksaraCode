package my.aksara.nativeapp.feature.voice

import androidx.compose.foundation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
    "listening" -> if(!state.mic) "muted" else if(state.ready && (!state.pushToTalk || state.talkHeld) && state.capturingAudio) "listening" else "active"
    "speaking" -> if(state.speaker && state.volume>0f && state.playbackWriting) "speaking" else "active"
    "paused" -> if(!state.mic && !state.parked) "muted" else "paused"
    else -> state.phase
}

@Composable fun VoiceScreen(state:VoiceState,onMic:()->Unit={},onSpeaker:()->Unit={},
    onVolume:(Float)->Unit={},mode:String="cahaya",onMode:(String)->Unit={},
    onAudioRoute:(Int?)->Unit={},onPushToTalk:(Boolean)->Unit={},
    onTalkHeld:(Boolean)->Unit={},onCorrectCaption:(String)->Boolean={false},
    captionsEnabled:Boolean=false,onCaptions:(Boolean)->Unit={},preview:Boolean=false,initialRoutePicker:Boolean=false,actionableError:String?=null,
    spokenLanguage:String="ms-MY",onSpokenLanguage:(String)->Unit={},selectedVoice:String="voice_1",onVoice:(String)->Unit={},mouth:((FloatArray)->Float)?=null,speed:Int=100,onSpeed:(Int)->Unit={}){
    val margins=aksaraDeviceMargins()
    val voiceBackdrop=remember{HazeState()}
    val flatTheme=aksaraFlatTheme()
    val flatVoiceScene=remember { HazeState() }
    val voiceScene=if(flatTheme) flatVoiceScene else voiceBackdrop
    // The correction of a transcript is a dialog over the page; the settings are a part of it that rises from the bar.
    var voiceDialog by remember{mutableStateOf<String?>(null)}
    val captionEditor=voiceDialog=="caption"
    val voiceFocus by aksaraModalFocusProgress(voiceDialog!=null)
    fun closeDialog(){voiceDialog=null}
    var panel by remember{mutableStateOf<VoicePanelPage?>(if(initialRoutePicker)VoicePanelPage.DEVICE else null)}
    var panelPage by remember{mutableStateOf(panel?:VoicePanelPage.VOICE)}
    panel?.let{panelPage=it}
    val panelShown=aksaraModalFocusProgress(panel!=null)
    val panelPlace=remember{mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)}
    val captionsVisible = captionsEnabled
    val pickerBack=fluidityBackProgress(enabled=voiceDialog!=null||panel!=null,animated=aksaraMotionAllowed()){
        if(voiceDialog!=null)closeDialog()
        else panel=when(panel){VoicePanelPage.DIAGNOSTICS->VoicePanelPage.DEVICE;VoicePanelPage.DEVICE->VoicePanelPage.VOICE;else->null}
    }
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
    val settingsOpen by rememberUpdatedState(panel!=null)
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
            VoicePanes(sideBySide=wide,modifier=Modifier.weight(1f),stage={place->
            // Nothing of her is seen through the settings; what is written there stands on clear glass.
            val stage=place.voiceBehind(panelPlace,panelShown).then(if(panel!=null)Modifier.aksaraQuietClick{panel=null} else Modifier)
            if(embodied)Box(stage){
                val source=remember(character){SaraCharacter.source(context,character)}
                val world=remember(wallpaper,flatTheme){SaraWorld.of(context,wallpaper,flatTheme)}
                // She stands beside the kittens. Room is kept for the words, so white letters never lie on a light dress and she does not move when they come.
                SaraFigure(source,SaraShot.WAIST,.16f,world,if(character.imported)character.name else "Sara",
                    Modifier.align(if(peeking)Alignment.BottomStart else Alignment.BottomCenter).fillMaxWidth(if(peeking).78f else 1f).fillMaxHeight().padding(bottom=if(captionsVisible&&!wide)108.dp else 0.dp).voiceAside(panelPlace,panelShown),
                    instead={LaunchedEffect(Unit){bodiless=true}}){her->
                    val now=said
                    val workspace=voiceWorkspacePhase(now)
                    // The whole of her while it is quiet; whoever speaks sees her face from near.
                    her.room=!wide;her.near=settingsOpen||now.phase=="thinking"||now.phase=="speaking"||workspace=="listening"&&now.micLevel>.15f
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
                val failure=if(actionableError!=null||phase in setOf("error","paused","reconnecting"))actionableError?:state.message else ""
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
                    if(!preview && (actionableError!=null||phase in setOf("error","paused","reconnecting")))AksaraText(actionableError?:state.message,size=12f,line=17f,color=AksaraSemanticColour.error,textAlign=side)
                }
                Spacer(Modifier.weight(1.4f))
            }
            },controls={
            VoiceBar(state,{measuredLevel},audioMotion,preview,panel!=null,{panel=if(panel==null)VoicePanelPage.VOICE else null},onMic,onTalkHeld,
                Modifier.padding(horizontal=side).widthIn(max=420.dp))
            Spacer(Modifier.height(9.dp))
            })
        }
        if(panel!=null||panelShown.value>.002f)CompositionLocalProvider(LocalFluidityBackProgress provides pickerBack){
            val risen=voiceRise(panelShown)
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top=margins.top+48.dp,bottom=margins.bottom)){
                // Beside the bar in a short, wide window; above it everywhere else.
                Box(if(wide)Modifier.align(Alignment.CenterStart).fillMaxWidth(.5f).padding(start=side,end=side,bottom=9.dp) else Modifier.align(Alignment.BottomCenter).padding(start=side,end=side,bottom=95.dp)){
                    VoiceSettingsPanel(panelPage,{panel=it},state,selectedVoice,onVoice,spokenLanguage,onSpokenLanguage,mode,onMode,onSpeaker,onVolume,speed,onSpeed,captionsVisible,onCaptions,onAudioRoute,
                        Modifier.widthIn(max=420.dp).fillMaxWidth().onGloballyPositioned{panelPlace.value=it.boundsInRoot()}.then(risen).fluidityBackTransform())
                }
            }
        }
        } // Voice scene ends before the picker.
        val focused=AksaraModalFocusLayer(voiceScene,voiceFocus,Modifier.fillMaxSize())
        if(voiceDialog!=null)CompositionLocalProvider(LocalBackdrop provides voiceScene,LocalFocusedGlassBackdrop provides focused,LocalFluidityBackProgress provides pickerBack){
        Box(Modifier.fillMaxSize().aksaraQuietClick{voiceDialog=null},contentAlignment=Alignment.Center){
            AksaraGlassSurface(Modifier.padding(24.dp).widthIn(max=600.dp).fillMaxWidth().heightIn(max=540.dp).aksaraModalEntrance().fluidityBackTransform(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent){
                my.aksara.nativeapp.feature.chat.AksaraModalPages(Modifier.fillMaxWidth().heightIn(max=500.dp).height(310.dp).padding(18.dp)){
                    my.aksara.nativeapp.feature.chat.AksaraDialogHeader(uiLabel("Correct Transcript","Betulkan transkripsi"),onBack={closeDialog()},size=17f)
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
                    }
                }
            }
        }
        } // Exclusive picker host
        }
    }
}

/** Takes what lies under the risen settings out of the picture, as far as they have risen. */
private fun Modifier.voiceBehind(panel:State<androidx.compose.ui.geometry.Rect>,shown:State<Float>):Modifier=composed{
    val place=remember{arrayOf<androidx.compose.ui.layout.LayoutCoordinates?>(null)}
    onGloballyPositioned{place[0]=it}.graphicsLayer{
        compositingStrategy=if(shown.value>.002f)CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent{
        drawContent()
        val risen=shown.value.coerceIn(0f,1f)
        val own=place[0]?.takeIf{it.isAttached}?.boundsInRoot()
        if(risen>.002f&&own!=null)panel.value.translate(-own.left,-own.top).let{
            drawRoundRect(Color.Black,it.topLeft,it.size,androidx.compose.ui.geometry.CornerRadius(28.dp.toPx()),alpha=risen,blendMode=BlendMode.DstOut)
            // Nor is the hem of her dress seen between the settings and the bar.
            val below=it.top+28.dp.toPx()
            if(below<size.height)drawRect(Color.Black,androidx.compose.ui.geometry.Offset(0f,below),androidx.compose.ui.geometry.Size(size.width,size.height-below),alpha=risen,blendMode=BlendMode.DstOut)
        }
    }
}
/** Where her face goes while the settings are open: how large the picture still is and where her eyes are, or null without room for a face. */
internal fun voiceAside(top:Float,height:Float,panelTop:Float,least:Float):Pair<Float,Float>? {
    val room=panelTop-top
    if(room<least||height<=0f)return null
    val size=(room*.96f/((CROWN+CHIN)*height)).coerceAtMost(1f)
    return size to panelTop-CHIN*height*size
}
/** From her eyes to the top of her hair and to below her chin, in parts of the picture when the camera is near. */
internal const val CROWN=.18f
internal const val CHIN=.14f
/** She steps back and up as the settings rise, so that her face is seen above them. Only the finished picture is moved. */
private fun Modifier.voiceAside(panel:State<androidx.compose.ui.geometry.Rect>,shown:State<Float>):Modifier=composed{
    val own=remember{mutableStateOf(androidx.compose.ui.geometry.Rect.Zero)}
    val eyes=SaraShot.WAIST.head
    onGloballyPositioned{own.value=it.boundsInRoot()}.graphicsLayer{
        val risen=shown.value
        val at=if(risen>.002f)voiceAside(own.value.top,own.value.height,panel.value.top,72.dp.toPx()) else null
        transformOrigin=TransformOrigin(.5f,eyes)
        if(at!=null){scaleX=1f+(at.first-1f)*risen;scaleY=scaleX;translationY=(at.second-own.value.top-own.value.height*eyes)*risen}
    }
}
private fun voiceRise(shown:State<Float>):Modifier=Modifier.graphicsLayer{
    val risen=shown.value
    alpha=risen.coerceIn(0f,1f);translationY=(1f-risen)*28.dp.toPx();scaleX=.97f+.03f*risen;scaleY=scaleX
    transformOrigin=TransformOrigin(.5f,1f)
}

/** Ink on a picture: dark as in Aksara's mark, with a breath of light around it so that it is seen on a dark one too. */
private val VoiceInkColour=Color(0xFF241A14)
private val VoiceInkHalo=Color(0x2EFFF1DE)
/** The end of what was said, from the start of a word and without formatting marks, of which a pair may still be open. */
internal fun voiceCaption(text:String,limit:Int):String {
    val said=plainMessagePreview(text).replace("**","").replace("`","")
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
