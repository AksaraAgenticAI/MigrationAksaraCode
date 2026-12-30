package my.aksara.nativeapp.feature.chat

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
    if(kind=="connection"||kind=="thinking") {
        var expandedProviderId by remember(kind){mutableStateOf("")}
        val ilmu=remember(kind){IlmuCheck()}
        fun back(){if(expandedProviderId.isNotBlank())expandedProviderId=AdaptiveMenuRoutes.parent(expandedProviderId) else onClose()}
        val progress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack={back()})
        CompositionLocalProvider(LocalFluidityBackProgress provides progress) {
            AksaraGlassModal(onClose={back()},preferredHeight=Dp.Unspecified,open=true) {
                Column(Modifier.fillMaxWidth().padding(horizontal=10.dp)) {
                    AksaraDialogHeader(AdaptiveMenuRoutes.title(expandedProviderId)?:"AI Models",onBack={back()},
                        onRefresh=adaptiveRefresh(expandedProviderId,state,ilmu,onRefresh))
                    Spacer(Modifier.height(10.dp))
                    Column(Modifier.fillMaxWidth().weight(1f,fill=false)) {
                        AdaptiveAccessContent(state,onRefresh,expandedId=expandedProviderId,onExpandedChange={expandedProviderId=it},overviewScrollable=true,ilmu=ilmu,onMode=onMode)
                    }
                }
            }
        }
        return
    }
    val voiceConfirmation=kind in my.aksara.nativeapp.feature.voice.VoiceEntryPolicy.confirmationRoutes
    val compactVoiceConfirmation=kind=="voice-permission"||kind==my.aksara.nativeapp.feature.voice.VoiceEntryPolicy.EXTERNAL_CONFIRM
    val margins=aksaraDeviceMargins()
    val haze=LocalBackdrop.current
    // Modal lens samples the original scene.
    val passiveDialog=kind !in setOf("voice","voice-audio")
    val hosted=LocalFluidPage.current!=null
    val animateClose=passiveDialog&&aksaraMotionAllowed()&&!state.busy
    var closing by remember(kind){mutableStateOf(false)}
    val latestClose by rememberUpdatedState(onClose)
    val requestClose:()->Unit={
        if(!closing){
            if(animateClose&&!hosted)closing=true else onClose()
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
        Box(Modifier.fillMaxSize().clickable(onClick=requestClose))
        val wrapModal=voiceConfirmation
        val height=when(kind){"response-details"->minOf(600.dp,h-36.dp);"voice-permission","voice-permission-audio","voice-external-confirm"->280.594.dp;"studio","studio-video"->minOf(800.dp,h-24.dp);"novel"->minOf(750.dp,h-32.dp);else->minOf(650.dp,h-60.dp)}
        val side=(if(compactVoiceConfirmation)15.dp else 17.dp)+4.dp
        CompositionLocalProvider(LocalBackdrop provides haze) {
        AksaraGlassSurface(Modifier.align(Alignment.Center).padding(horizontal=side).widthIn(max=680.dp).fillMaxWidth().heightIn(max=h-maxOf(28.dp,margins.top+margins.bottom+16.dp)).then(if(wrapModal) Modifier.wrapContentHeight() else Modifier.height(height)).aksaraModalEntrance().then(if(passiveDialog)Modifier.aksaraMotionDismiss(closing) else Modifier).fluidityBackTransform().testTag("aksara-glass-modal").clickable(enabled=false){},
            radius=if(compactVoiceConfirmation)24.dp else AksaraModalStyle.radius,blur=AksaraModalStyle.blur,
            role=LiquidGlassRole.Modal,
            border=AksaraModalStyle.border) {
            AksaraModalPages((if(wrapModal) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).then(Modifier.padding(if(compactVoiceConfirmation)18.dp else 16.dp)),enabled=voiceConfirmation) {
                if(voiceConfirmation) {
                    val context=androidx.compose.ui.platform.LocalContext.current
                    val cloudAllowed=my.aksara.nativeapp.feature.voice.IlmuVoiceConsent.allowed(context)
                    val external=kind==my.aksara.nativeapp.feature.voice.VoiceEntryPolicy.EXTERNAL_CONFIRM
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)) {
                        AksaraGlassSurface(Modifier.size(44.dp),radius=999.dp) { AksaraIcon("mic",Modifier.align(Alignment.Center).size(22.dp)) }
                        AksaraText(if(external||!cloudAllowed)uiLabel("Start Voice Chat","Mulakan Voice Chat") else uiLabel("Enable microphone","Aktifkan mikrofon"),size=17f,line=22.1f,weight=600,family=AksaraTypography.heading)
                    }
                    Spacer(Modifier.height(17.dp))
                    AksaraText(uiLabel("Microphone audio and selected reading text go to ILMU AI through the Aksara gateway only when you use cloud voice. You can revoke ILMU Voice Data in Privacy. Nothing is sent just by opening this screen.","Audio mikrofon dan teks bacaan terpilih dihantar kepada ILMU AI melalui gateway Aksara hanya semasa kau menggunakan suara cloud. Izin Data Suara ILMU boleh ditarik balik di Privasi. Tiada data dihantar dengan membuka skrin ini sahaja."),size=13f,line=21.45f,weight=500)
                    Spacer(Modifier.height(22.dp))
                    Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        AksaraButton(uiLabel("Cancel","Batal"),onClose,Modifier.weight(.37f))
                        AksaraButton(if(!cloudAllowed) uiLabel("Allow ILMU & Start","Benarkan ILMU & Mula") else uiLabel("Start","Mula"),{
                            // The explicit in-app button is the only admission for an external voice launch or a new recipient.
                            if(!cloudAllowed)my.aksara.nativeapp.feature.voice.IlmuVoiceConsent.set(context,true)
                            onNavigate(if(kind=="voice-permission-audio")"voice-audio" else "voice")
                        },Modifier.weight(.63f))
                    }
                } else {
                    val title=when(kind){"response-details"->"Intelligence Inspector";"studio"->"Generate Image";"studio-video"->"Generate Video";"novel"->"Baca Novel";else->kind}
                    AksaraDialogHeader(title,onBack=requestClose)
                    when(kind) {
                        "response-details" -> AksaraIntelligenceInspector(state,selectedAnswer)
                        "studio","studio-video" -> {
                            val image=uiLabel("Image","Imej")
                            val video="Video"
                            AksaraGlobalSelector(listOf(image,video),if(kind=="studio")image else video){choice->
                                onNavigate(if(choice==image)"studio" else "studio-video")
                            }
                            if(kind=="studio")StudioContent() else my.aksara.nativeapp.feature.studio.video.GenerateVideoContent()
                        }
                        "novel" -> Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) { NovelContent() }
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
