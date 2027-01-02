package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.animation.core.snap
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
    private var returnDestination:WorkspaceDestination?=null
    fun select(destination:WorkspaceDestination){
        returnDestination=null;requestedPage=null;requestedSlot=null;navigate(destination.page)
    }
    fun fromDirectory(destination:WorkspaceDestination,route:String,cortex:Boolean=false){
        returnDestination=destination
        if(cortex){requestedSlot="route:"+route;navigate(2)}
        else {requestedPage=route;navigate(1)}
    }
    fun returnFromDirectory():Boolean {
        val destination=returnDestination?:return false
        returnDestination=null;requestedPage=null;requestedSlot=null;navigate(destination.page);return true
    }
}
internal val LocalWorkspaceNavigation=staticCompositionLocalOf<WorkspaceNavigation?>{null}

/** Four root destinations; child modules reuse the original workspace routes. */
internal enum class WorkspaceDestination(val page:Int,val label:String,val icon:String) {
    CHAT(1,"Chat","home"), CODE(2,"Code","terminal"), CORE(3,"Core","layers"), EXPLORE(4,"Explore","grid")
}
/** Visual progress of the committed root destination, kept above its saveable
 * content so the indicator continues across the view-tree swap. */
internal val LocalWorkspaceNavigationIndicator=staticCompositionLocalOf<State<Float>?>{null}

@Composable internal fun workspaceIndicatorProgress(selected:WorkspaceDestination,animated:Boolean):State<Float> =
    animateFloatAsState(selected.ordinal.toFloat(),
        animationSpec=if(animated)tween(AksaraMotionTokens.selectionMs) else snap(),label="workspace-selection")

@Composable internal fun WorkspaceBottomNavigation(selected:WorkspaceDestination,modifier:Modifier=Modifier) {
    val navigation=LocalWorkspaceNavigation.current
    val focus=LocalFocusManager.current
    val keyboard=LocalSoftwareKeyboardController.current
    val context=LocalContext.current
    val fallbackProgress=workspaceIndicatorProgress(selected,aksaraMotionAllowed())
    val progress=LocalWorkspaceNavigationIndicator.current?:fallbackProgress
    val selectionTone=AksaraThemeState.selectedSurface
    AksaraGlassSurface(modifier.widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().heightIn(min=56.dp),
        radius=24.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
        // One draw-only pill, behind the existing four equal touch targets.
        // Read progress in draw, not layout; never resample or tint the optical kernel.
        Box(Modifier.matchParentSize().drawBehind{
            val slot=size.width/WorkspaceDestination.entries.size
            val inset=3.dp.toPx()
            val w=(slot-2*inset).coerceAtLeast(0f)
            val h=(size.height-2*inset).coerceAtLeast(0f)
            val x=slot*progress.value.coerceIn(0f,WorkspaceDestination.entries.lastIndex.toFloat())+inset
            drawRoundRect(selectionTone,topLeft=Offset(x,inset),size=Size(w,h),
                cornerRadius=CornerRadius(h/2f))
        }.semantics{testTag="workspace-selected-pill"})
        Row(Modifier.fillMaxWidth().selectableGroup(),verticalAlignment=Alignment.CenterVertically) {
            WorkspaceDestination.entries.forEach { item ->
                val current=item==selected
                Column(Modifier.weight(1f).heightIn(min=56.dp)
                    .aksaraMotionClick(selected=current,onClick={
                        if(!current){focus.clearFocus(force=true);keyboard?.hide();AksaraFeedback.play(context,AksaraSound.SWITCH);navigation?.select(item)}
                    }).semantics{contentDescription=item.label;testTag="workspace-nav-"+item.label.lowercase();this.role=androidx.compose.ui.semantics.Role.Tab},
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    val ink=if(current)AksaraUnifiedGlass.primary else AksaraUnifiedGlass.secondary
                    AksaraIcon(item.icon,Modifier.size(22.dp),ink,navigationInk=true)
                    AksaraText(item.label,size=11f,weight=if(current)650 else 500,color=ink)
                }
            }
        }
    }
}

/** Content column of the chat on tablets, unfolded and landscape windows. */
internal val WorkspaceContentMaxWidth=840.dp
internal val WorkspaceHeaderHeight=72.dp
internal val WorkspaceBisikSize=64.dp
// The activity host supplies its existing primary state, without creating a second operation owner.
internal val LocalWorkspaceBisik=staticCompositionLocalOf<State<String?>?>{null}
/** A short window with the keyboard open keeps its height for messages and the composer, not for the header. */
@Composable internal fun workspaceHeaderHidden(imeOpen:Boolean):Boolean {
    val height=with(androidx.compose.ui.platform.LocalDensity.current){androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toDp()}
    return imeOpen&&height<480.dp
}

/** Fixed header geometry, independent of destination column spacing. */
@Composable internal fun WorkspaceHeaderRow(modifier:Modifier=Modifier,bisik:Boolean=true,content:@Composable RowScope.()->Unit) {
    Box(modifier.fillMaxWidth().height(WorkspaceHeaderHeight),contentAlignment=Alignment.Center) {
        Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp),content=content)
        // Independent of the width of either action, including unequal touch targets.
        if(bisik)LocalWorkspaceBisik.current?.value?.let { state -> Bisik(state,aksaraMotionAllowed(),Modifier.align(Alignment.Center)) }
    }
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
/** What the first message of a chat keeps free for the small island; it scrolls away with the message. */
internal val ChatIslandRoom=32.dp

/** Pages keep the island's height free above their title. In a [chat] it floats: messages pass behind it and nothing moves. */
@Composable internal fun WorkspaceIslandSlot(linux:Boolean,chat:ChatState?=null,onStop:(()->Unit)?=null){
    if(LocalWorkspaceInlineActivity.current)WorkspaceLiveActivity(linux,chat,onStop)
    else if(chat==null)Spacer(Modifier.height(LocalWorkspaceIslandHeight.current))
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
    when(runtime.latest["backup.operation"]?.status){
        "saving"->add(WorkspaceActivity("Backup",if(english)"Saving backup" else "Menyimpan backup",startedAtElapsedMs=runtime.latest["backup.operation"]?.startedAtElapsedMs?.takeIf{it>0}))
        "restoring"->add(WorkspaceActivity("Backup",if(english)"Restoring backup" else "Memulihkan backup",startedAtElapsedMs=runtime.latest["backup.operation"]?.startedAtElapsedMs?.takeIf{it>0}))
    }
    when(runtime.latest["cortex.backup"]?.status){
        "saving"->add(WorkspaceActivity("Cortex Backup",if(english)"Saving backup" else "Menyimpan backup",startedAtElapsedMs=runtime.latest["cortex.backup"]?.startedAtElapsedMs?.takeIf{it>0}))
        "restoring"->add(WorkspaceActivity("Cortex Backup",if(english)"Restoring backup" else "Memulihkan backup",startedAtElapsedMs=runtime.latest["cortex.backup"]?.startedAtElapsedMs?.takeIf{it>0}))
    }
    if(runtime.latest["gutenberg.download"]?.status=="running")add(WorkspaceActivity("Gutenberg",if(english)"Downloading book" else "Memuat turun buku",module="gutenberg"))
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
            "listening"->ThoughtState.LISTENING.label(english)
            "thinking"->ThoughtState.THINKING.label(english)
            "speaking"->"Speaking"
            "active"->if(english)"Voice session active" else "Sesi suara aktif"
            "muted"->if(english)"Muted" else "Senyap"
            "paused"->if(english)"Voice paused" else "Suara dijeda"
            else->null
        }
        if(status!=null){
            add(WorkspaceActivity("Voice",status,page="voice",startedAtElapsedMs=voice.startedAtElapsedMs.takeIf{it>0},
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
@Composable internal fun WorkspaceLiveActivity(linux:Boolean,chat:ChatState?=null,onStop:(()->Unit)?=null,extra:List<WorkspaceActivity> = emptyList(),forceVisible:Boolean=false,allowInteraction:Boolean=true,clockNow:()->Long={AksaraMonotonicClock.nowMillis()},allowVoiceStop:Boolean=false,allowVoiceOpen:Boolean=false,onReserveSpaceChange:(Boolean)->Unit={},
    expandedByHost:Boolean?=null,onCollapse:()->Unit={},onOpen:((WorkspaceActivity)->Unit)?=null,onBisikChange:((String?)->Unit)?=null) {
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
    // Modal hosts keep real operations visible. Ambient has no action and must not span a card.
    val ambient=LocalWorkspaceAmbient.current?.takeIf{operations.isEmpty()}?.takeIf{allowInteraction}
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
    // Stop is the only end of a voice conversation on its page, so nothing else takes its place there.
    val spoken=if(allowVoiceStop&&!allowVoiceOpen)operations.firstOrNull{it.label=="Voice"} else null
    val primary=spoken ?: recoveryLabel?.let{WorkspaceActivity("Recovery",it)} ?: extra.firstOrNull() ?: (if(linux)operations.firstOrNull{it.label in setOf("Ubuntu","Linux","Cortex")} ?: operations.firstOrNull() else operations.firstOrNull()) ?: notice?.let{WorkspaceActivity("Notice",workspaceNoticeLabel(it))} ?: ambient?.let{WorkspaceActivity("Ambient",it)}
    SideEffect{
        if(primary!=null)lastPrimary=primary
        // Suppressed ambient has no exit frame to preserve. Clear its retained
        // presentation so dismissing the modal during an exit cannot replay it.
        else if(!allowInteraction&&lastPrimary?.label=="Ambient")lastPrimary=null
        if(!interactive)ownExpanded=false
    }
    val collapse={ownExpanded=false;onCollapse()}
    val expand={if(openIsland!=null)openIsland() else ownExpanded=true}
    val activityVisibility=remember{MutableTransitionState(false)}
    activityVisibility.targetState=active
    // Only the main workspace host owns Bisik. Preserve external overlays and media artwork.
    val showBisik=forceVisible && chat!=null && expandedByHost!=null && allowInteraction && primary?.media==null
    val hideAmbientExit=!allowInteraction && primary==null && lastPrimary?.label=="Ambient"
    val islandOccupiesSpace=active||(!hideAmbientExit && lastPrimary!=null && (activityVisibility.currentState||activityVisibility.targetState))
    SideEffect{
        onReserveSpaceChange(islandOccupiesSpace)
        onBisikChange?.invoke(if(showBisik)bisikState(primary,failure) else null)
    }
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.TopCenter) {
    // Last label is retained only for the exit animation; no stale operation can be clicked.
    androidx.compose.animation.AnimatedVisibility(visibleState=activityVisibility,modifier=Modifier.align(Alignment.TopCenter),
        enter=if(motion) expandIn(expandFrom=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeIn(tween(AksaraMotionTokens.entranceMs)) else EnterTransition.None,
        exit=if(motion) shrinkOut(shrinkTowards=Alignment.TopCenter,animationSpec=spring(dampingRatio=.9f,stiffness=650f))+fadeOut(tween(AksaraMotionTokens.exitMs)) else ExitTransition.None
    ){
    if(hideAmbientExit)return@AnimatedVisibility
    val display=primary?:lastPrimary?:return@AnimatedVisibility
    val elapsedText=workspaceElapsedTimer(display.startedAtElapsedMs,active,clockNow)
    val open=expanded&&interactive&&active
    // The conversation is one touch away, not a list first.
    val toVoice=allowVoiceOpen&&active&&!open&&display.label=="Voice"&&onOpen!=null
    // Only the grown island and the details of a failure take the whole width. Everything else, a spoken
    // line included, is as wide as its words and wraps once it reaches the edge of the workspace.
    val widePresentation=open||recoveryDetails&&display.label=="Recovery"
    val roomy=widePresentation||display.label=="Ambient"||notice!=null&&display.label!="Notice"
    val compactDownload=!roomy&&display.compactDownloadStatus!=null
    val second=operations.firstOrNull{it.label!=display.label}?.takeIf{!widePresentation&&display.label!="Recovery"}
    val radius by androidx.compose.animation.core.animateDpAsState(if(open)28.dp else if(roomy||compactDownload)22.dp else 26.dp,
        if(motion)spring(dampingRatio=.9f,stiffness=650f) else androidx.compose.animation.core.snap(),label="island corner")
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=3.dp),horizontalArrangement=Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically) {
        AksaraGlassSurface(Modifier
            .weight(1f,fill=false).widthIn(max=520.dp)
            // While it grows or shrinks its edge is cut where it is now, in the same round corners as its glass.
            .then(if(motion)Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(radius)).animateContentSize(spring(dampingRatio=.86f,stiffness=420f),alignment=Alignment.TopCenter) else Modifier)
            .then(if(widePresentation)Modifier.fillMaxWidth() else Modifier.width(IntrinsicSize.Max))
            .semantics{testTag="dynamic-island-surface"},radius=radius,role=LiquidGlassRole.Floating,border=Color.Transparent,
            // The island shares the glass but stays still: no tilt, touch or dispersion on it.
            physics=false) {
            val islandPadding=if(open)Modifier.padding(horizontal=16.dp,vertical=10.dp)
                else if(compactDownload)Modifier.padding(start=12.dp,top=2.dp,end=8.dp,bottom=if(display.progress!=null)10.dp else 2.dp)
                else Modifier.padding(horizontal=if(display.label=="Ambient")16.dp else 12.dp,vertical=if(roomy)8.dp else 4.dp)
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
                    Row(Modifier.weight(1f).aksaraBouncyClick(enabled=interactive||toVoice||display.label=="Recovery"&&allowInteraction&&recovery!=null) { if(toVoice)onOpen?.invoke(display) else if(display.label=="Recovery")recoveryDetails=!recoveryDetails else if(open)collapse() else expand() }.semantics{contentDescription="Aksara Dynamic Island"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(!showBisik || display.thought==null && display.label!="Ambient") WorkspaceActivityMark(display,if(display.thought!=null)24.dp else 20.dp)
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
                    if(display.label!="Recovery"&&(interactive||allowVoiceStop&&display.label=="Voice")&&active&&!display.finished){
                        val media=display.media
                        val stopAction=when{
                            display.label=="Chat"&&current?.busy==true&&stop!=null->stop
                            cancellations.available(display.label)->{{cancellations.stop(display.label)}}
                            else->null
                        }
                        if(media!=null&&player!=null)WorkspaceHeaderIcon(if(media.playing)"pause" else "play",if(media.playing)uiLabel("Pause","Jeda") else uiLabel("Play","Main"),player.playPause)
                        else if(stopAction!=null)WorkspaceStopControl(stopAction)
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
    "Ubuntu","Cortex","Cortex Backup","Python"->"terminal"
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
                        if(!repeated&&cancellations.available(operation.label)) WorkspaceStopControl{cancellations.stop(operation.label)}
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
    val stopLabel=uiLabel("Stop operation","Hentikan operasi")
    Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onStop).semantics{contentDescription=stopLabel},contentAlignment=Alignment.Center){
        AksaraGlassSurface(Modifier.size(28.dp),radius=999.dp,shape=CircleShape,role=LiquidGlassRole.Floating,border=Color.Transparent){
            Box(Modifier.align(Alignment.Center).size(10.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp)).background(Color(0xFFEF4444)))
        }
    }
}
