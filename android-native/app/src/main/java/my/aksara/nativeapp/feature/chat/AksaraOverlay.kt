package my.aksara.nativeapp.feature.chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.*
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.storage.Message
import dev.chrisbanes.haze.*
import my.aksara.nativeapp.feature.voice.VoiceContent
import my.aksara.nativeapp.feature.voice.VoiceScreen
import my.aksara.engine.voice.VoiceState
import my.aksara.engine.voice.VoiceContextTurn
import my.aksara.nativeapp.feature.studio.StudioContent
import my.aksara.nativeapp.feature.library.NovelContent

@Composable fun AksaraOverlay(kind:String,state:ChatState,onClose:()->Unit,onNavigate:(String)->Unit,onRefresh:()->Unit,
    onMode:(String)->Unit,onAsk:(String)->Unit,onMemory:(Boolean,String)->Unit={_,_->},
    onVoiceTurns:(List<VoiceContextTurn>)->Unit={},
    onExportSessions:()->Unit={},onImportSessions:()->Unit={},
    onExportSession:(String?)->Unit={},onDeleteSession:suspend(String)->Boolean={false},
    composerDraft:String="",
    onSaveDraft:suspend(String)->Boolean={false},
    onRemoveDraft:suspend(String)->Boolean={false},
    onUseDraft:(String)->Unit={},
    onEraseLocal:suspend()->Boolean={false},
    onVoiceState:(String,Boolean)->Unit={_,_->},
    selectedAnswer:Message?=null,onAttachWorkspace:(android.net.Uri)->Unit={},onClearMemory:()->Unit={onMemory(false,"")}) {
    if(kind in setOf("voice","voice-audio")){VoiceContent(onClose,state.mode,onMode,state.messages,state.memoryEnabled,if(state.memoryEnabled)NativeMemoryIntegrity.voiceNotes(state.memoryNotes,state.learning) else "",onVoiceTurns,onStatus=onVoiceState,initialRoutePicker=kind=="voice-audio",factStamps=state.learning.factStamps);return}
    if(kind=="voice-fixture"){VoiceScreen(VoiceState(phase="preview"),onClose,preview=true);return}
    if(kind=="memory-session-manager") {
        AksaraSessionManager(state,onClose,onExportSessions=onExportSessions,
            onExportSession=onExportSession,onImportSessions=onImportSessions,
            onDeleteSession=onDeleteSession)
        return
    }
    if(kind=="settings" || kind.startsWith("settings:")){
        AksaraSettings(state,composerDraft,onClose,onMemory,
            onExportSessions,onImportSessions,onSaveDraft,onRemoveDraft,onUseDraft,
            onEraseLocal,onVoice={onNavigate("voice-permission-audio")},onAsk=onAsk,initialSection=kind.substringAfter("settings:",""),onAdaptive={onNavigate("connection")},onSessions={onNavigate("memory-session-manager")},onConnectors={onNavigate("connectors")},onClearMemory=onClearMemory)
        return
    }
    if(kind=="explorer") {
        my.aksara.nativeapp.core.linux.CortexSharedWorkspace(onClose,onAttachWorkspace)
        return
    }
    val margins=aksaraDeviceMargins()
    val haze=LocalBackdrop.current
    // Modal lens samples the original scene.
    val passiveDialog=kind !in setOf("voice","voice-audio")
    val animateClose=passiveDialog&&aksaraMotionAllowed()&&!state.busy
    var closing by remember(kind){mutableStateOf(false)}
    var expandedProviderId by remember(kind){mutableStateOf("")}
    val latestClose by rememberUpdatedState(onClose)
    val requestClose:()->Unit={
        if(expandedProviderId.isNotBlank())expandedProviderId=AdaptiveMenuRoutes.parent(expandedProviderId)
        else if(!closing){
            if(animateClose)closing=true else onClose()
        }
    }
    LaunchedEffect(kind,closing){
        if(closing){
            kotlinx.coroutines.delay(AksaraMotionTokens.exitMs.toLong())
            latestClose()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h=maxHeight
        Box(Modifier.fillMaxSize().background(AksaraModalStyle.scrim).clickable(onClick=requestClose))
        fluidityBackProgress(enabled=expandedProviderId.isNotBlank(),animated=aksaraMotionAllowed()){expandedProviderId=AdaptiveMenuRoutes.parent(expandedProviderId)}
        val compactConnection=kind=="connection"
        val wrapModal=kind in setOf("thinking","voice-permission","voice-permission-audio")||compactConnection
        val height=when(kind){"response-details"->minOf(600.dp,h-36.dp);"connection"->minOf(if(expandedProviderId.isBlank()||expandedProviderId==AdaptiveMenuRoutes.FREE||expandedProviderId==AdaptiveMenuRoutes.DREAMING) 650.dp else 315.dp,h-36.dp);"thinking"->minOf(if(state.nativeTrace==null)370.dp else 470.dp,h-36.dp);"voice-permission","voice-permission-audio"->280.594.dp;"studio","studio-video"->minOf(800.dp,h-24.dp);"novel"->minOf(750.dp,h-32.dp);else->minOf(650.dp,h-60.dp)}
        val side=when(kind){"voice-permission"->15.dp;else->17.dp}+4.dp
        CompositionLocalProvider(LocalBackdrop provides haze) {
        AksaraGlassSurface(Modifier.align(Alignment.Center).padding(horizontal=side).widthIn(max=680.dp).fillMaxWidth().heightIn(max=h-maxOf(28.dp,margins.top+margins.bottom+16.dp)).then(if(wrapModal) Modifier.wrapContentHeight().then(if(compactConnection)Modifier.heightIn(max=height) else Modifier) else Modifier.height(height)).then(if(compactConnection && expandedProviderId.isBlank()) Modifier.adaptiveOverviewEntrance() else Modifier.aksaraModalEntrance()).then(if(passiveDialog)Modifier.aksaraMotionDismiss(closing) else Modifier).fluidityBackTransform().testTag("aksara-glass-modal").clickable(enabled=false){},
            radius=if(kind=="voice-permission")24.dp else AksaraModalStyle.radius,blur=AksaraModalStyle.blur,
            role=LiquidGlassRole.Modal,
            border=AksaraModalStyle.border) {
            AksaraModalPages((if(wrapModal) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).then(Modifier.padding(if(kind=="voice-permission")18.dp else 16.dp)),enabled=kind in setOf("voice-permission","voice-permission-audio")) {
                if(kind in setOf("voice-permission","voice-permission-audio")) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                        AksaraGlassSurface(Modifier.size(44.dp),radius=999.dp) { AksaraIcon("mic",Modifier.align(Alignment.Center).size(22.dp)) }
                        AksaraText(uiLabel("Enable microphone","Aktifkan mikrofon"),size=17f,line=22.1f,weight=600,family=AksaraTypography.heading)
                    }
                    Spacer(Modifier.height(17.dp))
                    AksaraText(uiLabel("Aksara needs microphone permission to listen. Audio is only sent to Gemini Live during an active voice session.","Aksara perlukan izin mikrofon untuk mendengar kau. Audio hanya dihantar ke Gemini Live apabila sesi suara aktif."),size=13f,line=21.45f,weight=500)
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        AksaraButton(uiLabel("Cancel","Batal"),onClose,Modifier.weight(.37f))
                        AksaraButton(uiLabel("Enable Microphone","Aktifkan Mikrofon"),{onNavigate(if(kind=="voice-permission-audio")"voice-audio" else "voice")},Modifier.weight(.63f))
                    }
                } else {
                    val title=when(kind){"response-details"->"Intelligence Inspector";"connection"->"AI Models";"thinking"->"AI Models";"studio"->"Generate Image";"studio-video"->"Generate Video";"novel"->"Baca Novel";else->kind}
                    AksaraDialogHeader(AdaptiveMenuRoutes.title(expandedProviderId) ?: if(AdaptiveMenuRoutes.isHybrid(expandedProviderId)||kind=="thinking")title else if(kind in setOf("connection","thinking") && expandedProviderId.isNotBlank())ProviderIdentity.of(expandedProviderId)?.name?:expandedProviderId else title,onBack=requestClose)
                    when(kind) {
                        "response-details" -> AksaraIntelligenceInspector(state,selectedAnswer)
                        "connection" -> Column(Modifier.fillMaxWidth().weight(1f,fill=false)) {
                            AdaptiveAccessContent(state,onRefresh,expandedId=expandedProviderId,
                                onExpandedChange={expandedProviderId=it},onMode=onMode)
                        }
                        "studio","studio-video" -> {
                            val image=uiLabel("Image","Imej")
                            val video="Video"
                            AksaraGlobalSelector(listOf(image,video),if(kind=="studio")image else video){choice->
                                onNavigate(if(choice==image)"studio" else "studio-video")
                            }
                            if(kind=="studio")StudioContent() else my.aksara.nativeapp.feature.studio.video.GenerateVideoContent()
                        }
                        "novel" -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { NovelContent() }
                        "thinking" -> {
                            Spacer(Modifier.height(12.dp))
                            Column(Modifier.fillMaxWidth().weight(1f,fill=false)) {
                                AdaptiveAccessContent(state,onRefresh,expandedId=expandedProviderId,
                                    onExpandedChange={expandedProviderId=it},onMode=onMode)
                            }
                        }
                    }
                }
            }
        }
        }
        if(closing) Box(Modifier.matchParentSize().pointerInput(Unit){
            awaitPointerEventScope { while(true){awaitPointerEvent().changes.forEach{it.consume()}} }
        })
    }
}

/** Fast, spring-style entrance scoped to the Adaptive AI overview only. */
@Composable
private fun Modifier.adaptiveOverviewEntrance(): Modifier {
    val allowMotion = aksaraMotionAllowed()
    if(!allowMotion) return this
    val scale = remember { Animatable(.94f) }
    LaunchedEffect(Unit) {
        scale.animateTo(1f, keyframes {
            durationMillis = 220
            1.012f at 145
            1f at 220
        })
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        alpha = ((scale.value - .94f) / .06f).coerceIn(.65f, 1f)
    }
}
