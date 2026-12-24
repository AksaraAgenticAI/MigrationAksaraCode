package my.aksara.nativeapp.feature.chat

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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.platform.LocalContext

internal class WorkspaceNavigation(val navigate:(Int)->Unit) {
    var requestedSlot by mutableStateOf<String?>(null)
        private set
    /** Set outside Main Chat; Main Chat opens this page of its own and clears it. */
    var requestedPage by mutableStateOf<String?>(null)
        private set
    fun today(){ requestedSlot=null; navigate(0) }
    fun chat(){ requestedSlot=null; navigate(1) }
    fun page(route:String){ requestedPage=route; chat() }
    fun consumePage(){requestedPage=null}
    fun linux(slot:String?=null) { requestedSlot=slot; navigate(2) }
    fun consumeSlot(){requestedSlot=null}
}
internal val LocalWorkspaceSelection=staticCompositionLocalOf<State<Float>?>{null}
internal val LocalWorkspaceNavigation=staticCompositionLocalOf<WorkspaceNavigation?>{null}

/** The Chat | Code selector in the centre of the Main Chat and Cortex headers. */
@Composable internal fun AksaraWorkspaceSwitch(linux:Boolean,modifier:Modifier=Modifier) {
    val navigation=LocalWorkspaceNavigation.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    // Keep the allocated header slot and its center; narrow only the glass and its hit area.
    // The limit comes first: after fillMaxWidth it has no effect, and a landscape header stretched the selector.
    // 42 dp a side is one header icon and its gap: the selector keeps the width it had when Search and Hub stood there.
    Box(modifier,contentAlignment=Alignment.Center) {
    AksaraGlassSurface(Modifier.padding(horizontal=42.dp).widthIn(max=318.dp).fillMaxWidth(.88f).height(40.dp),radius=999.dp,blur=1.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(3.dp)) {
        val sharedPosition=LocalWorkspaceSelection.current
        val hapticContext=androidx.compose.ui.platform.LocalContext.current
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
                            AksaraFeedback.play(hapticContext,AksaraSound.SWITCH)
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

/** Content column of the chat on tablets, unfolded and landscape windows. */
internal val WorkspaceContentMaxWidth=840.dp
/** A short window with the keyboard open keeps its height for messages and the composer, not for the header. */
@Composable internal fun workspaceHeaderHidden(imeOpen:Boolean):Boolean {
    val height=with(androidx.compose.ui.platform.LocalDensity.current){androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()}
    return imeOpen&&height<480.dp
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
    val identity:UnifiedNotificationEngine.Identity=UnifiedNotificationEngine.Identity.CORTEX,
    val progress:UnifiedNotificationEngine.Progress?=null,
    val startedAtElapsedMs:Long?=null,
    val compactDownloadStatus:String?=null,
    /** The Dashboard module that owns this work, so that its row in Live Execution opens it. */
    val module:String?=null,
    /** A page of Aksara's own that owns this work, opened the same way. */
    val page:String?=null,
    /** Runs until switched off: listed in Live Execution, but it does not hold the island open. */
    val background:Boolean=false
)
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

internal fun workspaceActivityStatus(status:String):String = status.trim()

internal fun workspaceActivityTitle(activity:WorkspaceActivity):String =
    activity.label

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

internal fun activeWorkspaceOperations(chat:ChatState,runtime:NativeRuntimeBus.Snapshot,media:AutonomousMediaService.Snapshot?=null,english:Boolean=false,approvalPending:Boolean=false):List<WorkspaceActivity> = buildList {
    if(chat.busy) add(WorkspaceActivity("Chat",chatOperationStatus(chat,english),UnifiedNotificationEngine.Identity.CORTEX,startedAtElapsedMs=chat.operationStartedElapsedMs))
    if(!chat.busy&&chat.memoryEnabled&&runtime.latest["dreaming.memory"]?.status=="running"){
        add(WorkspaceActivity("Dreaming Memory",ChatResponseLifecycle.label("dreaming_memory",english)))
    }
    if(runtime.latest["today.navigation"]?.status=="active"){
        val percent=runtime.latest["today.navigation.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..100}
        val guidance=runtime.latest["today.navigation.guidance"]?.status?.takeUnless{it=="idle"}.orEmpty()
        add(WorkspaceActivity("Navigation",guidance.ifBlank{if(english)"Guiding route" else "Mengikuti laluan"},progress=percent?.let{UnifiedNotificationEngine.Progress(it,100)},module="today"))
    }
    if(media?.state in setOf("queued","running")) add(WorkspaceActivity("Autonomous",media!!.state.replaceFirstChar{it.uppercase()},startedAtElapsedMs=media.startedAtElapsedMs))
    if(runtime.latest["studio.generate"]?.status=="running")add(WorkspaceActivity("Generate Image","Generating Image",module="studio"))
    if(runtime.latest["video.generate"]?.status=="running"){
        // Real provider or download progress only; indeterminate otherwise.
        val percent=runtime.latest["video.generate.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..100}
        val phase=runtime.latest["video.generate.phase"]?.status
        add(WorkspaceActivity("Generate Video",when(phase){"queued","submitting"->"Submitting Video";"downloading"->"Downloading Video";"validating"->"Validating Video";else->"Generating Video"},
            progress=percent?.let{UnifiedNotificationEngine.Progress(it,100)},startedAtElapsedMs=runtime.latest["video.generate"]?.startedAtElapsedMs?.takeIf{it>0},module="studio",page="studio-video"))
    }
    if(runtime.latest["writing.export"]?.status=="running")add(WorkspaceActivity("Typewriter","Exporting document",module="writing"))
    if(runtime.latest["studio.enhance"]?.status=="running")add(WorkspaceActivity("Studio Prompt","Enhancing Prompt",module="studio"))
    when(runtime.latest["studio.speech"]?.status){
        "generating"->add(WorkspaceActivity("Studio Audio","Generating Audio",module="studio"))
        "playing"->add(WorkspaceActivity("Studio Audio","Playing Audio",module="studio"))
    }
    if(runtime.latest["research.workspace"]?.status=="running"){
        val phase=runtime.latest["research.workspace.phase"]?.status
        val current=runtime.latest["research.workspace.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..DeepResearchEngine.angles.size}
        add(WorkspaceActivity("Research",if(phase=="synthesizing")"Synthesizing Evidence" else "Researching Sources",
            progress=if(phase=="synthesizing")null else current?.let{UnifiedNotificationEngine.Progress(it,DeepResearchEngine.angles.size)},
            startedAtElapsedMs=runtime.latest["research.workspace"]?.startedAtElapsedMs?.takeIf{it>0}))
    }
    if(runtime.latest["media.process"]?.status=="running")add(WorkspaceActivity("Media","Processing Media"))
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
        add(WorkspaceActivity("Voice Notes",when(phase){"permission"->"Waiting for microphone permission";"preparing"->"Preparing audio";"transcribing"->"Transcribing audio";else->"Recording"}))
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
        add(it)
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
            add(WorkspaceActivity("Voice",status,startedAtElapsedMs=voice.startedAtElapsedMs.takeIf{it>0}))
        }
    }
    // Engineering engines share one Cortex lifecycle entry (one status, timer and Stop), never one card per engine.
    for((label,ids) in listOf("Ubuntu" to listOf("ubuntu"),"Cortex" to listOf("opencode","hermes"))) {
        val id=ids.firstOrNull{candidate->listOf("cortex.agent.","cortex.project.","cortex.queue.").any{runtime.latest[it+candidate]?.status in setOf("checking","installing","running","cancelling","queued")}}?:ids.first()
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
        for((id,label) in listOf("opencode" to "Cortex","hermes" to "Cortex","python" to "Python")){
            if(runtime.latest["execution.headless."+id]?.status=="running"&&none{it.label==label})
                add(WorkspaceActivity(label,"Running"))
        }
    }
}

/** Presentation only: existing execution state and cancellation stay authoritative. */
@Composable internal fun WorkspaceLiveActivity(linux:Boolean,chat:ChatState?=null,onStop:(()->Unit)?=null,extra:List<WorkspaceActivity> = emptyList(),forceVisible:Boolean=false,allowInteraction:Boolean=true,clockNow:()->Long={AksaraMonotonicClock.nowMillis()},allowVoiceStop:Boolean=false,onReserveSpaceChange:(Boolean)->Unit={}) {
    if(!forceVisible&&!LocalWorkspaceInlineActivity.current)return
    val current=chat?:LocalWorkspaceChatState.current
    val stop=onStop?:LocalWorkspaceStop.current
    val cancellations=LocalWorkspaceCancellation.current ?: NativeRuntimeBus.cancellations
    val operations=(extra+LocalWorkspaceActivity.current.filterNot{it.background}).distinctBy{it.label}.let { entries ->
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
    val active=operations.isNotEmpty()||notice!=null||ambient!=null||recoveryLabel!=null
    val interactive=allowInteraction&&operations.isNotEmpty()
    var lastPrimary by remember { mutableStateOf<WorkspaceActivity?>(null) }
    val primary=recoveryLabel?.let{WorkspaceActivity("Recovery",it)} ?: extra.firstOrNull() ?: (if(linux)operations.firstOrNull{it.label in setOf("Ubuntu","Linux","Cortex")} ?: operations.firstOrNull() else operations.firstOrNull()) ?: notice?.let{WorkspaceActivity("Notice",workspaceNoticeLabel(it))} ?: ambient?.let{WorkspaceActivity("Ambient",it)}
    SideEffect{if(primary!=null)lastPrimary=primary;if(!interactive)expanded=false}
    val activityVisibility=remember{MutableTransitionState(false)}
    activityVisibility.targetState=active
    val islandOccupiesSpace=active||activityVisibility.currentState||activityVisibility.targetState
    SideEffect{onReserveSpaceChange(islandOccupiesSpace)}
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
    // Last label is retained only for the exit animation; no stale operation can be clicked.
    AnimatedVisibility(visibleState=activityVisibility,modifier=Modifier.align(Alignment.Center),
        enter=if(motion) expandIn(expandFrom=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeIn(tween(AksaraMotionTokens.entranceMs)) else EnterTransition.None,
        exit=if(motion) shrinkOut(shrinkTowards=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeOut(tween(AksaraMotionTokens.exitMs)) else ExitTransition.None
    ){
    val display=primary?:lastPrimary?:return@AnimatedVisibility
    val elapsedText=workspaceElapsedTimer(display.startedAtElapsedMs,active,clockNow)
    // Keep ambient and detailed presentations at their original width. A simple
    // operation takes its content's intrinsic width, bounded by the workspace.
    val widePresentation=expanded||display.label=="Ambient"||recoveryDetails&&display.label=="Recovery"||notice!=null&&display.label!="Notice"
    val compactDownload=!widePresentation&&display.compactDownloadStatus!=null
    Box(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=3.dp),contentAlignment=Alignment.Center) {
        AksaraGlassSurface(Modifier
            .then(if(motion)Modifier.animateContentSize(spring(dampingRatio=.9f,stiffness=650f),alignment=Alignment.Center) else Modifier)
            .then(if(widePresentation)Modifier.fillMaxWidth() else Modifier.width(IntrinsicSize.Max))
            .semantics{testTag="dynamic-island-surface"},radius=if(widePresentation)18.dp else if(compactDownload)22.dp else 999.dp,role=LiquidGlassRole.Floating,border=Color.Transparent,
            // Protected: the Dynamic Island keeps its existing optical rendering (no specular, touch or dispersion).
            physics=false) {
            val islandPadding=if(compactDownload)Modifier.padding(start=12.dp,top=2.dp,end=8.dp,bottom=if(display.progress!=null)8.dp else 2.dp)
                else Modifier.padding(horizontal=12.dp,vertical=if(widePresentation)8.dp else 4.dp)
            Column(islandPadding,verticalArrangement=Arrangement.spacedBy(if(compactDownload)2.dp else 6.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.weight(1f).aksaraBouncyClick(enabled=interactive||display.label=="Recovery"&&allowInteraction&&recovery!=null) { if(display.label=="Recovery")recoveryDetails=!recoveryDetails else if(openIsland!=null)openIsland() else expanded=!expanded }.semantics{contentDescription="Aksara Dynamic Island"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(!(expanded&&interactive))WorkspaceModuleLogo(display.module,20.dp)
                        AksaraText(if(expanded&&interactive)uiLabel("Live Execution","Pelaksanaan langsung") else display.compactDownloadStatus?.takeIf{compactDownload}?:uiStatusLabel(workspaceActivityStatus(display.status)),Modifier.weight(1f).aksaraMotionChange(display.status.substringBefore(" · ")),size=14f,weight=550,softWrap=true,color=if(display.label=="Recovery"&&failure!="cancelled")AksaraSemanticColour.error else uiExternalStatusTextColor(AksaraUnifiedGlass.primary),tabularNums=compactDownload)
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
                        Box(Modifier.fillMaxWidth(animated.coerceIn(0f,1f)).fillMaxHeight().clip(CircleShape).background(AksaraUnifiedGlass.primary))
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
                            WorkspaceModuleLogo(operation.module,18.dp)
                            AksaraText(workspaceActivityTitle(operation),Modifier.weight(1f),size=11f,weight=500,color=uiExternalStatusTextColor(AksaraUnifiedGlass.primary))
                            AksaraText(uiStatusLabel(workspaceActivityStatus(operation.status)),Modifier.weight(1f),size=11f,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary),textAlign=androidx.compose.ui.text.style.TextAlign.End)
                            if(cancellations.available(operation.label))WorkspaceStopControl{cancellations.stop(operation.label)}
                        }
                        val operationProgress=operation.progress
                        if(operationProgress!=null){
                            val progress=operationProgress
                            val progressDescription=uiLabel("${progress.percent}% complete","${progress.percent}% selesai")
                            Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(AksaraUnifiedGlass.secondary.copy(alpha=.2f)).semantics{contentDescription=progressDescription}){
                                Box(Modifier.fillMaxWidth(progress.percent/100f).fillMaxHeight().clip(CircleShape).background(AksaraUnifiedGlass.primary))
                            }
                        }
                    }
                    if(current?.busy==true) LiveExecutionDreamingRow(current)
                }
            }
        }
    }
    }
    }
}

/** The Dashboard logo of the application doing the work; the text beside it already names the work. */
@Composable private fun WorkspaceModuleLogo(module:String?,size:androidx.compose.ui.unit.Dp){
    val artwork=my.aksara.nativeapp.feature.dashboard.dashboardModule(module)?.artwork?:return
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(artwork),null,Modifier.size(size).semantics{testTag="activity-logo-$module"})
}

/** Expanded activity is a shared modal, separate from the measured Chat/Code layout. */
@Composable internal fun WorkspaceExecutionDialog(operations:List<WorkspaceActivity>,chat:ChatState,onStop:()->Unit,onClose:()->Unit,onOpen:(WorkspaceActivity)->Unit={}){
    val cancellations=LocalWorkspaceCancellation.current
    AksaraGlassModal(onClose=onClose,preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,border=Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader(uiLabel("Live Execution","Pelaksanaan langsung"),onClose)
            Column(Modifier.fillMaxWidth().heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(chat.busy) LiveExecutionCard(chat,onStop)
                if(!chat.busy&&operations.isEmpty())AksaraText(uiLabel("No active activity","Tiada aktiviti aktif"),Modifier.fillMaxWidth().padding(vertical=12.dp),size=13f,color=AksaraUnifiedGlass.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                operations.filterNot{it.label=="Chat"&&chat.busy}.forEach { operation ->
                    val module=my.aksara.nativeapp.feature.dashboard.dashboardModule(operation.module)
                    val opens=module!=null||operation.page!=null
                    Column(Modifier.fillMaxWidth().then(if(opens)Modifier.aksaraBouncyClick{onOpen(operation)} else Modifier).padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth().then(if(opens)Modifier.heightIn(min=40.dp) else Modifier),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            if(module?.artwork!=null)WorkspaceModuleLogo(operation.module,22.dp)
                            else AksaraIcon("activity",Modifier.size(17.dp),AksaraUnifiedGlass.primary)
                            AksaraText(workspaceActivityTitle(operation),Modifier.weight(1f),size=13f,weight=550)
                            AksaraText(uiStatusLabel(workspaceActivityStatus(operation.status)),Modifier.weight(1f,fill=false),size=11f,maxLines=2,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary),textAlign=androidx.compose.ui.text.style.TextAlign.End)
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
