package my.aksara.nativeapp.feature.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandIn
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext

internal class WorkspaceNavigation(val navigate:(Int)->Unit) {
    var requestedSlot by mutableStateOf<String?>(null)
        private set
    fun today(){ requestedSlot=null; navigate(0) }
    fun chat(){ requestedSlot=null; navigate(1) }
    fun linux(slot:String?=null) { requestedSlot=slot; navigate(2) }
    fun consumeSlot(){requestedSlot=null}
}
internal val LocalWorkspaceSelection=staticCompositionLocalOf<State<Float>?>{null}
internal val LocalWorkspaceNavigation=staticCompositionLocalOf<WorkspaceNavigation?>{null}

@Composable internal fun AksaraWorkspaceSwitch(linux:Boolean,modifier:Modifier=Modifier) {
    val navigation=LocalWorkspaceNavigation.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    // Keep the allocated header slot and its center; narrow only the glass and its hit area.
    Box(modifier,contentAlignment=Alignment.Center) {
    AksaraGlassSurface(Modifier.fillMaxWidth(.88f).height(40.dp),radius=999.dp,blur=1.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(3.dp)) {
        val sharedPosition=LocalWorkspaceSelection.current
        val position by animateFloatAsState(if(linux)1f else 0f,animationSpec=if(aksaraMotionAllowed())spring(dampingRatio=.88f,stiffness=650f) else androidx.compose.animation.core.snap(),label="workspace selection")
        val thumbWidth=maxWidth/2
        Box(Modifier.width(thumbWidth).fillMaxHeight().graphicsLayer { translationX=thumbWidth.toPx()*(sharedPosition?.value?:position) }.clip(CircleShape).background(if(AksaraThemeState.isDefault) AksaraThemeState.selectedSurface.copy(alpha=.09f) else AksaraThemeState.selectedSurface))
        Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically) {
            listOf("Chat","Code").forEachIndexed { index,label ->
                val selected=(index==1)==linux
                Box(Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .aksaraMotionClick(selected=selected,onClick={
                        if(!selected) {
                            focus.clearFocus(force=true)
                            keyboard?.hide()
                            if(index==0)navigation?.chat() else navigation?.linux()
                        }
                    }),contentAlignment=Alignment.Center) {
                    AksaraText(label,size=12f,weight=if(selected)700 else 500,color=if(selected)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary)
                }
            }
        }
        }
    }
    }
}

/** Fixed header geometry, independent of destination column spacing. */
@Composable internal fun WorkspaceHeaderRow(modifier:Modifier=Modifier,content:@Composable RowScope.()->Unit) {
    Row(modifier.fillMaxWidth().padding(top=5.dp).height(58.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp),content=content)
}

@Composable internal fun WorkspaceHeaderIcon(icon:String,label:String,onClick:()->Unit,modifier:Modifier=Modifier) {
    Box(modifier.size(40.dp).clip(CircleShape).aksaraBouncyClick(onClick=onClick)
        .semantics{contentDescription=label},contentAlignment=Alignment.Center) {
        AksaraIcon(icon,Modifier.size(20.dp),AksaraUnifiedGlass.primary)
    }
}

/** Status-only bridge. An open but idle terminal is not a running task. */
internal data class WorkspaceActivity(
    val label:String,
    val status:String,
    val identity:UnifiedNotificationEngine.Identity=if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW)UnifiedNotificationEngine.Identity.CORTEX else UnifiedNotificationEngine.Identity.AKSARA,
    val progress:UnifiedNotificationEngine.Progress?=null,
    val startedAtElapsedMs:Long?=null,
    val saraStatusId:String?=null,
    val compactDownloadStatus:String?=null
)
internal fun saraIdentityInk()=if(AksaraThemeState.isLight)Color(0xFFAD1457) else Color(0xFFF48FB1)
internal fun saraIslandMotionState(status:String):SaraMotionState = when {
    status.contains("fail",true)||status.contains("error",true)||status.contains("timed out",true)||
        status.contains("attention",true) -> SaraMotionState.ERROR
        status.contains("interrupted",true)||status=="Voice paused"||status=="Suara dijeda" -> SaraMotionState.INTERRUPTED
    status.contains("discover",true)||status.contains("explor",true) -> SaraMotionState.CURIOUS
    status.contains("listen",true)||status.contains("record",true) -> SaraMotionState.LISTENING
    status.contains("speak",true)||status.contains("play",true) -> SaraMotionState.SPEAKING
    status.contains("research",true)||status.contains("download",true)||status.contains("generat",true)||
        status.contains("running",true)||status.contains("processing",true)||status.contains("install",true) -> SaraMotionState.WORKING
    status.contains("think",true)||status.contains("prepar",true)||status.contains("connect",true) -> SaraMotionState.THINKING
    else -> SaraMotionState.IDLE
}
internal val LocalWorkspaceActivity=compositionLocalOf<List<WorkspaceActivity>>{emptyList()}
internal val LocalWorkspaceAmbient=compositionLocalOf<String?>{null}
internal val LocalWorkspaceNotice=compositionLocalOf<WorkspaceNotice?>{null}
internal val LocalWorkspaceUndo=compositionLocalOf<SentTurnUndo?>{null}
internal val LocalWorkspaceUndoAction=staticCompositionLocalOf<((SentTurnUndo)->Unit)?>{null}
internal val LocalWorkspaceRetry=staticCompositionLocalOf<((String)->Boolean)?>{null}
internal val LocalWorkspaceDismiss=staticCompositionLocalOf<(() -> Unit)?>{null}
internal val LocalWorkspaceIslandHeight=compositionLocalOf{0.dp}
internal val LocalWorkspaceChatState=compositionLocalOf<ChatState?>{null}
internal val LocalWorkspaceStop=staticCompositionLocalOf<(() -> Unit)?>{null}
internal val LocalWorkspaceIslandOpen=staticCompositionLocalOf<(() -> Unit)?>{null}
internal val LocalSaraOpenRequest=staticCompositionLocalOf<(() -> Unit)?>{null}

/** UI callback registry only. Existing jobs remain execution owners. */
internal class WorkspaceCancellationRegistry {
    private data class Entry(val owner:Any,val stop:()->Unit)
    private val entries=mutableStateMapOf<String,List<Entry>>()
    fun register(label:String,owner:Any,stop:()->Unit){entries[label]=entries[label].orEmpty().filterNot{it.owner===owner}+Entry(owner,stop)}
    fun unregister(label:String,owner:Any){val remaining=entries[label].orEmpty().filterNot{it.owner===owner};if(remaining.isEmpty())entries.remove(label) else entries[label]=remaining}
    fun available(label:String)=entries[label]?.isNotEmpty()==true
    fun stop(label:String){entries[label]?.lastOrNull()?.stop?.invoke()}
}
internal val LocalWorkspaceCancellation=staticCompositionLocalOf<WorkspaceCancellationRegistry?>{null}
internal val LocalWorkspaceInlineActivity=staticCompositionLocalOf{true}
@Composable internal fun WorkspaceIslandSlot(linux:Boolean,chat:ChatState?=null,onStop:(()->Unit)?=null){
    if(LocalWorkspaceInlineActivity.current)WorkspaceLiveActivity(linux,chat,onStop)
    else Spacer(Modifier.height(LocalWorkspaceIslandHeight.current))
}

@Composable internal fun RegisterWorkspaceCancellation(label:String,active:Boolean,onStop:()->Unit){
    val registry=LocalWorkspaceCancellation.current ?: NativeRuntimeBus.cancellations
    val owner=remember{Any()}
    val latest by rememberUpdatedState(onStop)
    DisposableEffect(registry,label,active){
        if(active)registry?.register(label,owner){latest()}
        onDispose{registry?.unregister(label,owner)}
    }
}

internal fun saraCameraActivity(activity:WorkspaceActivity,phase:String?,sara:Boolean):WorkspaceActivity {
    val id=if(sara)when(phase){
        "unclear"->"sara.di.image.unclear"
        "ocr"->"sara.di.image.text"
        "inspecting"->"sara.di.image.inspect"
        else->null
    }else null
    return if(id!=null)activity.copy(identity=UnifiedNotificationEngine.Identity.SARA,saraStatusId=id) else activity
}
internal fun cameraActivity(phase:String?):WorkspaceActivity? = when(phase){
    "connecting"->WorkspaceActivity("Camera","Preparing Camera")
    "capturing"->WorkspaceActivity("Camera","Capturing Image")
    "recording"->WorkspaceActivity("Camera","Recording Video")
    "finalizing"->WorkspaceActivity("Camera","Finalizing Video")
    "video"->WorkspaceActivity("Camera","Processing Video")
    "photo"->WorkspaceActivity("Camera","Processing Image")
    "reference"->WorkspaceActivity("Camera","Processing References")
    "unclear"->WorkspaceActivity("Camera","Insufficient image detail")
    "ocr"->WorkspaceActivity("Camera","Extracting image text")
    "inspecting"->WorkspaceActivity("Camera","Analyzing Image")
    "saving"->WorkspaceActivity("Camera","Saving Media")
    else->null
}

internal fun workspaceProgressLabel(label:String,raw:String?):String = raw?.toIntOrNull()?.takeIf{it in 0..100}?.let{"$label · $it%"} ?: label

/** Remove identity prose that was accidentally copied into an operation's status. */
internal fun workspaceActivityStatus(status:String):String = status.trim().replaceFirst(
    Regex("^(?:Sara Personal Assistant|Sara)\\s*(?:·|:)\\s*",RegexOption.IGNORE_CASE),"").trim()

internal fun workspaceActivityTitle(activity:WorkspaceActivity):String =
    if(activity.identity==UnifiedNotificationEngine.Identity.SARA) "Sara" else activity.label

/** Current request only: no tool arguments, observations, account names or credentials in Island. */
internal fun mcpWorkspaceStatus(tools:Map<String,String>,english:Boolean):String? {
    if(tools["mcp.disclosure"]=="queued")return if(english)"Awaiting Data Approval" else "Menunggu Kelulusan Data"
    if(tools["mcp.disclosure"]=="running")return if(english)"Processing Connector Data" else "Memproses Data Connector"
    if(tools["mcp.discovery"]=="running")return if(english)"Discovering Tools" else "Mencari Alat"
    if(tools["mcp.scope"]=="running")return if(english)"Preparing Tools" else "Menyediakan Alat"
    val actions=tools.filterKeys{it.startsWith("mcp.")&&it!="mcp.discovery"&&it!="mcp.disclosure"}
    if(actions.values.any{it=="queued"})return if(english)"Awaiting Tool Approval" else "Menunggu Kelulusan Alat"
    if(actions.values.any{it=="running"})return if(english)"Running Connector Tool" else "Menjalankan Alat Connector"
    return null
}

internal fun chatOperationStatus(chat:ChatState,english:Boolean):String =
    (if(chat.responsePhase=="native_tool")mcpWorkspaceStatus(chat.executionTools,english) else null)
        ?:ChatResponseLifecycle.label(chat.responsePhase,english).ifBlank{if(english)"Processing request" else "Memproses permintaan"}

internal fun activeWorkspaceOperations(chat:ChatState,runtime:NativeRuntimeBus.Snapshot,media:AutonomousMediaService.Snapshot?=null,english:Boolean=false,approvalPending:Boolean=false,saraExperience:Boolean=false):List<WorkspaceActivity> = buildList {
    if(chat.busy) add(WorkspaceActivity("Chat",chatOperationStatus(chat,english),if(chat.saraTurn)UnifiedNotificationEngine.Identity.SARA else if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW)UnifiedNotificationEngine.Identity.CORTEX else UnifiedNotificationEngine.Identity.AKSARA,startedAtElapsedMs=chat.operationStartedElapsedMs,saraStatusId=if(chat.saraTurn)SaraContentCatalog.chatStatusId(chat.responsePhase,approvalPending,chat.executionTools) else null))
    if(!chat.busy&&chat.memoryEnabled&&runtime.latest["dreaming.memory"]?.status=="running"){
        add(WorkspaceActivity("Dreaming Memory",ChatResponseLifecycle.label("dreaming_memory",english)))
    }
    if(runtime.latest["today.navigation"]?.status=="active"){
        val percent=runtime.latest["today.navigation.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..100}
        val guidance=runtime.latest["today.navigation.guidance"]?.status?.takeUnless{it=="idle"}.orEmpty()
        add(WorkspaceActivity("Navigation",guidance.ifBlank{if(english)"Guiding route" else "Mengikuti laluan"},progress=percent?.let{UnifiedNotificationEngine.Progress(it,100)}))
    }
    if(media?.state in setOf("queued","running")) add(WorkspaceActivity("Autonomous",media!!.state.replaceFirstChar{it.uppercase()},startedAtElapsedMs=media.startedAtElapsedMs))
    if(runtime.latest["studio.generate"]?.status=="running")add(WorkspaceActivity("Studio","Generating Image"))
    if(runtime.latest["studio.enhance"]?.status=="running")add(WorkspaceActivity("Studio Prompt","Enhancing Prompt"))
    when(runtime.latest["studio.speech"]?.status){
        "generating"->add(WorkspaceActivity("Studio Audio","Generating Audio"))
        "playing"->add(WorkspaceActivity("Studio Audio","Playing Audio"))
    }
    if(runtime.latest["research.workspace"]?.status=="running"){
        val phase=runtime.latest["research.workspace.phase"]?.status
        val current=runtime.latest["research.workspace.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..DeepResearchEngine.angles.size}
        add(WorkspaceActivity("Research",if(phase=="synthesizing")"Synthesizing Evidence" else "Researching Sources",
            progress=if(phase=="synthesizing")null else current?.let{UnifiedNotificationEngine.Progress(it,DeepResearchEngine.angles.size)},
            startedAtElapsedMs=runtime.latest["research.workspace"]?.startedAtElapsedMs?.takeIf{it>0}))
    }
    if(runtime.latest["media.process"]?.status=="running")add(WorkspaceActivity("Media","Processing Media"))
    // Long-lived playback is service-owned and remains visible across workspace navigation.
    MediaPlaybackActivity.activity(runtime.latest[MediaPlaybackActivity.MODULE]?.status)?.let{add(it)}
    if(runtime.latest["mcp.configuration"]?.status=="running")add(WorkspaceActivity("MCP","Configuring MCP"))
    when(runtime.latest["connector.configuration"]?.status){
        "authorizing"->add(WorkspaceActivity("Connector",if(english)"Authorizing Connector" else "Membenarkan Connector"))
        "running"->add(WorkspaceActivity("Connector",if(english)"Configuring Connector" else "Mengkonfigurasi Connector"))
    }
    if(runtime.latest["message.listen"]?.status in setOf("running","playing")&&runtime.latest["reading.mode"]?.status!="active")add(WorkspaceActivity("Listen","Playing Response"))
    if(runtime.latest["reading.mode"]?.status=="active")add(WorkspaceActivity("Reading Mode",when(runtime.latest["message.listen"]?.status){"running"->"Preparing audio...";"playing"->"Reading aloud";else->"I’ll read my next response aloud."}))
    if(runtime.latest["microphone.capture"]?.status=="running")add(WorkspaceActivity("Microphone","Listening"))
    if(runtime.latest["voice.notes"]?.status in setOf("running","transcribing","preparing","permission")){
        val phase=runtime.latest["voice.notes"]?.status
        add(WorkspaceActivity("Voice Notes",when(phase){"permission"->"Waiting for microphone permission";"preparing"->"Preparing audio";"transcribing"->"Transcribing audio";else->"Recording"},
            identity=if(saraExperience)UnifiedNotificationEngine.Identity.SARA else UnifiedNotificationEngine.Identity.AKSARA,
            saraStatusId=if(saraExperience)when(phase){"permission"->"sara.di.permission.request";"preparing"->"sara.di.audio.prepare";"transcribing"->"sara.di.audio.transcribe";else->null}else null))
    }
    if(runtime.latest["voice.translation"]?.status=="running")add(WorkspaceActivity("Live Translation","Live Translation"))
    when(runtime.latest["chatgpt.plan"]?.status){
        "signing-in"->add(WorkspaceActivity("ChatGPT (Codex)","Synchronizing account"))
        "verifying"->add(WorkspaceActivity("ChatGPT (Codex)","Verifying Account"))
        "models"->add(WorkspaceActivity("ChatGPT (Codex)","Checking Models"))
        "testing"->add(WorkspaceActivity("ChatGPT (Codex)","Testing Connection"))
        "disconnecting"->add(WorkspaceActivity("ChatGPT (Codex)","Unsynchronizing"))
    }
    cameraActivity(runtime.latest["camera.operation"]?.status)?.let{
        add(saraCameraActivity(it,runtime.latest["camera.operation"]?.status,saraExperience))
    }
    if(runtime.latest["linux.install"]?.status=="installing") {
        val percent=runtime.latest["linux.install.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..100}
        add(WorkspaceActivity("Linux",workspaceProgressLabel("Installing Runtime",percent?.toString()),progress=percent?.takeIf{it<100}?.let{UnifiedNotificationEngine.Progress(it,100)}))
    }
    if(runtime.latest["linux.storage"]?.status=="running")add(WorkspaceActivity("Linux Storage","Processing Linux Storage"))
    runtime.latest["model.operation"]?.status?.takeIf{it in setOf("downloading","waiting-network","activating","deactivating","removing")}?.let{operation->
        val percent=runtime.latest["model.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..100}
        val status=if(operation=="waiting-network")"Waiting for Network" else if(operation=="downloading"&&percent!=null)if(percent==100)"Verifying Model" else "Downloading Model · $percent%" else operation.replaceFirstChar{it.uppercase()}+" Model"
        val compactDownloadStatus=when{
            operation=="waiting-network"->if(english)"Askesis · Offline" else "Askesis · Luar talian"
            operation=="downloading"&&percent==100->if(english)"Verifying Askesis" else "Menyemak Askesis"
            operation=="downloading"&&percent!=null->"Askesis · $percent%"
            operation=="downloading"->if(english)"Downloading Askesis" else "Memuat turun Askesis"
            else->null
        }
        add(WorkspaceActivity("Model",status,progress=percent?.takeIf{operation=="downloading"&&it<100}?.let{UnifiedNotificationEngine.Progress(it,100)},
            compactDownloadStatus=compactDownloadStatus))
    }
    runtime.latest["voice.live"]?.let { voice ->
        val status=when(voice.status){
            "connecting","reconnecting"->"Connecting Voice Chat"
            "listening"->"Listening"
            "thinking"->"Processing Voice"
            "speaking"->"Speaking"
            "active"->if(english)"Voice session active" else "Sesi suara aktif"
            "paused"->if(english)"Voice paused" else "Suara dijeda"
            else->null
        }
        if(status!=null){
            val sara=runtime.latest["voice.live.personality"]?.status=="sara"
            add(WorkspaceActivity("Voice",status,identity=if(sara)UnifiedNotificationEngine.Identity.SARA else UnifiedNotificationEngine.Identity.AKSARA,
                startedAtElapsedMs=voice.startedAtElapsedMs.takeIf{it>0},saraStatusId=if(sara)SaraContentCatalog.voiceStatusId(voice.status) else null))
        }
    }
    for((id,label) in listOf("ubuntu" to "Ubuntu","opencode" to "OpenCode","hermes" to "Hermes")) {
        val signal=runtime.latest["cortex.agent."+id]?.takeIf{it.status in setOf("checking","installing","running","cancelling")}
            ?: runtime.latest["cortex.project."+id]?.takeIf{it.status in setOf("running","cancelling")}
        val status=signal?.status ?: runtime.latest["cortex.queue."+id]?.status
        if(status in setOf("checking","installing","running","cancelling","queued")) {
            val text=status!!.replaceFirstChar{it.uppercase()}
            val percent=if(id=="ubuntu"&&status=="installing")runtime.latest["cortex.ubuntu.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..100} else null
            add(WorkspaceActivity(label,if(id=="ubuntu"&&status=="installing")workspaceProgressLabel(text,percent?.toString()) else text,
                progress=percent?.takeIf{it<100}?.let{UnifiedNotificationEngine.Progress(it,100)},
                startedAtElapsedMs=signal?.startedAtElapsedMs?.takeIf{it>0} ?: runtime.latest["cortex.queue."+id]?.startedAtElapsedMs?.takeIf{it>0}))
        }
    }
    // Main Chat already owns its headless work; do not add a duplicate agent card.
    if(!chat.busy&&media?.state !in setOf("queued","running")){
        for((id,label) in listOf("opencode" to "OpenCode","hermes" to "Hermes","python" to "Python")){
            if(runtime.latest["execution.headless."+id]?.status=="running"&&none{it.label==label})
                add(WorkspaceActivity(label,"Running"))
        }
    }
}

/** Presentation only: existing execution state and cancellation stay authoritative. */
@Composable internal fun WorkspaceLiveActivity(linux:Boolean,chat:ChatState?=null,onStop:(()->Unit)?=null,extra:List<WorkspaceActivity> = emptyList(),forceVisible:Boolean=false,allowInteraction:Boolean=true,showSaraAnchor:Boolean=false,onTalk:()->Unit={},onTasks:()->Unit={},onSchedule:()->Unit={},onActivity:()->Unit={},onShortcutsVisibilityChange:(Boolean)->Unit={},clockNow:()->Long={AksaraMonotonicClock.nowMillis()},showCharacter:Boolean=true,allowVoiceStop:Boolean=false,onTopicTalk:(String)->Unit={onTalk()},onMemoryReview:(()->Unit)?=null,onGoalSave:((my.aksara.nativeapp.core.storage.PersonalGoalDraft)->Unit)?=null,onGoalDelete:((String)->Unit)?=null,onDiscoverySave:(suspend(List<SaraDiscoveryAnswer>)->Boolean)?=null,allowPlayfulIdle:Boolean=false,onReserveSpaceChange:(Boolean)->Unit={},saraOpenRequested:Boolean=false,onSaraOpenConsumed:()->Unit={}) {
    if(!forceVisible&&!LocalWorkspaceInlineActivity.current)return
    val current=chat?:LocalWorkspaceChatState.current
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val stop=onStop?:LocalWorkspaceStop.current
    val cancellations=LocalWorkspaceCancellation.current ?: NativeRuntimeBus.cancellations
    val operations=(extra+LocalWorkspaceActivity.current).distinctBy{it.label}.let { entries ->
        if(current?.busy==true&&entries.none{it.label=="Chat"})listOf(WorkspaceActivity("Chat",chatOperationStatus(current,uiLabel("en","ms")=="en"),startedAtElapsedMs=current.operationStartedElapsedMs))+entries else entries
    }
    var expanded by remember { mutableStateOf(false) }
    val openIsland=LocalWorkspaceIslandOpen.current
    val motion=aksaraMotionAllowed()
    val ambient=LocalWorkspaceAmbient.current?.takeIf{operations.isEmpty()}
    val notice=LocalWorkspaceNotice.current?.kind
    val undo=LocalWorkspaceUndo.current
    val undoAction=LocalWorkspaceUndoAction.current
    val retry=LocalWorkspaceRetry.current
    val dismiss=LocalWorkspaceDismiss.current
    val recovery=current?.takeIf{!it.busy&&it.error!=null}
    val retryId=recovery?.messages?.lastOrNull()?.takeIf{it.role=="assistant"&&it.incomplete}?.id
    val failure=recovery?.messages?.lastOrNull()?.takeIf{it.incomplete}?.failureClass
    var recoveryDetails by remember(recovery?.error,retryId){mutableStateOf(false)}
    val recoveryLabel=if(recovery==null)null else when(failure){
        "cancelled"->uiLabel("Response stopped","Respons dihentikan")
        "timeout"->uiLabel("Response timed out","Masa respons tamat")
        "local_inference"->uiLabel("Askesis couldn't reply","Askesis tak dapat menjawab")
        "transport"->uiLabel("Connection interrupted","Sambungan terganggu")
        "backend","provider_unavailable"->uiLabel("Response failed","Respons gagal")
        else->uiLabel("Action needs attention","Tindakan memerlukan perhatian")
    }
    var receiptClock by remember(current?.saraReceiptId,current?.saraReceiptUntilElapsedMs){mutableLongStateOf(clockNow())}
    LaunchedEffect(current?.saraReceiptId,current?.saraReceiptUntilElapsedMs){
        receiptClock=clockNow()
        val expiry=current?.saraReceiptUntilElapsedMs?:0L
        val wait=expiry-receiptClock
        if(wait>0){delay(wait);receiptClock=clockNow()}
    }
    val receipt=current?.visibleSaraReceipt(maxOf(receiptClock,clockNow()))
    val active=operations.isNotEmpty()||notice!=null||ambient!=null||recoveryLabel!=null||receipt!=null
    val interactive=allowInteraction&&operations.isNotEmpty()
    var lastPrimary by remember { mutableStateOf<WorkspaceActivity?>(null) }
    val recoverySara=recovery?.messages?.let{messages->
        val last=messages.lastOrNull()
        last?.role=="assistant"&&last.incomplete&&messages.dropLast(1).lastOrNull{it.role=="user"}?.saraExperience==true
    }==true
    val canRetry=allowInteraction&&retry!=null&&retryId!=null&&recovery!=null&&
        ChatBranching.questionForRegeneration(recovery.messages,retryId)!=null
    val selectedPrimary=recoveryLabel?.let{WorkspaceActivity("Recovery",it,identity=if(recoverySara)UnifiedNotificationEngine.Identity.SARA else UnifiedNotificationEngine.Identity.AKSARA,saraStatusId=if(recoverySara)SaraContentCatalog.recoveryStatusId(failure) else null)} ?: extra.firstOrNull() ?: (if(linux)operations.firstOrNull{it.label in setOf("Ubuntu","Linux","OpenCode","Hermes")} ?: operations.firstOrNull() else operations.firstOrNull()) ?: receipt?.let{WorkspaceActivity("Sara Receipt",uiLabel("Sara update","Kemas kini Sara"),identity=UnifiedNotificationEngine.Identity.SARA,saraStatusId=it)} ?: notice?.let{WorkspaceActivity("Notice",workspaceNoticeLabel(it))} ?: ambient?.let{WorkspaceActivity("Ambient",it)}
    val primary=when{
        selectedPrimary?.label=="Chat"&&current?.saraTurn==true&&receipt in setOf("sara.di.offline.local","sara.di.autonomous.blocked","sara.di.cancellation.requested","sara.di.retry.active","sara.di.offline.confirmed","sara.di.recovery.confirmed","sara.di.memory_retrieval.none","sara.di.continuity.resume","sara.di.continuity.checkpoint","sara.di.completion.partial","sara.di.completion.success","sara.di.permission.granted","sara.di.permission.denied","sara.di.memory_write.save_pending","sara.di.memory_write.save_confirmed","sara.di.memory_write.save_failed")->selectedPrimary.copy(saraStatusId=receipt)
        selectedPrimary?.label=="Recovery"&&receipt in setOf("sara.di.intent.ambiguity","sara.di.document.unreadable")->selectedPrimary.copy(identity=UnifiedNotificationEngine.Identity.SARA,saraStatusId=receipt)
        selectedPrimary?.label=="Recovery"&&recoverySara&&receipt in setOf("sara.di.cancellation.confirmed","sara.di.cancellation.unconfirmed","sara.di.memory_write.save_failed")->selectedPrimary.copy(saraStatusId=receipt)
        selectedPrimary?.label=="Recovery"&&recoverySara&&canRetry&&recoveryDetails->selectedPrimary.copy(saraStatusId="sara.di.retry.offered")
        selectedPrimary?.label=="Recovery"&&recoverySara&&canRetry&&selectedPrimary.saraStatusId==null->selectedPrimary.copy(saraStatusId="sara.di.recovery.available")
        else->selectedPrimary
    }
    SideEffect{if(primary!=null)lastPrimary=primary;if(!interactive)expanded=false}
    val activityVisibility=remember{MutableTransitionState(false)}
    activityVisibility.targetState=active
    var saraShortcutsOpen by remember { mutableStateOf(false) }
    val mascotVisibility=LocalAksaraAppearance.current?.state?.saraMascotVisibility?:SaraMascotVisibility.HIDDEN
    val workspaceCharacter=showCharacter&&(!showSaraAnchor||mascotVisibility!=SaraMascotVisibility.HIDDEN)
    val minimized=showSaraAnchor&&mascotVisibility==SaraMascotVisibility.MINIMIZED
    val anchorWidth=if(minimized)34.dp else 68.dp
    val anchorHeight=if(minimized)27.dp else 54.dp
    val anchorRowHeight=if(minimized)48.dp else 84.dp
    LaunchedEffect(saraOpenRequested,allowInteraction,showCharacter,showSaraAnchor){
        if(saraOpenRequested&&allowInteraction&&showCharacter&&showSaraAnchor){saraShortcutsOpen=true;onSaraOpenConsumed()}
    }
    var nextSaraOpenAt by remember { mutableLongStateOf(0L) }
    var touchPulse by remember{mutableStateOf(false)}
    LaunchedEffect(touchPulse){if(touchPulse){delay(SaraMotionSpec.GREETING_SPRING_MS.toLong());touchPulse=false}}
    fun closeSara(){saraShortcutsOpen=false;nextSaraOpenAt=clockNow()+250L}
    val shortcutsVisibility by rememberUpdatedState(onShortcutsVisibilityChange)
    LaunchedEffect(saraShortcutsOpen){shortcutsVisibility(saraShortcutsOpen)}
    DisposableEffect(Unit){onDispose{shortcutsVisibility(false)}}
    var completedPulse by remember{mutableStateOf(false)}
    var observedCompletionCount by remember{mutableIntStateOf(current?.completedRequests?:0)}
    var greetingPulse by remember{mutableStateOf(false)}
    var greetingShown by remember{mutableStateOf(false)}
    LaunchedEffect(showSaraAnchor,current?.loaded) {
        if(showSaraAnchor&&current?.loaded==true&&!greetingShown){
            greetingShown=true
            greetingPulse=true
            delay(SaraMotionSpec.GREETING_SPRING_MS.toLong())
            greetingPulse=false
        }
    }
    LaunchedEffect(showSaraAnchor,current?.completedRequests) {
        val completed=current?.completedRequests?:0
        if(completed>observedCompletionCount&&showSaraAnchor){
            observedCompletionCount=completed
            completedPulse=true
            delay(SaraMotionSpec.COMPLETION_BOUNCE_MS.toLong())
            completedPulse=false
        }else observedCompletionCount=completed
    }
    val characterOwner=LocalSaraCharacterOwner.current
    val sharedCharacter=characterOwner!=null
    val characterContext=LocalContext.current.applicationContext
    val homeContents by produceState<Map<String,org.json.JSONObject?>>(emptyMap(),characterContext){
        value=withContext(Dispatchers.IO){SaraContentCatalog.homeContents(characterContext)}
    }
    val characterCatalogue by produceState<org.json.JSONObject?>(null,characterContext){
        value=withContext(Dispatchers.IO){SaraContentCatalog.read(characterContext,"04_dynamic_island")}
    }
    // Stable character owner: the Island reserves a destination, but does not instantiate the anchor.
    var anchorCenter by remember{mutableStateOf<Offset?>(null)}
    var islandCenter by remember{mutableStateOf<Offset?>(null)}
    LaunchedEffect(active){if(!active)islandCenter=null}
    val idleEnabled=SaraPlayfulIdleCatalogue.eligible(allowPlayfulIdle,showCharacter&&showSaraAnchor,allowInteraction,!linux,active||saraShortcutsOpen||current?.busy==true,characterOwner?.idleBlocked==true,current?.loaded==true,lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
    // Playful speech requires a visible mascot, independently of ordinary Island ambient and roaming.
    val playfulSpeechEnabled=idleEnabled&&workspaceCharacter
    var idlePhrase by remember(playfulSpeechEnabled){mutableStateOf<String?>(null)}
    var roamFraction by remember{mutableFloatStateOf(0f)}
    var roamState by remember{mutableStateOf(SaraMotionState.IDLE)}
    var lastIdlePhrase by remember(playfulSpeechEnabled){mutableStateOf("")}
    SideEffect{idlePhrase?.let{lastIdlePhrase=it}}
    val idleCatalogue=remember{SaraPlayfulIdleCatalogue()}
    LaunchedEffect(playfulSpeechEnabled){
        idlePhrase=null
        if(playfulSpeechEnabled)while(true){
            delay(idleCatalogue.nextInterval())
            idlePhrase=idleCatalogue.next()
            delay(SaraPlayfulIdleCatalogue.DISPLAY_MS)
            idlePhrase=null
        }
    }
    LaunchedEffect(idleEnabled,motion){
        if(!idleEnabled||!motion){roamFraction=0f;roamState=SaraMotionState.IDLE;return@LaunchedEffect}
        while(true){
            delay(kotlin.random.Random.nextLong(3000L,8001L))
            roamState=listOf(SaraMotionState.IDLE,SaraMotionState.IDLE,SaraMotionState.CURIOUS,SaraMotionState.PLAYFUL,SaraMotionState.CALM,SaraMotionState.SLEEPING).random()
            if(roamState!=SaraMotionState.SLEEPING){
                roamFraction=SaraPlayfulIdleCatalogue.nextRoam(roamFraction)
            }
        }
    }
    val anchorTapEnabled=workspaceCharacter&&showSaraAnchor&&allowInteraction&&!saraShortcutsOpen&&!activityVisibility.currentState&&!activityVisibility.targetState
    val currentAnchorTap by rememberUpdatedState<()->Unit>({if(!saraShortcutsOpen&&clockNow()>=nextSaraOpenAt){touchPulse=true;saraShortcutsOpen=true}})
    DisposableEffect(characterOwner,anchorTapEnabled){
        characterOwner?.anchorInteractionEnabled=anchorTapEnabled
        if(anchorTapEnabled)characterOwner?.anchorTap={currentAnchorTap()}
        onDispose{if(anchorTapEnabled){characterOwner?.anchorTap=null;characterOwner?.anchorInteractionEnabled=false}}
    }
    val islandOccupiesSpace=active||activityVisibility.currentState||activityVisibility.targetState
    // The visual anchor remains measurable while freely positioned; only its
    // workspace reservation disappears. Active Island keeps its own content height.
    SideEffect{onReserveSpaceChange(islandOccupiesSpace||(workspaceCharacter&&showSaraAnchor&&characterOwner?.anchorDetached!=true))}
    BoxWithConstraints(Modifier.fillMaxWidth().then(if(showSaraAnchor&&workspaceCharacter)Modifier.heightIn(min=if(islandOccupiesSpace)0.dp else anchorRowHeight).onGloballyPositioned{coordinates->
        anchorCenter=coordinates.positionInRoot()+Offset(coordinates.size.width/2f,coordinates.size.height/2f)
    } else Modifier),contentAlignment=Alignment.Center) {
        val roamLimit=(maxWidth/2-72.dp).coerceAtLeast(0.dp)
        val roamOffset by androidx.compose.animation.core.animateDpAsState(if(idleEnabled&&motion)roamLimit*roamFraction else 0.dp,if(motion)spring(dampingRatio=.9f,stiffness=90f) else androidx.compose.animation.core.snap(),label="sara-roaming")
        val visibleIdle=idlePhrase.takeIf{playfulSpeechEnabled}
        if(workspaceCharacter&&showSaraAnchor&&allowInteraction&&characterOwner?.anchorDetached!=true&&!saraShortcutsOpen&&!activityVisibility.currentState&&!activityVisibility.targetState) {
            Box(Modifier.align(Alignment.Center).offset(x=roamOffset).size(width=if(minimized)48.dp else 92.dp,height=anchorRowHeight).aksaraMotionClick(onClick={if(!saraShortcutsOpen&&clockNow()>=nextSaraOpenAt){touchPulse=true;saraShortcutsOpen=true}}).semantics{contentDescription="Sara shortcuts";role=Role.Button;testTag="sara-shortcuts-anchor"})
        }
    // Last label is retained only for the exit animation; no stale operation can be clicked.
    AnimatedVisibility(visibleState=activityVisibility,modifier=Modifier.align(Alignment.Center),
        enter=if(motion) expandIn(expandFrom=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeIn(tween(AksaraMotionTokens.entranceMs)) else EnterTransition.None,
        exit=if(motion) shrinkOut(shrinkTowards=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeOut(tween(AksaraMotionTokens.exitMs)) else ExitTransition.None
    ){
    val display=primary?:lastPrimary?:return@AnimatedVisibility
    val context=LocalContext.current.applicationContext
    val catalogue by produceState<org.json.JSONObject?>(null,context,display.saraStatusId!=null){
        value=if(display.saraStatusId!=null)withContext(Dispatchers.IO){SaraContentCatalog.read(context,"04_dynamic_island")}else null
    }
    val gentleStatus=display.saraStatusId?.let{SaraContentCatalog.entry(catalogue,it,uiLabel("en","ms")=="en")}?.takeIf{it.isNotBlank()}
    val elapsedText=workspaceElapsedTimer(display.startedAtElapsedMs,active,clockNow)
    // Keep ambient and detailed presentations at their original width. A simple
    // operation takes its content's intrinsic width, bounded by the workspace.
    // The outer slot remains full width so Sara docking and root alignment are unchanged.
    val widePresentation=expanded||display.label=="Ambient"||recoveryDetails&&display.label=="Recovery"||notice!=null&&display.label!="Notice"
    val compactDownload=!widePresentation&&display.compactDownloadStatus!=null
    Box(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=3.dp),contentAlignment=Alignment.Center) {
        AksaraGlassSurface(Modifier
            .then(if(motion)Modifier.animateContentSize(spring(dampingRatio=.9f,stiffness=650f),alignment=Alignment.Center) else Modifier)
            .then(if(widePresentation)Modifier.fillMaxWidth() else Modifier.width(IntrinsicSize.Max))
            .semantics{testTag="dynamic-island-surface"},radius=if(widePresentation)18.dp else if(compactDownload)22.dp else 999.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
            val islandPadding=if(compactDownload)Modifier.padding(start=12.dp,top=2.dp,end=8.dp,bottom=if(display.progress!=null)8.dp else 2.dp)
                else Modifier.padding(horizontal=12.dp,vertical=if(widePresentation)8.dp else 4.dp)
            Column(islandPadding,verticalArrangement=Arrangement.spacedBy(if(compactDownload)2.dp else 6.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.weight(1f).aksaraBouncyClick(enabled=interactive||display.label=="Recovery"&&allowInteraction&&recovery!=null) { if(display.label=="Recovery")recoveryDetails=!recoveryDetails else if(openIsland!=null)openIsland() else expanded=!expanded }.semantics{contentDescription="Aksara Dynamic Island"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        val saraState=when(display.label){"Camera","Voice Notes","Live Translation"->SaraMotionState.WORKING;else->saraIslandMotionState(display.status)}
                        if(workspaceCharacter&&sharedCharacter&&active)SaraCharacterSlot(SaraCharacterSurface.ISLAND,
                            SaraContentCatalog.motionForStatus(characterCatalogue,display.saraStatusId,saraState),false,32.dp,28.dp,
                            motionEnabled=motion,description="Sara activity")
                        else if(workspaceCharacter&&showSaraAnchor)Spacer(Modifier.size(32.dp,28.dp).onGloballyPositioned{coordinates->
                            if(active)islandCenter=coordinates.positionInRoot()+Offset(coordinates.size.width/2f,coordinates.size.height/2f)
                        })
                        else if(workspaceCharacter&&!showSaraAnchor)SaraMascot(saraState,engaged=false,width=32.dp,height=28.dp,
                            motionEnabled=motion,description="Sara activity")
                        AksaraText(if(expanded&&interactive)uiLabel("Live Execution","Pelaksanaan langsung") else gentleStatus?:display.compactDownloadStatus?.takeIf{compactDownload}?:uiStatusLabel(workspaceActivityStatus(display.status)),Modifier.weight(1f).aksaraMotionChange(display.status.substringBefore(" · ")),size=14f,weight=550,softWrap=true,color=if(display.label=="Recovery"&&failure!="cancelled")AksaraSemanticColour.error else uiExternalStatusTextColor(AksaraUnifiedGlass.primary),tabularNums=compactDownload)
                        if(display.label!="Recovery"&&elapsedText!=null&&!(expanded&&interactive&&display.label=="Chat"&&current?.busy==true))Box(Modifier.widthIn(min=48.dp),contentAlignment=Alignment.CenterStart){
                            elapsedText?.let { AksaraText(it,Modifier.semantics{testTag="dynamic-island-timer"},size=14f,maxLines=1,softWrap=false,overflow=androidx.compose.ui.text.style.TextOverflow.Clip,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary),tabularNums=true) }
                        }
                        if(operations.size>1) AksaraText(operations.size.toString(),size=10f,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
                    }
                    if(display.label=="Chat"&&undo!=null&&undoAction!=null&&allowInteraction){
                        WorkspaceHeaderIcon("trash",uiLabel("Undo sent message","Buat asal mesej dihantar"),{undoAction(undo)})
                    }
                    if(display.label=="Recovery"&&recovery!=null&&allowInteraction){
                        if(retryId!=null&&retry!=null)WorkspaceHeaderIcon("refresh",uiLabel("Retry","Cuba semula"),{retry(retryId)})
                        if(dismiss!=null)WorkspaceHeaderIcon("close",uiLabel("Dismiss","Tutup"),dismiss)
                    }
                    if(display.label!="Recovery"&&(interactive||allowVoiceStop&&display.label=="Voice")&&active&&!expanded&&operations.size==1){
                        val stopAction=when{
                            display.label=="Chat"&&current?.busy==true&&stop!=null->stop
                            cancellations.available(display.label)->{{cancellations.stop(display.label)}}
                            else->null
                        }
                        Box(Modifier.width(40.dp),contentAlignment=Alignment.Center){if(stopAction!=null)WorkspaceStopControl(stopAction)}
                    }
                }
                if(notice!=null&&display.label!="Notice"){
                    AksaraText(workspaceNoticeLabel(notice),Modifier.fillMaxWidth(),size=11f,color=AksaraUnifiedGlass.secondary)
                }
                val displayProgress=display.progress
                if(displayProgress!=null) {
                    val progress=displayProgress
                    val progressDescription=uiLabel("${progress.percent}% complete","${progress.percent}% selesai")
                    val fraction=progress.percent/100f
                    val animated by animateFloatAsState(fraction,if(motion)spring(dampingRatio=.9f,stiffness=650f) else androidx.compose.animation.core.snap(),label="live activity progress")
                    val progressInsets=if(compactDownload)Modifier.padding(start=2.dp,end=6.dp) else Modifier
                    Box(Modifier.fillMaxWidth().then(progressInsets).height(if(compactDownload)2.dp else 3.dp).clip(CircleShape).background(AksaraUnifiedGlass.secondary.copy(alpha=.20f)).semantics{contentDescription=progressDescription}) {
                        Box(Modifier.fillMaxWidth(animated.coerceIn(0f,1f)).fillMaxHeight().clip(CircleShape).background(if(display.identity==UnifiedNotificationEngine.Identity.SARA)saraIdentityInk() else AksaraUnifiedGlass.primary))
                    }
                }
                if(display.label=="Recovery"&&recoveryDetails&&recovery!=null){
                    AksaraText(recovery.error.orEmpty(),Modifier.fillMaxWidth(),size=12f,maxLines=6,color=AksaraUnifiedGlass.secondary)
                    if(interactive&&openIsland!=null)AksaraButton(uiLabel("Live Execution","Pelaksanaan Langsung"),openIsland,Modifier.fillMaxWidth(),height=36.dp)
                }
                if(interactive&&expanded&&active) {
                    if(current?.busy==true) {
                        LiveExecutionCard(current,stop,clockNow)
                    }
                    operations.filterNot{it.label=="Chat"&&current?.busy==true}.forEach { operation ->
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                            AksaraText(workspaceActivityTitle(operation),Modifier.weight(1f),size=11f,weight=500,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
                            AksaraText(uiStatusLabel(workspaceActivityStatus(operation.status)),Modifier.weight(1f),size=11f,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary),textAlign=androidx.compose.ui.text.style.TextAlign.End)
                            if(cancellations.available(operation.label))WorkspaceStopControl{cancellations.stop(operation.label)}
                        }
                        val operationProgress=operation.progress
                        if(operationProgress!=null){
                            val progress=operationProgress
                            val progressDescription=uiLabel("${progress.percent}% complete","${progress.percent}% selesai")
                            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(AksaraUnifiedGlass.secondary.copy(alpha=.2f)).semantics{contentDescription=progressDescription}){
                                Box(Modifier.fillMaxWidth(progress.percent/100f).fillMaxHeight().clip(CircleShape).background(if(operation.identity==UnifiedNotificationEngine.Identity.SARA)saraIdentityInk() else AksaraUnifiedGlass.primary))
                            }
                        }
                    }
                    if(current?.busy==true) LiveExecutionDreamingRow(current)
                }
            }
        }
    }
    }
    if(sharedCharacter&&workspaceCharacter&&showSaraAnchor){
        // A match-parent geometry reporter cannot inflate the active Island.
        Box(Modifier.matchParentSize(),contentAlignment=Alignment.Center){
        SaraCharacterSlot(SaraCharacterSurface.ANCHOR,
            if(touchPulse||greetingPulse||completedPulse)saraAnchorMotionState(lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),completedPulse,greetingPulse||touchPulse)
            else if(visibleIdle!=null)SaraMotionState.PLAYFUL else if(idleEnabled&&motion)roamState else saraAnchorMotionState(lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),false,false),
            false,anchorWidth,anchorHeight,modifier=Modifier.offset(x=roamOffset,y=if(visibleIdle!=null)(-8).dp else 0.dp),motionEnabled=motion,description="Sara",idlePhrase=visibleIdle)
        }
    }else if(!sharedCharacter&&workspaceCharacter&&showSaraAnchor&&(!saraShortcutsOpen||active)){
        val destination=if(active) islandCenter?.let{target->anchorCenter?.let{target-it}} else null
        val shift=destination?:Offset.Zero
        val motionSpec=if(motion)spring<Float>(dampingRatio=.9f,stiffness=450f) else androidx.compose.animation.core.snap()
        val x by animateFloatAsState(shift.x,motionSpec,label="sara-anchor-x")
        val y by animateFloatAsState(shift.y,motionSpec,label="sara-anchor-y")
        val scale by animateFloatAsState(if(destination!=null)32f/anchorWidth.value else 1f,motionSpec,label="sara-anchor-scale")
        val state=if(active&&primary!=null)when(primary.label){
            "Camera","Voice Notes","Live Translation"->SaraMotionState.WORKING
            else->saraIslandMotionState(primary.status)
        }else saraAnchorMotionState(lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),completedPulse,greetingPulse)
        SaraMascot(state,engaged=false,modifier=Modifier.align(Alignment.Center).graphicsLayer{
            translationX=x;translationY=y;scaleX=scale;scaleY=scale
        },width=anchorWidth,height=anchorHeight,motionEnabled=motion,description=if(active)"Sara activity" else "Sara")
    }
    if(playfulSpeechEnabled&&!sharedCharacter)AnimatedVisibility(visible=visibleIdle!=null,modifier=Modifier.align(Alignment.BottomCenter).offset(x=roamOffset),
        enter=if(motion)fadeIn(tween(AksaraMotionTokens.entranceMs)) else EnterTransition.None,
        exit=if(motion)fadeOut(tween(AksaraMotionTokens.exitMs)) else ExitTransition.None){
        AksaraGlassSurface(Modifier.widthIn(max=132.dp).semantics{testTag="sara-playful-idle"},radius=999.dp,role=LiquidGlassRole.Floating,border=Color.Transparent){
            AksaraText(visibleIdle?:lastIdlePhrase,Modifier.padding(horizontal=10.dp,vertical=3.dp),size=12f,maxLines=1,softWrap=false,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
        }
    }
    }
    LaunchedEffect(showCharacter){if(!showCharacter)saraShortcutsOpen=false}
    if(showCharacter&&saraShortcutsOpen)SaraHomeDialog(current,!activityVisibility.currentState&&!activityVisibility.targetState,
        onClose={closeSara()},onTalk={closeSara();touchPulse=true;onTalk()},
        onTasks={closeSara();onTasks()},onSchedule={closeSara();onSchedule()},
        onActivity={closeSara();onActivity()},onTopicTalk={draft->closeSara();touchPulse=true;onTopicTalk(draft)},
        onMemoryReview=onMemoryReview?.let{review->{closeSara();review()}},onGoalSave=onGoalSave,onGoalDelete=onGoalDelete,onDiscoverySave=onDiscoverySave,preloadedContents=homeContents)
}



/** Expanded activity is a shared modal, separate from the measured Chat/Code layout. */
@Composable internal fun WorkspaceExecutionDialog(operations:List<WorkspaceActivity>,chat:ChatState,onStop:()->Unit,onClose:()->Unit){
    val cancellations=LocalWorkspaceCancellation.current
    AksaraGlassModal(onClose=onClose,preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader(uiLabel("Live Execution","Pelaksanaan langsung"),onClose)
            Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(chat.busy) LiveExecutionCard(chat,onStop)
                if(!chat.busy&&operations.isEmpty())AksaraText(uiLabel("No active activity","Tiada aktiviti aktif"),Modifier.fillMaxWidth().padding(vertical=12.dp),size=13f,color=AksaraUnifiedGlass.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                operations.filterNot{it.label=="Chat"&&chat.busy}.forEach { operation ->
                    Column(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            AksaraIcon("activity",Modifier.size(17.dp),AksaraUnifiedGlass.primary)
                            AksaraText(workspaceActivityTitle(operation),Modifier.weight(1f),size=13f,weight=550)
                            AksaraText(uiStatusLabel(workspaceActivityStatus(operation.status)),size=11f,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
                            if(cancellations?.available(operation.label)==true) WorkspaceStopControl{cancellations.stop(operation.label)}
                        }
                        operation.progress?.let { progress ->
                            val description=uiLabel("${progress.percent}% complete","${progress.percent}% selesai")
                            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(AksaraUnifiedGlass.secondary.copy(alpha=.2f)).semantics{contentDescription=description}) {
                                Box(Modifier.fillMaxWidth((progress.percent/100f).coerceIn(0f,1f)).fillMaxHeight().clip(CircleShape).background(AksaraUnifiedGlass.primary))
                            }
                        }
                    }
                }
                if(chat.busy) LiveExecutionDreamingRow(chat)
            }
        }
    }
}

/** Compact glass control with red stop affordance; use only when the real operation can stop. */
@Composable internal fun WorkspaceStopControl(onStop:()->Unit){
    val stopLabel=uiLabel("Stop operation","Hentikan operasi")
    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onStop).semantics{contentDescription=stopLabel},contentAlignment=Alignment.Center){
        AksaraGlassSurface(Modifier.size(28.dp),radius=999.dp,shape=CircleShape,role=LiquidGlassRole.Floating,border=Color.Transparent){
            Box(Modifier.align(Alignment.Center).size(10.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(Color(0xFFEF4444)))
        }
    }
}
