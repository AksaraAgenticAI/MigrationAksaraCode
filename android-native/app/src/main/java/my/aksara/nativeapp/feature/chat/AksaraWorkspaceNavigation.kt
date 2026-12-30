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
        AksaraSelectionLens(Modifier.width(thumbWidth).fillMaxHeight().offset {
            androidx.compose.ui.unit.IntOffset(kotlin.math.round(thumbWidth.toPx()*(sharedPosition?.value?:position)).toInt(),0)
        },999.dp,AksaraThemeState.selectedSurface)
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
    /** The Dashboard module that owns this work, so that its row in the grown island opens it. */
    val module:String?=null,
    /** A page of Aksara's own that owns this work, opened the same way. */
    val page:String?=null,
    /** Runs until switched off: listed in the grown island, but it does not hold the island up. */
    val background:Boolean=false,
    /** AI work only: its orb and its plain word. */
    val thought:ThoughtState?=null,
    val media:IslandMedia?=null,
    /** Its owner reported that it completed; shown briefly. */
    val finished:Boolean=false
)
internal val LocalWorkspaceActivity=compositionLocalOf<List<WorkspaceActivity>>{emptyList()}
internal val LocalWorkspaceAmbient=compositionLocalOf<String?>{null}
internal val LocalWorkspaceNotice=compositionLocalOf<WorkspaceNotice?>{null}
/** Why something the user just did, such as attaching a file, did not happen. It says nothing about the last answer. */
internal val LocalWorkspaceActionError=compositionLocalOf<String?>{null}
/** A short reason is shown as it is; a long one stays behind the tap that opens the details. */
internal fun workspaceActionErrorLabel(error:String?):String? = error?.trim()?.takeIf{it.isNotEmpty()&&it.length<=80&&'\n' !in it}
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

internal fun workspaceProgressLabel(label:String,raw:String?):String = raw?.toIntOrNull()?.takeIf{it in 0..100}?.let{"$label · $it%"} ?: label

internal fun workspaceActivityStatus(status:String):String = status.trim()

internal fun workspaceActivityTitle(activity:WorkspaceActivity):String =
    activity.label

/** What only the person can answer is never hidden behind a plain word. No arguments, account names or credentials. */
internal fun approvalStatus(tools:Map<String,String>,english:Boolean):String? {
    if(tools["mcp.disclosure"]=="queued")return if(english)"Awaiting Data Approval" else "Menunggu Kelulusan Data"
    if(tools["mcp.disclosure"]=="running"||tools["mcp.discovery"]=="running"||tools["mcp.scope"]=="running")return null
    if(tools.any{(id,status)->id.startsWith("mcp.")&&id!="mcp.discovery"&&status=="queued"})return if(english)"Awaiting Tool Approval" else "Menunggu Kelulusan Alat"
    return null
}

internal fun chatThought(chat:ChatState):ThoughtState? =
    if(chat.responsePhase=="native_tool"&&approvalStatus(chat.executionTools,true)!=null)null else ThoughtState.of(chat.responsePhase)
internal fun chatOperationStatus(chat:ChatState,english:Boolean):String =
    (if(chat.responsePhase=="native_tool")approvalStatus(chat.executionTools,english) else null)
        ?:chatThought(chat)?.label(english)
        ?:ChatResponseLifecycle.label(chat.responsePhase,english).ifBlank{if(english)"Processing request" else "Memproses permintaan"}

internal fun activeWorkspaceOperations(chat:ChatState,runtime:NativeRuntimeBus.Snapshot,media:AutonomousMediaService.Snapshot?=null,english:Boolean=false,approvalPending:Boolean=false):List<WorkspaceActivity> = buildList {
    if(chat.busy) add(WorkspaceActivity("Chat",chatOperationStatus(chat,english),UnifiedNotificationEngine.Identity.CORTEX,startedAtElapsedMs=chat.operationStartedElapsedMs,thought=chatThought(chat)))
    if(!chat.busy&&chat.memoryEnabled&&runtime.latest["dreaming.memory"]?.status=="running"){
        add(WorkspaceActivity("Dreaming Memory",ThoughtState.REMEMBERING.label(english),thought=ThoughtState.REMEMBERING))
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
    if(runtime.latest[PageRefresh.MODULE]?.status=="running")add(WorkspaceActivity("Refresh","Refreshing"))
    if(runtime.latest["writing.export"]?.status=="running")add(WorkspaceActivity("Typewriter","Exporting document",module="writing"))
    if(runtime.latest["studio.enhance"]?.status=="running")add(WorkspaceActivity("Studio Prompt","Enhancing Prompt",module="studio"))
    if(runtime.latest["research.workspace"]?.status=="running"){
        val phase=runtime.latest["research.workspace.phase"]?.status
        val current=runtime.latest["research.workspace.progress"]?.status?.toIntOrNull()?.takeIf{it in 0..DeepResearchEngine.angles.size}
        add(WorkspaceActivity("Research",if(phase=="synthesizing")"Synthesizing Evidence" else "Researching Sources",
            progress=if(phase=="synthesizing")null else current?.let{UnifiedNotificationEngine.Progress(it,DeepResearchEngine.angles.size)},
            startedAtElapsedMs=runtime.latest["research.workspace"]?.startedAtElapsedMs?.takeIf{it>0},
            thought=if(phase=="synthesizing")ThoughtState.THINKING else ThoughtState.SEARCHING))
    }
    if(runtime.latest["media.process"]?.status=="running")add(WorkspaceActivity("Media","Processing Media"))
    if(runtime.latest["mcp.configuration"]?.status=="running")add(WorkspaceActivity("MCP","Configuring MCP"))
    when(runtime.latest["connector.configuration"]?.status){
        "authorizing"->add(WorkspaceActivity("Connector",if(english)"Authorizing Connector" else "Membenarkan Connector"))
        "running"->add(WorkspaceActivity("Connector",if(english)"Configuring Connector" else "Mengkonfigurasi Connector"))
    }
    if(runtime.latest["message.listen"]?.status in setOf("running","playing","paused")&&runtime.latest["reading.mode"]?.status!="active"){
        add(WorkspaceActivity("Listen","Playing Audio"))
    }
    if(runtime.latest["reading.mode"]?.status=="active")add(WorkspaceActivity("Reading Mode",when(runtime.latest["message.listen"]?.status){"running"->"Preparing audio...";"playing"->"Reading aloud";"paused"->"Paused";else->"I’ll read my next response aloud."}))
    if(runtime.latest["microphone.capture"]?.status=="running")add(WorkspaceActivity("Microphone",ThoughtState.LISTENING.label(english),thought=ThoughtState.LISTENING))
    if(runtime.latest["voice.notes"]?.status in setOf("running","transcribing","preparing","permission")){
        val phase=runtime.latest["voice.notes"]?.status
        add(WorkspaceActivity("Voice Notes",when(phase){"permission"->"Waiting for microphone permission";"preparing"->"Preparing audio";"transcribing"->"Transcribing audio";else->"Recording"}))
    }
    if(runtime.latest["voice.translation"]?.status=="running")add(WorkspaceActivity("Live Translation","Live Translation"))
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
    runtime.latest[my.aksara.nativeapp.feature.dive.DiveIslandPresentation.MODULE]?.let { dive ->
        val presentation=my.aksara.nativeapp.feature.dive.DiveIslandPresentation
        val voice=runtime.latest[presentation.VOICE_MODULE]?.status
        val agentMode=runtime.latest[presentation.AGENT_MODE_MODULE]?.status=="active"
        presentation.status(dive.status,voice,english,agentMode)?.let{status->
            add(WorkspaceActivity(presentation.LABEL,status,page=presentation.PAGE,
                startedAtElapsedMs=dive.startedAtElapsedMs.takeIf{it>0},
                thought=when {
                    dive.status=="planning"->ThoughtState.THINKING
                    dive.status=="observing"&&voice=="listening"->ThoughtState.LISTENING
                    dive.status=="observing"&&voice=="thinking"->ThoughtState.THINKING
                    else->null
                }))
        }
    }
    runtime.latest["voice.live"]?.let { voice ->
        val status=when(voice.status){
            "connecting","reconnecting"->"Connecting Voice Chat"
            "listening"->ThoughtState.LISTENING.label(english)
            "thinking"->ThoughtState.THINKING.label(english)
            "speaking"->"Speaking"
            "active"->if(english)"Voice session active" else "Sesi suara aktif"
            "paused"->if(english)"Voice paused" else "Suara dijeda"
            else->null
        }
        if(status!=null){
            add(WorkspaceActivity("Voice",status,startedAtElapsedMs=voice.startedAtElapsedMs.takeIf{it>0},
                thought=when(voice.status){"listening"->ThoughtState.LISTENING;"thinking"->ThoughtState.THINKING;else->null}))
        }
    }
    // Engineering engines share one Cortex lifecycle entry (one status, timer and Stop), never one card per engine.
    for((label,ids) in listOf("Ubuntu" to listOf("ubuntu"),"Cortex" to listOf("opencode"))) {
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
        for((id,label) in listOf("opencode" to "Cortex","python" to "Python")){
            if(runtime.latest["execution.headless."+id]?.status=="running"&&none{it.label==label})
                add(WorkspaceActivity(label,"Running"))
        }
    }
}

private fun ThoughtState.shape()=when(this){
    ThoughtState.THINKING->OrbShape.SPHERE
    ThoughtState.SEARCHING->OrbShape.ORBIT
    ThoughtState.REMEMBERING->OrbShape.SPIRAL
    ThoughtState.WORKING->OrbShape.GRID
    ThoughtState.WRITING->OrbShape.WAVE
    ThoughtState.LISTENING->OrbShape.BARS
}

/** Left of the island: the orb for AI work, cover art for a player, otherwise the logo of the application. */
@Composable internal fun WorkspaceActivityMark(activity:WorkspaceActivity,size:androidx.compose.ui.unit.Dp){
    val thought=activity.thought
    when{
        activity.finished->Box(Modifier.size(8.dp).clip(CircleShape).background(AksaraSemanticColour.done))
        thought!=null->ThinkingOrb(thought.shape(),Modifier.size(size))
        activity.media!=null->IslandArtwork(activity,size,6.dp)
        my.aksara.nativeapp.feature.dashboard.dashboardModule(activity.module)?.artwork!=null->WorkspaceModuleLogo(activity.module,size)
        // Work that belongs to no application still shows what it is.
        else->AksaraIcon(activityIcon(activity.label),Modifier.size(size*.85f),AksaraUnifiedGlass.primary)
    }
}

/**
 * The Dynamic Island. Presentation only: existing execution state and cancellation stay authoritative.
 * The same surface grows to show every activity and shrinks again; there is no second panel. A host that owns
 * the space around it passes [expandedByHost]; elsewhere the island keeps that state itself.
 */
@Composable internal fun WorkspaceLiveActivity(linux:Boolean,chat:ChatState?=null,onStop:(()->Unit)?=null,extra:List<WorkspaceActivity> = emptyList(),forceVisible:Boolean=false,allowInteraction:Boolean=true,clockNow:()->Long={AksaraMonotonicClock.nowMillis()},allowVoiceStop:Boolean=false,onReserveSpaceChange:(Boolean)->Unit={},
    expandedByHost:Boolean?=null,onCollapse:()->Unit={},onOpen:((WorkspaceActivity)->Unit)?=null) {
    if(!forceVisible&&!LocalWorkspaceInlineActivity.current)return
    val current=chat?:LocalWorkspaceChatState.current
    val stop=onStop?:LocalWorkspaceStop.current
    val cancellations=LocalWorkspaceCancellation.current ?: NativeRuntimeBus.cancellations
    val english=uiLabel("en","ms")=="en"
    var ownExpanded by remember { mutableStateOf(false) }
    val expanded=expandedByHost?:ownExpanded
    val everything=(extra+LocalWorkspaceActivity.current).distinctBy{it.label}.let { entries ->
        if(current?.busy==true&&entries.none{it.label=="Chat"})listOf(WorkspaceActivity("Chat",chatOperationStatus(current,english),startedAtElapsedMs=current.operationStartedElapsedMs,thought=chatThought(current)))+entries else entries
    }
    // Saving after a complete answer is listed for whoever is looking, but it is no reason to keep the island up.
    val operations=everything.filterNot{it.background||it.label=="Chat"&&current?.settling()==true&&!expanded}
    val openIsland=LocalWorkspaceIslandOpen.current
    val motion=aksaraMotionAllowed()
    val ambient=LocalWorkspaceAmbient.current?.takeIf{operations.isEmpty()}
    val notice=LocalWorkspaceNotice.current?.kind
    val undo=LocalWorkspaceUndo.current
    val undoAction=LocalWorkspaceUndoAction.current
    val retry=LocalWorkspaceRetry.current
    val dismiss=LocalWorkspaceDismiss.current
    val recovery=current?.takeIf{!it.busy&&it.error!=null}
    val actionError=LocalWorkspaceActionError.current
    val unfinished=recovery?.messages?.lastOrNull()?.takeIf{it.incomplete&&actionError==null}
    val retryId=unfinished?.takeIf{it.role=="assistant"}?.id
    val failure=unfinished?.failureClass
    var recoveryDetails by remember(recovery?.error,retryId){mutableStateOf(false)}
    val recoveryLabel=if(recovery==null)null else when(failure){
        "cancelled"->uiLabel("Response stopped","Respons dihentikan")
        "timeout"->uiLabel("Response timed out","Masa respons tamat")
        "local_inference"->uiLabel("Askesis couldn't reply","Askesis tak dapat menjawab")
        "transport"->uiLabel("Connection interrupted","Sambungan terganggu")
        "backend","provider_unavailable"->uiLabel("Response failed","Respons gagal")
        else->workspaceActionErrorLabel(actionError)?:uiLabel("Action needs attention","Tindakan memerlukan perhatian")
    }
    val active=operations.isNotEmpty()||notice!=null||ambient!=null||recoveryLabel!=null
    val interactive=allowInteraction&&operations.isNotEmpty()
    var lastPrimary by remember { mutableStateOf<WorkspaceActivity?>(null) }
    val dive=operations.firstOrNull{it.label==my.aksara.nativeapp.feature.dive.DiveIslandPresentation.LABEL}
    // Preserve the existing recovery/Chat/module priority. Dive's independent
    // Stop is presented alongside it rather than taking over its controls.
    val primary=recoveryLabel?.let{WorkspaceActivity("Recovery",it)} ?: extra.firstOrNull() ?: (if(linux)operations.firstOrNull{it.label in setOf("Ubuntu","Linux","Cortex")} ?: operations.firstOrNull() else operations.firstOrNull()) ?: notice?.let{WorkspaceActivity("Notice",workspaceNoticeLabel(it))} ?: ambient?.let{WorkspaceActivity("Ambient",it)}
    SideEffect{if(primary!=null)lastPrimary=primary;if(!interactive)ownExpanded=false}
    val collapse={ownExpanded=false;onCollapse()}
    val expand={if(openIsland!=null)openIsland() else ownExpanded=true}
    val activityVisibility=remember{MutableTransitionState(false)}
    activityVisibility.targetState=active
    val islandOccupiesSpace=active||activityVisibility.currentState||activityVisibility.targetState
    SideEffect{onReserveSpaceChange(islandOccupiesSpace)}
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter) {
    // Last label is retained only for the exit animation; no stale operation can be clicked.
    AnimatedVisibility(visibleState=activityVisibility,modifier=Modifier.align(Alignment.TopCenter),
        enter=if(motion) expandIn(expandFrom=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeIn(tween(AksaraMotionTokens.entranceMs)) else EnterTransition.None,
        exit=if(motion) shrinkOut(shrinkTowards=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeOut(tween(AksaraMotionTokens.exitMs)) else ExitTransition.None
    ){
    val display=primary?:lastPrimary?:return@AnimatedVisibility
    val elapsedText=workspaceElapsedTimer(display.startedAtElapsedMs,active,clockNow)
    val open=expanded&&interactive&&active
    // Keep ambient and detailed presentations at their original width. A simple
    // operation takes its content's intrinsic width, bounded by the workspace.
    val widePresentation=open||display.label=="Ambient"||recoveryDetails&&display.label=="Recovery"||notice!=null&&display.label!="Notice"
    val compactDownload=!widePresentation&&display.compactDownloadStatus!=null
    val secondaryDive=dive?.takeIf{
        my.aksara.nativeapp.feature.dive.DiveIslandPresentation.secondaryStopVisible(
            display.label,open,active,cancellations.available(it.label))
    }
    val second=operations.firstOrNull{it.label!=display.label}?.takeIf{
        secondaryDive==null&&!widePresentation&&display.label!="Recovery"
    }
    val radius by androidx.compose.animation.core.animateDpAsState(if(open)28.dp else if(widePresentation||compactDownload)22.dp else 26.dp,
        if(motion)spring(dampingRatio=.9f,stiffness=650f) else androidx.compose.animation.core.snap(),label="island corner")
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically) {
        AksaraGlassSurface(Modifier
            .then(if(widePresentation)Modifier.weight(1f,fill=false).widthIn(max=520.dp) else Modifier.weight(1f,fill=false))
            // While it grows or shrinks its edge is cut where it is now, in the same round corners as its glass.
            .then(if(motion)Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(radius)).animateContentSize(spring(dampingRatio=.86f,stiffness=420f),alignment=Alignment.TopCenter) else Modifier)
            .then(if(widePresentation)Modifier.fillMaxWidth() else Modifier.width(IntrinsicSize.Max))
            .semantics{testTag="dynamic-island-surface"},radius=radius,role=LiquidGlassRole.Floating,border=Color.Transparent,
            // The island shares the glass but stays still: no tilt, touch or dispersion on it.
            physics=false) {
            val islandPadding=if(open)Modifier.padding(horizontal=16.dp,vertical=10.dp)
                else if(compactDownload)Modifier.padding(start=12.dp,top=2.dp,end=8.dp,bottom=if(display.progress!=null)10.dp else 2.dp)
                else Modifier.padding(horizontal=12.dp,vertical=if(widePresentation)8.dp else 4.dp)
            Column(islandPadding,verticalArrangement=Arrangement.spacedBy(if(compactDownload)2.dp else if(open)10.dp else 6.dp)) {
                val headline=!open||display.media==null
                val staged=display.module=="music"&&SongOnStage.sung
                val line=if(open||staged)-1 else rememberLyricLine(display.media?.takeIf{it.playing})
                val lyric=display.media?.lyrics?.getOrNull(line)?.text?.ifEmpty{null}
                val title=if(open||!staged)null else display.media?.title?.ifBlank{null}
                val player=if(display.media!=null)NativeRuntimeBus.media[display.label] else null
                if(headline)Row(Modifier.islandSwipe(player!=null&&interactive&&active){right->
                    display.media?.let{media->player?.let{swipeMedia(media,it,right,AksaraMonotonicClock.nowMillis())}}
                },verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.weight(1f).aksaraBouncyClick(enabled=interactive||display.label=="Recovery"&&allowInteraction&&recovery!=null) { if(display.label=="Recovery")recoveryDetails=!recoveryDetails else if(open)collapse() else expand() }.semantics{contentDescription="Aksara Dynamic Island"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        WorkspaceActivityMark(display,if(display.thought!=null)24.dp else 20.dp)
                        val song=display.media
                        if(lyric!=null&&song!=null)SungLine(song,line,lyric,aksaraResolvedTextStyle(14f,14f*1.6f,550,uiExternalStatusTextColor(AksaraUnifiedGlass.primary)),1,Modifier.weight(1f).aksaraMotionChange(lyric))
                        else AksaraText(title?:display.compactDownloadStatus?.takeIf{compactDownload}?:uiStatusLabel(workspaceActivityStatus(display.status)),Modifier.weight(1f).aksaraMotionChange(title?:display.status.substringBefore(" · ")),size=14f,weight=550,softWrap=true,color=if(display.label=="Recovery"&&failure!="cancelled")AksaraSemanticColour.error else uiExternalStatusTextColor(AksaraUnifiedGlass.primary),maxLines=if(display.media!=null)1 else Int.MAX_VALUE,overflow=if(display.media!=null)androidx.compose.ui.text.style.TextOverflow.Ellipsis else androidx.compose.ui.text.style.TextOverflow.Clip,tabularNums=compactDownload)
                        display.progress?.takeIf{!compactDownload&&'%' !in display.status}?.let{AksaraText("${it.percent}%",size=13f,weight=550,maxLines=1,softWrap=false,tabularNums=true,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))}
                        if(display.label!="Recovery"&&elapsedText!=null)Box(Modifier.widthIn(min=48.dp),contentAlignment=Alignment.CenterStart){
                            AksaraText(elapsedText,Modifier.semantics{testTag="dynamic-island-timer"},size=14f,maxLines=1,softWrap=false,overflow=androidx.compose.ui.text.style.TextOverflow.Clip,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary),tabularNums=true)
                        }
                    }
                    if(display.label=="Chat"&&undo!=null&&undoAction!=null&&allowInteraction){
                        WorkspaceHeaderIcon("trash",uiLabel("Undo sent message","Buat asal mesej dihantar"),{undoAction(undo)})
                    }
                    if(display.label=="Recovery"&&recovery!=null&&allowInteraction){
                        if(retryId!=null&&retry!=null)WorkspaceHeaderIcon("refresh",uiLabel("Retry","Cuba semula"),{retry(retryId)})
                        if(dismiss!=null)WorkspaceHeaderIcon("close",uiLabel("Dismiss","Tutup"),dismiss)
                    }
                    if(display.label!="Recovery"&&(interactive||allowVoiceStop&&display.label=="Voice"||display.label==my.aksara.nativeapp.feature.dive.DiveIslandPresentation.LABEL)&&active&&!display.finished){
                        val media=display.media
                        val stopAction=when{
                            display.label=="Chat"&&current?.busy==true&&stop!=null->stop
                            cancellations.available(display.label)->{{cancellations.stop(display.label)}}
                            else->null
                        }
                        if(media!=null&&player!=null)WorkspaceHeaderIcon(if(media.playing)"pause" else "play",if(media.playing)uiLabel("Pause","Jeda") else uiLabel("Play","Main"),player.playPause)
                        else if(stopAction!=null){
                            if(display.label==my.aksara.nativeapp.feature.dive.DiveIslandPresentation.LABEL)
                                WorkspaceStopControl(uiLabel("Stop Dive","Hentikan Dive"),stopAction)
                            else WorkspaceStopControl(stopAction)
                        }
                    }
                }
                // Expanded details already provide the per-owner row. In the
                // compact/modal/recovery forms Dive still has an explicit scoped Stop.
                secondaryDive?.let{device->
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                        WorkspaceActivityMark(device,18.dp)
                        val deviceStatus=uiStatusLabel(device.status)
                        AksaraText(deviceStatus,Modifier.weight(1f).then(
                            if(allowInteraction)Modifier.aksaraBouncyClick{if(onOpen!=null)onOpen(device) else expand()} else Modifier
                        ).semantics{contentDescription="Dive Deeper · $deviceStatus"},size=12f,maxLines=2,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary))
                        WorkspaceStopControl(uiLabel("Stop Dive","Hentikan Dive")){cancellations.stop(device.label)}
                    }
                }
                if(notice!=null&&display.label!="Notice"){
                    AksaraText(workspaceNoticeLabel(notice),Modifier.fillMaxWidth(),size=11f,color=AksaraUnifiedGlass.secondary)
                }
                val progress=display.progress
                if(progress!=null) {
                    val animated by animateFloatAsState(progress.percent/100f,if(motion)spring(dampingRatio=.9f,stiffness=650f) else androidx.compose.animation.core.snap(),label="live activity progress")
                    IslandProgressBar(animated,uiLabel("${progress.percent}% complete","${progress.percent}% selesai"),if(!widePresentation)Modifier.padding(start=10.dp,end=10.dp,bottom=4.dp) else Modifier,if(compactDownload)2.dp else 3.dp)
                }
                if(display.label=="Recovery"&&recoveryDetails&&recovery!=null){
                    AksaraText(recovery.error.orEmpty(),Modifier.fillMaxWidth(),size=12f,maxLines=6,color=AksaraUnifiedGlass.secondary)
                    if(recovery.executionSteps.isNotEmpty())Column(Modifier.fillMaxWidth().heightIn(max=240.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){ExecutionStepList(recovery.executionSteps,active=false)}
                }
                if(open) WorkspaceIslandDetails(display,everything,current,clockNow){activity->if(activity.media!=null&&onOpen==null)collapse() else onOpen?.invoke(activity)}
            }
        }
        if(second!=null)IslandSecondActivity(second){if(interactive)expand()}
    }
    }
    }
}

internal fun activityIcon(label:String):String=when(label){
    "Reading Mode","Listen",ReplyListener.LABEL->"headphones"
    "Voice","Voice Notes","Microphone","Live Translation"->"mic"
    "Generate Image","Studio Prompt"->"photos"
    "Refresh"->"refresh"
    "Linux","Linux Storage","Ubuntu","Cortex","Python"->"terminal"
    else->"activity"
}

/** The Dashboard logo of the application doing the work; the text beside it already names the work. */
@Composable internal fun WorkspaceModuleLogo(module:String?,size:androidx.compose.ui.unit.Dp){
    val artwork=my.aksara.nativeapp.feature.dashboard.dashboardModule(module)?.artwork?:return
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(artwork),null,Modifier.size(size).semantics{testTag="activity-logo-$module"})
}

/** What the grown island shows under its own row: the answer's steps, then every other activity with its own controls. */
@Composable internal fun WorkspaceIslandDetails(display:WorkspaceActivity,operations:List<WorkspaceActivity>,chat:ChatState?,clockNow:()->Long={AksaraMonotonicClock.nowMillis()},onOpen:(WorkspaceActivity)->Unit={}){
    val cancellations=LocalWorkspaceCancellation.current ?: NativeRuntimeBus.cancellations
    val height=(androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp*.6f).dp
    val busy=chat?.takeIf{it.busy}
    Column(Modifier.fillMaxWidth().heightIn(max=height).verticalScroll(rememberScrollState()).aksaraMotionEntrance("island-details").semantics{testTag="dynamic-island-details"},verticalArrangement=Arrangement.spacedBy(10.dp)) {
        display.media?.let{IslandMediaPanel(display,it){onOpen(display)}}
        if(busy!=null)LiveExecutionCard(busy,clockNow)
        operations.filterNot{it.label=="Chat"||it.media!=null&&it.label==display.label}.forEach { operation -> key(operation.label) {
            val media=operation.media
            if(media!=null)IslandMediaPanel(operation,media){onOpen(operation)}
            else if(operation.label!=display.label||operation.module!=null||operation.page!=null){
                val module=my.aksara.nativeapp.feature.dashboard.dashboardModule(operation.module)
                val opens=module!=null||operation.page!=null
                // The island's own row already says what this work is doing: here it only offers the way to it.
                val repeated=operation.label==display.label
                Column(Modifier.fillMaxWidth().then(if(opens)Modifier.aksaraBouncyClick{onOpen(operation)} else Modifier),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth().heightIn(min=40.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(operation.thought!=null||operation.finished||module?.artwork!=null)WorkspaceActivityMark(operation,22.dp)
                        else AksaraIcon(activityIcon(operation.label),Modifier.size(17.dp),AksaraUnifiedGlass.primary)
                        AksaraText(if(repeated)uiLabel("Open ${module?.primary?:operation.label}","Buka ${module?.primary?:operation.label}") else workspaceActivityTitle(operation),Modifier.weight(1f),size=13f,weight=550,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        if(!repeated)AksaraText(uiStatusLabel(workspaceActivityStatus(operation.status)),Modifier.widthIn(max=150.dp),size=11.5f,maxLines=2,color=uiExternalStatusTextColor(AksaraUnifiedGlass.secondary),textAlign=androidx.compose.ui.text.style.TextAlign.End)
                        if(!repeated&&cancellations.available(operation.label)){
                            if(operation.label==my.aksara.nativeapp.feature.dive.DiveIslandPresentation.LABEL)
                                WorkspaceStopControl(uiLabel("Stop Dive","Hentikan Dive")){cancellations.stop(operation.label)}
                            else WorkspaceStopControl{cancellations.stop(operation.label)}
                        }
                    }
                    if(!repeated)operation.progress?.let{IslandProgressBar(it.percent/100f,uiLabel("${it.percent}% complete","${it.percent}% selesai"))}
                }
            }
        } }
        if(busy!=null) LiveExecutionDreamingRow(busy)
    }
}

/** Compact glass control with red stop affordance; use only when the real operation can stop. */
@Composable internal fun WorkspaceStopControl(onStop:()->Unit){
    WorkspaceStopControl(uiLabel("Stop operation","Hentikan operasi"),onStop)
}
@Composable internal fun WorkspaceStopControl(stopLabel:String,onStop:()->Unit){
    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onStop).semantics{contentDescription=stopLabel},contentAlignment=Alignment.Center){
        AksaraGlassSurface(Modifier.size(28.dp),radius=999.dp,shape=CircleShape,role=LiquidGlassRole.Floating,border=Color.Transparent){
            Box(Modifier.align(Alignment.Center).size(10.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(Color(0xFFEF4444)))
        }
    }
}
