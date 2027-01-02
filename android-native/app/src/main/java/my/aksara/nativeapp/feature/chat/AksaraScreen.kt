package my.aksara.nativeapp.feature.chat
import my.aksara.nativeapp.feature.core.WorkspaceDirectory

import my.aksara.nativeapp.AksaraPermission
import my.aksara.nativeapp.AksaraPermissions
import my.aksara.nativeapp.rememberAksaraPermission
import my.aksara.nativeapp.core.concurrency.runCatchingCancellable

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chrisbanes.haze.*
import io.noties.markwon.Markwon
import io.noties.markwon.ext.tables.TablePlugin
import my.aksara.nativeapp.R
import my.aksara.nativeapp.NativeLaunch
import my.aksara.nativeapp.feature.today.TodayScreen
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.splash.LaunchWelcome
import my.aksara.nativeapp.core.storage.Message
import my.aksara.nativeapp.core.platform.Attachment
import my.aksara.nativeapp.core.platform.AttachmentReader
import my.aksara.nativeapp.core.network.LargeUploadClient
import org.json.JSONArray
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.*

/** The active workspace focus also sits beneath the separately hosted Dynamic Island. */
internal val LocalWorkspaceVisibleFocus = staticCompositionLocalOf<MutableState<FocusedGlassBackdrop?>?> { null }

/** Only move the chat by the actual overflow, never an arbitrary huge distance. */
internal fun visibleMessageOverflow(
    itemOffset:Int,itemHeight:Int,viewportEnd:Int,afterPadding:Int
):Int=(itemOffset+itemHeight-(viewportEnd-afterPadding)).coerceAtLeast(0)

// During the transition, IME padding owns viewport motion. Follow the tail
// once the animated inset reaches its target, not once per inset pixel.
internal fun settledImeBottom(current:Int,target:Int):Int? =
    current.takeIf{it==target}

// A passive popup must not ride the keyboard's dismissal animation.
// Editable overlays still use imePadding so search/prompt fields remain visible.
internal fun overlayNeedsImeSpace(kind:String):Boolean = kind.startsWith("settings:") || kind in setOf(
    "settings","studio","library","novel","explorer","connectors","connection","thinking","quote-library","gutenberg"
)

/** Overlay pages that rebuild completely from their route after process death. */
internal val RestorableOverlayRoutes=setOf("connectors","dashboard","settings","library","quote-library","gutenberg","studio","studio-video","writing","weather","crypto","puzzles")

/** Overlays that take the whole screen; everything else is a panel with the chat and its wallpaper still in view. */
internal fun coversScene(kind:String):Boolean = overlayPage(kind)||kind.startsWith("settings")||
    kind in setOf("dashboard","connectors","memory-session-manager","voice","voice-audio","voice-fixture")

/** Kinds that are one page: moving between them changes the page and does not open another. */
internal fun overlayFamily(kind:String):String = when{
    // Dreaming Memory is a distinct directory route; never reuse its saved Settings page.
    kind in setOf("settings:core-memory","settings:memory-summary")->kind
    kind.startsWith("settings:")->"settings"
    kind=="studio-video"->"studio"
    kind=="thinking"->"connection"
    else->kind
}
/** Pages that show stored state only, so they may stay for the moment in which they leave. Voice ends at once. */
internal fun flowsAway(kind:String):Boolean = !kind.startsWith("voice")&&
    (coversScene(kind)||kind in setOf("connection","thinking","smart-clipboard","web-search-info","response-details"))

/** Pages that remember whether the Dashboard, Settings, Attachment or the chat opened them. */
internal fun overlayPage(kind:String):Boolean = kind in setOf(
    "library","quote-library","gutenberg","novel","studio","studio-video","writing","weather","crypto","puzzles",
    "explorer"
)

@Composable internal fun AksaraApp(vm: ChatViewModel = viewModel(), nativeRequest:NativeLaunch?=null, onNativeConsumed:(String)->Unit={}) {
    val context=LocalContext.current
    val appearance=remember(context.applicationContext){AksaraAppearanceController(context)}
    val account=remember(context.applicationContext){AksaraLocalAccount(context)}
    LaunchedEffect(account) { account.restorePicture() }
    val wallpaperPhoto=rememberAksaraWallpaperPhoto(appearance)
    CompositionLocalProvider(LocalAksaraAppearance provides appearance,LocalAksaraAccount provides account,LocalAksaraWallpaperPhoto provides wallpaperPhoto,
        androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(400)))) {
        AksaraAppContent(vm,nativeRequest,onNativeConsumed)
    }
}
@Composable private fun AksaraAppContent(vm:ChatViewModel,nativeRequest:NativeLaunch?,onNativeConsumed:(String)->Unit) {
    val live=vm.state.collectAsStateWithLifecycle()
    // Every word of a reply is a new state. The screen follows all but the words, which only the reply itself follows.
    val state by remember(live){derivedStateOf(SameButForWords){live.value}}
    val growingReply=remember(live){{id:String->growingReply(live.value,id)}}
    val growingReplyLength=remember(live){{id:String->growingReplyLength(live.value,id)}}
    val growingReplyChunks=remember(live){{id:String->growingReplyChunks(live.value,id)}}
    val ambientEpoch by AmbientAppEntry.epoch.collectAsStateWithLifecycle()
    val pendingMcp by vm.mcpApproval.collectAsStateWithLifecycle()
    val runtimeSnapshot by NativeRuntimeBus.state.collectAsStateWithLifecycle()
    val notice by NativeRuntimeBus.notice.collectAsStateWithLifecycle()
    val sentUndo by vm.sentUndo.collectAsStateWithLifecycle()
    LaunchedEffect(notice){
        val event=notice?:return@LaunchedEffect
        kotlinx.coroutines.delay(event.remaining(android.os.SystemClock.elapsedRealtime()))
        NativeRuntimeBus.expireNotice(event)
    }
    LaunchedEffect(sentUndo){
        val offer=sentUndo?:return@LaunchedEffect
        kotlinx.coroutines.delay(offer.remaining(android.os.SystemClock.elapsedRealtime()))
        vm.expireSentUndo(offer)
    }
    LaunchedEffect(state.loaded,state.busy){
        if(state.loaded)NativeRuntimeBus.publish("chat.lifecycle",if(state.busy)"running" else "idle")
    }
    val mediaActivity by AutonomousMediaService.updates.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // Interaction sound: a finished answer and a failed request, once per counter step, never on restore.
    LaunchedEffect(Unit){ AksaraFeedback.prepare(context) }
    var heardCompleted by remember { mutableIntStateOf(-1) }
    var heardFailed by remember { mutableIntStateOf(-1) }
    LaunchedEffect(state.completedRequests,state.failedRequests){
        if(heardCompleted>=0&&state.completedRequests>heardCompleted)AksaraFeedback.play(context,AksaraSound.COMPLETE)
        else if(heardFailed>=0&&state.failedRequests>heardFailed)AksaraFeedback.play(context,AksaraSound.ERROR)
        heardCompleted=state.completedRequests;heardFailed=state.failedRequests
    }
    var attachments by remember { mutableStateOf<List<Attachment>>(emptyList()) }
    var sentAttachmentPreview by remember { mutableStateOf<Pair<String,List<Attachment>>?>(null) }
    val previewOwner=sentAttachmentPreview?.first
    val previewInSession=previewOwner!=null&&state.messages.any{it.id==previewOwner}
    LaunchedEffect(previewOwner,previewInSession){
        if(previewOwner!=null&&vm.state.value.messages.none{it.id==previewOwner})sentAttachmentPreview=null
    }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    var attachmentLoading by remember { mutableStateOf(false) }
    var uploadStatus by remember { mutableStateOf<String?>(null) }
    var uploadJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val uploader = remember(context) { LargeUploadClient() }
    val cancellations=NativeRuntimeBus.cancellations
    val autonomousId=mediaActivity?.takeIf{it.state in setOf("queued","running")}?.id
    DisposableEffect(cancellations,context,autonomousId){
        val owner=Any()
        if(autonomousId!=null)cancellations.register("Autonomous",owner){AutonomousMediaService.stop(context.applicationContext,autonomousId)}
        onDispose{cancellations.unregister("Autonomous",owner)}
    }
    DisposableEffect(cancellations,uploadJob){
        val job=uploadJob
        if(job!=null)cancellations.register("Attachments",job){job.cancel()}
        onDispose{if(job!=null)cancellations.unregister("Attachments",job)}
    }
    val activityEnglish=uiLabel("en","ms")=="en"
    val integratedActivity=my.aksara.nativeapp.feature.dashboard.rememberIntegratedActivities()
    val liveActivity=remember(integratedActivity,activityEnglish,state.busy,state.responsePhase,state.executionTools,state.operationStartedElapsedMs,pendingMcp!=null,runtimeSnapshot.latest,mediaActivity?.state,mediaActivity?.startedAtElapsedMs,attachmentLoading,uploadStatus,state.providerRefreshing){activeWorkspaceOperations(state,runtimeSnapshot,mediaActivity,activityEnglish,approvalPending=pendingMcp!=null) + buildList {
        if(attachmentLoading)add(WorkspaceActivity("Attachments",uploadStatus ?: "Processing attachments"))
        if(state.providerRefreshing)add(WorkspaceActivity("Providers","Refreshing providers"))
        addAll(integratedActivity)
    }}
    var exportSelectedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(SessionTransferCodec.MIME)) { uri ->
        if(uri!=null) scope.launch {
            try {
                val plain=vm.exportSessions(exportSelectedSessionId)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri,"wt")?.use {
                        it.write(plain.toByteArray(Charsets.UTF_8))
                    } ?: error("Export file could not be opened.")
                }
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.ARCHIVE_EXPORTED)
                if(!kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){SessionTransferCodec.importable(plain)})
                    attachmentError=appText("Exported in full, but too large to import again. Use Backup to restore chats.","Dieksport sepenuhnya, tetapi terlalu besar untuk diimport semula. Guna Backup untuk pulihkan chat.")
            } catch(e:Exception) { attachmentError="Export failed: "+(e.message?:"try again") }
        }
    }
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            try {
                val data=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val output=java.io.ByteArrayOutputStream()
                        val buffer=ByteArray(8192)
                        while(true) {
                            val count=stream.read(buffer)
                            if(count<0)break
                            require(output.size()+count<=SessionTransferCodec.MAX_BYTES) {
                                "Import file exceeds 12 MB."
                            }
                            if(count>0)output.write(buffer,0,count)
                        }
                        output.toString("UTF-8")
                    } ?: error("Import file could not be opened.")
                }
                val count=vm.importSessions(data)
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.ARCHIVE_IMPORTED)
            } catch(e:Exception) { attachmentError="Import failed: "+(e.message?:"invalid format") }
        }
    }
    var pendingRemoteSelection by remember { mutableStateOf<List<Uri>>(emptyList()) }
    fun cancelPendingAttachments() {
        releaseCameraPhotos(context,pendingRemoteSelection)
        pendingRemoteSelection=emptyList()
    }
    fun beginAttachmentRead(uris:List<Uri>,remoteApproved:Boolean=false) {
        if(uris.isNotEmpty()&&!attachmentLoading) {
            attachmentLoading=true
            uploadJob=scope.launch {
                attachmentError=null
                val fresh=mutableListOf<Attachment>()
                var committed=false
                var parsingDocument=false
                try {
                    require(uris.size<=4 && attachments.size+uris.size<=4) {
                        "Maksimum 4 lampiran bagi satu mesej."
                    }
                    for(uri in uris){
                        val details=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){AttachmentReader.inspect(context,uri)}
                        val large=AttachmentReader.needsLargeUpload(details)
                        require(!large || remoteApproved) { "This file needs upload approval." }
                        val file=if(large){
                            uploadStatus="Preparing upload"
                            uploader.upload(context,uri,details){ percent ->
                                scope.launch { uploadStatus="Uploading attachment · ${percent}%" }
                            }.also { uploadStatus="Processing uploaded file" }
                        } else if(details.mimeType=="application/pdf") {
                            Attachment(details.name,sizeBytes=details.sizeBytes.coerceAtLeast(0))
                        } else {
                            parsingDocument=details.mimeType=="application/vnd.openxmlformats-officedocument.wordprocessingml.document"||details.name.endsWith(".docx",true)||details.mimeType.startsWith("text/")
                            uploadStatus=if(parsingDocument)"Extracting document text" else "Reading attachment"
                            AttachmentReader.read(context,uri).also{parsingDocument=false}
                        }
                        fresh+=my.aksara.nativeapp.core.platform.AttachmentPreviewReader.enrich(context,uri,details.mimeType,file)
                        if(details.mimeType=="application/pdf") {
                            parsingDocument=true
                            uploadStatus="Processing PDF locally"
                            val localDocument=AttachmentReader.readPdfLocally(context,uri)
                            parsingDocument=false
                            fresh[fresh.lastIndex]=fresh.last().copy(text=localDocument,media=null)
                        }
                    }
                    val selected=attachments+fresh
                    val encoded=selected.sumOf{it.media?.optString("data")?.length?:0}
                    val textSize=selected.sumOf{it.text.length}
                    require(encoded<=5_000_000 && textSize<=250_000) {
                        "The combined attachments are too large for one request."
                    }
                    attachments=selected
                    committed=true
                    attachmentError=null
                }catch(_:CancellationException){
                    attachmentError="Upload cancelled."
                }catch(e:Exception){
                    attachmentError=e.message?:"Attachment could not be uploaded."
                }finally{
                    if(!committed) {
                        // Only discard receipts acquired in this failed batch; never prior selections.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable){
                            kotlinx.coroutines.withTimeoutOrNull(5000){fresh.mapNotNull{it.receipt}.forEach{receipt->runCatchingCancellable{uploader.delete(receipt)}}}
                        }
                    }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable+kotlinx.coroutines.Dispatchers.IO) {
                        releaseCameraPhotos(context,uris)
                    }
                    attachmentLoading=false
                    uploadStatus=null
                    uploadJob=null
                }
            }
        }
    }
    fun handlePickedAttachments(uris:List<Uri>) {
        if(uris.isNotEmpty() && !attachmentLoading && pendingRemoteSelection.isEmpty()) {
            val requiresApproval=uris.any { uri ->
                runCatching {
                    AttachmentReader.needsLargeUpload(AttachmentReader.inspect(context,uri))
                }.getOrDefault(true) // Fail closed when a provider cannot be inspected.
            }
            if(requiresApproval) pendingRemoteSelection=uris
            else beginAttachmentRead(uris)
        }
    }
    // Photos and videos use Android's dedicated system Photo Picker.
    val photosPicker=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        handlePickedAttachments(uris)
    }
    val videosPicker=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        handlePickedAttachments(uris)
    }
    // Android has no dedicated Audio Picker contract; GetMultipleContents with audio/*
    // opens a type-filtered audio content picker instead of the generic document browser.
    val audioPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        handlePickedAttachments(uris)
    }
    val documentsPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        handlePickedAttachments(uris)
    }
    val camera=rememberPhoneCamera(onError={attachmentError=it}) { photo ->
        if(attachmentLoading||pendingRemoteSelection.isNotEmpty()){
            attachmentError="Finish the current attachment first."
            releaseCameraPhotos(context,listOf(photo))
        }else handlePickedAttachments(listOf(photo))
    }
    fun launchAttachmentPicker(category:String) {
        when(AttachmentSendPolicy.pickerRoute(category)) {
            AttachmentSendPolicy.PickerRoute.Photos ->
                photosPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            AttachmentSendPolicy.PickerRoute.Videos ->
                videosPicker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            AttachmentSendPolicy.PickerRoute.Audio -> audioPicker.launch("audio/*")
            AttachmentSendPolicy.PickerRoute.Documents -> documentsPicker.launch(AttachmentSendPolicy.mimeTypes(category))
        }
    }
    // Direct workspace navigation; no swipe or pager composition.
    val todayPage = 0
    val chatPage = 1
    val linuxPage = chatPage + 1
    var currentPage by rememberSaveable { mutableStateOf(chatPage) }
    // Today is a transient modal. Persisting its open bit can restore an
    // invisible modal input shield after session/activity lifecycle changes.
    var todayOpen by remember { mutableStateOf(false) }
    val workspaceBackdrop=remember { HazeState() }
    val pageFocusForIsland=remember { mutableStateOf<FocusedGlassBackdrop?>(null) }
    var todayFocusForIsland by remember { mutableStateOf<FocusedGlassBackdrop?>(null) }
    var islandFocusForIsland by remember { mutableStateOf<FocusedGlassBackdrop?>(null) }
    val modalRegistry=remember { AksaraModalRegistry() }
    val registeredFocus by aksaraModalFocusProgress(modalRegistry.active)
    val registeredFocusVisible=modalRegistry.active||registeredFocus>.001f
    val flatTheme=aksaraFlatTheme()
    val flatTodayBackdrop=remember { HazeState() }
    val flatWorkspaceScene=remember { HazeState() }
    val todayBackdrop=if(flatTheme) flatTodayBackdrop else workspaceBackdrop
    val workspaceScene=if(flatTheme) flatWorkspaceScene else workspaceBackdrop
    val flatIslandScene=remember { HazeState() }
    val islandScene=if(flatTheme)flatIslandScene else workspaceBackdrop
    var islandOpen by remember { mutableStateOf(false) }
    val islandFocus by aksaraModalFocusProgress(islandOpen)
    val islandFocusVisible=islandOpen||islandFocus>.001f
    LaunchedEffect(liveActivity.isEmpty()){if(liveActivity.isEmpty())islandOpen=false}
    val workspaceState=rememberSaveableStateHolder()
    var requestedPage by remember { mutableIntStateOf(currentPage) }
    val navigation=remember { WorkspaceNavigation { page -> requestedPage=page } }
    // Finish the input event before disposing the old view tree. Only one
    // destination is mounted, with a stable saveable-state key.
    LaunchedEffect(requestedPage) {
        if(requestedPage==todayPage) {
            todayOpen=true
            requestedPage=currentPage
            return@LaunchedEffect
        }
        if(requestedPage==currentPage)return@LaunchedEffect
        withFrameNanos { }
        val destination=requestedPage
        todayOpen=false
        android.util.Log.d("AksaraWorkspace","route $currentPage -> $destination")
        currentPage=destination
    }
    var chatLaunch by remember { mutableStateOf<NativeLaunch?>(null) }
    var tutorialDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var undoDraft by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(nativeRequest?.id) {
        val request=nativeRequest?:return@LaunchedEffect
        when(request.target){
            "today"->{navigation.today();onNativeConsumed(request.id)}
            "linux"->{navigation.select(WorkspaceDestination.CODE);onNativeConsumed(request.id)}
            "dashboard"->{navigation.select(WorkspaceDestination.EXPLORE);onNativeConsumed(request.id)}
            else -> {
                navigation.navigate(chatPage)
                if(request.uris.isNotEmpty()){
                    if(!attachmentLoading && pendingRemoteSelection.isEmpty() && attachments.size+request.uris.size<=4) pendingRemoteSelection=request.uris
                    else attachmentError="Shared attachment was not loaded; finish the current selection first."
                }
                chatLaunch=request.copy(uris=emptyList())
                onNativeConsumed(request.id)
            }
        }
    }
    var overlayVisible by remember { mutableStateOf(false) }
    // Shared transient route: the root and VoiceScreen select one character in the same composition.
    // The connector route keeps a pending authorization alive; the other restored routes are whole pages that
    // rebuild from stored state. Every remaining modal route stays transient across Activity recreation.
    val workspaceChatOverlay=rememberSaveable(saver=androidx.compose.runtime.saveable.Saver<MutableState<String?>,String>(
        save={it.value?.takeIf{route->route in RestorableOverlayRoutes}.orEmpty()},
        restore={mutableStateOf(it.takeIf{route->route in RestorableOverlayRoutes})}
    )){mutableStateOf<String?>(null)}
    // An app that a request in Chat or Voice opens. Served only while this screen is in front.
    val launchLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(launchLifecycle,navigation){
        launchLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED){
            ExploreLaunch.serve{module,given->
                // The app takes the screen from the voice page; the conversation goes on in the island.
                if(workspaceChatOverlay.value in setOf("voice","voice-audio"))workspaceChatOverlay.value=null
                ExploreLaunch.start(context,module,given){route->if(route=="today")navigation.today() else navigation.page(route)}
            }
        }
    }
    var todayDialogVisible by remember { mutableStateOf(false) }
    var linuxDialogVisible by remember { mutableStateOf(false) }
    val ambientLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val ambientPresentation by vm.ambient.islandState.collectAsStateWithLifecycle()
    val ambientIsland=ambientPresentation?.takeIf{it.remaining(android.os.SystemClock.elapsedRealtime())>0L}?.text
    var islandHeight by remember{mutableIntStateOf(0)}
    var reserveIslandSpace by remember{mutableStateOf(true)}
    val measuredIslandSlotHeight=with(LocalDensity.current){islandHeight.toDp()}
    val ambientUsers=remember(state.messages){AmbientProfile.activeUsers(state.messages)}
    val ambientLanguage=uiLabel("en","ms")
    val ambientProfile=remember(ambientUsers,state.archive,state.memoryEnabled,state.memoryNotes,ambientLanguage){
        AmbientProfile.derive(state,ambientUsers).copy(language=ambientLanguage)
    }
    val latestAmbientProfile by rememberUpdatedState(ambientProfile)
    val dashboardFocus by aksaraModalFocusProgress(todayOpen)
    val dashboardFocusVisible=todayOpen || dashboardFocus>.001f
    // Do not recompose the whole pager for each IME animation pixel.
    val imeDensity=LocalDensity.current
    // WindowInsets.ime is composable: resolve it before entering derivedStateOf.
    val pagerImeInsets=WindowInsets.ime
    val keyboardOpen by remember(imeDensity,pagerImeInsets) {
        derivedStateOf { pagerImeInsets.getBottom(imeDensity)>0 }
    }
    // Navigation/modal eligibility controls selection, never the lifetime of a published message.
    val ambientEligible by rememberUpdatedState(ambientEpoch>0L&&state.loaded&&!state.busy&&currentPage==chatPage&&!todayOpen&&workspaceChatOverlay.value==null&&!overlayVisible&&!todayDialogVisible&&!linuxDialogVisible&&!islandOpen&&pendingMcp==null&&pendingRemoteSelection.isEmpty()&&!attachmentLoading&&!keyboardOpen&&liveActivity.all{it.background}&&!registeredFocusVisible)
    LaunchedEffect(ambientPresentation){
        val event=ambientPresentation?:return@LaunchedEffect
        kotlinx.coroutines.delay(event.remaining(android.os.SystemClock.elapsedRealtime()))
        vm.ambient.expireIsland(event)
    }
    LaunchedEffect(ambientEpoch,state.loaded,ambientLifecycle) {
        if(ambientEpoch<=0L||!state.loaded)return@LaunchedEffect
        ambientLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while(true){
                val existing=vm.ambient.currentIsland()
                if(existing!=null){
                    // Selection waits on the same absolute deadline; only the presentation effect expires it.
                    kotlinx.coroutines.delay(existing.remaining(android.os.SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                    continue
                }
                if(!ambientEligible){snapshotFlow { ambientEligible }.first { it };continue}
                val message=vm.ambient.nextIsland(ambientEpoch,latestAmbientProfile)
                if(message!=null&&ambientEligible)vm.ambient.publishIsland(message,ambientEpoch)
                else {
                    launch { vm.ambient.refreshDashboardIfDue() }
                    kotlinx.coroutines.delay(vm.ambient.nextCheckDelay())
                }
            }
        }
    }
    val motionLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val motionBudget by produceState(false,context,motionLifecycle){
        motionLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED){
            // Let the initial workspace draw before scheduling optional motion work.
            withFrameNanos { }
            NativeResourceGovernor.observeExtraWork(context).collect { value=it }
        }
    }
    val effectBudget by produceState(false,context,motionLifecycle){
        motionLifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED){
            withFrameNanos { }
            NativeResourceGovernor.observeEffects(context).collect { value=it }
        }
    }
    // Main Chat requests foreground frame pacing even while the keyboard is
    // animating. Android owns the final refresh rate, power and thermal policy.
    // Preserve the existing policy for other destinations.
    val renderBudget=!keyboardOpen && !liveActivity.any { it.label in setOf("Ubuntu","Cortex") }
    FluidityRefreshHint(active=!overlayVisible && !todayOpen && (keyboardOpen || (currentPage==chatPage && state.busy)),
        permitted=currentPage==chatPage || (motionBudget && renderBudget))
    val workspaceChatState=if(attachmentError==null)state else remember(state,attachmentError){state.copy(error=attachmentError)}
    val islandSlotSpring by androidx.compose.animation.core.animateDpAsState(
        if(reserveIslandSpace)measuredIslandSlotHeight else 0.dp,
        animationSpec=if(motionBudget&&aksaraAnimationsEnabled())androidx.compose.animation.core.spring(dampingRatio=.9f,stiffness=650f) else androidx.compose.animation.core.snap(),
        label="island-space")
    // The spring runs a little past its target. Past zero that is a negative height, which layout refuses with a crash.
    val islandSlotHeight=islandSlotSpring.coerceAtLeast(0.dp)
    val headerBisik=remember{mutableStateOf<String?>(null)}
    // Selection follows currentPage after routing commits, never the requested tap.
    val activeDestination=WorkspaceDestination.entries.firstOrNull{it.page==currentPage}?:WorkspaceDestination.CHAT
    val navigationIndicator=workspaceIndicatorProgress(activeDestination,motionBudget&&aksaraAnimationsEnabled())
    CompositionLocalProvider(LocalAksaraModalRegistry provides modalRegistry,LocalWorkspaceNavigationIndicator provides navigationIndicator) {
    CompositionLocalProvider(LocalAksaraMotionBudget provides motionBudget, LocalAksaraEffectBudget provides effectBudget, LocalWorkspaceNavigation provides navigation,LocalWorkspaceActivity provides liveActivity,LocalWorkspaceAmbient provides ambientIsland,LocalWorkspaceNotice provides notice?.takeIf{it.remaining(android.os.SystemClock.elapsedRealtime())>0L},LocalWorkspaceIslandHeight provides islandSlotHeight,LocalWorkspaceChatState provides workspaceChatState,LocalWorkspaceRetry provides vm::regenerateFrom,LocalWorkspaceUndo provides sentUndo?.takeIf{it.available(state,android.os.SystemClock.elapsedRealtime())},LocalWorkspaceUndoAction provides {offer->scope.launch{vm.undoSentTurn(offer)?.let{restored->undoDraft=restored;navigation.chat()}};Unit},LocalWorkspaceDismiss provides {attachmentError=null;vm.dismissError()},LocalWorkspaceActionError provides attachmentError,LocalWorkspaceStop provides vm::stop,LocalWorkspaceCancellation provides cancellations,LocalWorkspaceInlineActivity provides false,LocalWorkspaceBisik provides headerBisik,LocalWorkspaceIslandOpen provides {islandOpen=true}){
    val page=currentPage
    CompositionLocalProvider(LocalWorkspaceWallpaperBackdrop provides workspaceBackdrop,LocalWorkspaceSceneBackdrop provides workspaceScene,LocalWorkspaceVisibleFocus provides pageFocusForIsland) {
    val launchVeil=LaunchWelcome.veil()
    Box(Modifier.fillMaxSize().workspacePointerOrigin().then(LaunchWelcome.watch())) {
        // The one wallpaper renderer is outside the destination's saveable-state scope.
        // Flat themes use the original scene sources; wallpaper mode remains wallpaper-only.
        Box(Modifier.fillMaxSize().then(if(flatTheme&&islandFocusVisible)Modifier.hazeSource(islandScene,zIndex=0f) else Modifier)) {
        Box(Modifier.fillMaxSize().then(if(flatTheme && dashboardFocusVisible) Modifier.hazeSource(todayBackdrop,zIndex=0f) else Modifier)) {
            Box(Modifier.fillMaxSize().then(if(flatTheme && (overlayVisible || linuxDialogVisible)) Modifier.hazeSource(workspaceScene,zIndex=0f) else Modifier)) {
                Box(Modifier.fillMaxSize().testTagCompat("workspace-wallpaper")) {
                    ChatWallpaper(Modifier.fillMaxSize().hazeSource(workspaceBackdrop))
                }
            }
        }
        }
    workspaceState.SaveableStateProvider(page) {
      var destinationReady by remember(page) { mutableStateOf(false) }
      LaunchedEffect(page) {
          withFrameNanos { }
          withFrameNanos { }
          destinationReady=true
          android.util.Log.d("AksaraWorkspace","destination composed: $page")
      }
      CompositionLocalProvider(LocalAksaraMotionBudget provides (destinationReady && motionBudget),LocalAksaraEffectBudget provides (destinationReady && effectBudget),LocalWorkspaceOpticsReady provides destinationReady) {
      // Never alpha-composite an entire Haze scene or embedded TerminalView
      // during routing. Local capsule and modal motion remain unchanged.
      Box(Modifier.fillMaxSize().then(launchVeil).aksaraModalForeground(registeredFocusVisible).then(if(registeredFocusVisible)Modifier.clearAndSetSemantics{} else Modifier)) {
      Box(Modifier.fillMaxSize().then(if(flatTheme&&islandFocusVisible)Modifier.hazeSource(islandScene,zIndex=1f) else Modifier).aksaraModalForeground(islandFocusVisible&&!flatTheme)) {
      Box(Modifier.fillMaxSize().aksaraModalForeground(dashboardFocusVisible && !flatTheme)) {
      if (page == linuxPage) {
        my.aksara.nativeapp.core.linux.CortexPreviewScreen(onBack={ navigation.chat() }, onDialogVisibilityChange={ linuxDialogVisible=it },onEraseLocal=vm::eraseLocalData,privacyEnabled=state.loaded&&!state.busy)
      } else if(page==WorkspaceDestination.CORE.page||page==WorkspaceDestination.EXPLORE.page) {
        CompositionLocalProvider(LocalBackdrop provides workspaceBackdrop) {
            WorkspaceDirectory(if(page==WorkspaceDestination.CORE.page)WorkspaceDestination.CORE else WorkspaceDestination.EXPLORE,
                state=workspaceChatState,onRefresh={vm.refreshProviders(probe=true)},onMode=vm::setMode,closeNotes=vm::closeNotes)
        }
      } else {
        AksaraScreen(workspaceChatState, growingReply=growingReply, growingReplyLength=growingReplyLength, growingReplyChunks=growingReplyChunks, onSend = { q ->
        val textDocs = attachments.filter { it.text.isNotBlank() }
        val text = AttachedDocuments.join(textDocs.map { it.name to it.text })
        val name = textDocs.joinToString(", ") { it.name }.take(100)
        val media = JSONArray().apply { attachments.mapNotNull { it.media }.forEach { put(it) } }
        val uploadedFiles = JSONArray().apply { attachments.mapNotNull { it.receipt }.forEach { put(it) } }
        val beforeSendId=vm.state.value.messages.lastOrNull{it.role=="user"}?.id
        val accepted=vm.send(q, text, name, media, uploadedFiles,attachments.map { it.name },attachmentSharing=attachments.isNotEmpty())
        if (accepted) {
            AksaraFeedback.play(context,AksaraSound.SEND)
            // The ViewModel has accepted the pending turn and will persist it before inference.
            // Do not carry sent media into the next message or discard it on a rejected turn.
            val admittedId=vm.state.value.messages.lastOrNull{it.role=="user"}?.id
            if(attachments.isNotEmpty()&&admittedId!=null&&admittedId!=beforeSendId){
                sentAttachmentPreview=admittedId to attachments.map{it.copy(text="",media=null,receipt=null)}
            }
            attachments = emptyList()
            attachmentError = null

        } else {
            attachmentError = vm.state.value.error ?: "Message not sent yet. Try again once connected."
        }
        accepted
    }, onQuote=vm::selectQuote, onStop = vm::stop, onRefresh = { vm.refreshProviders(probe=true) }, onMode = vm::setMode,
        onExportSessions = {
            exportSelectedSessionId = null
            exportPicker.launch("aksara-sesi.json")
        },
        onExportSession = { startId ->
            exportSelectedSessionId = startId
            exportPicker.launch(if (startId == null) "aksara-sesi.json" else "aksara-sesi-pilihan.json")
        },
        onDeleteSession = vm::deleteSession, onDeleteMessage=vm::deleteMessage,
        sentUndo=sentUndo,onUndoSentTurn=vm::undoSentTurn,
         undoDraft=undoDraft,onUndoDraftConsumed={undoDraft=null},
        onImportSessions = { importPicker.launch(arrayOf("application/json","text/plain")) },
        onEditAndSend = { id,q -> vm.forkAndSendFrom(id,q) },
        onBranch = { id -> vm.forkFrom(id) }, onRegenerate = vm::regenerateFrom,
        onSaveDraft = vm::saveOfflineDraft, onRemoveDraft = vm::removeOfflineDraft,
        onEraseLocal = vm::eraseLocalData,
        onWorkspaceCheckpoint=vm::checkpointWorkspace,
        onAttachWorkspace={ uri ->
            if(!attachmentLoading && pendingRemoteSelection.isEmpty() && attachments.size<4) {
                if(runCatching { AttachmentReader.needsLargeUpload(AttachmentReader.inspect(context,uri)) }.getOrDefault(true))
                    pendingRemoteSelection=listOf(uri)
                else beginAttachmentRead(listOf(uri))
            }else attachmentError="Finish pending attachments first"
        },
        onMemory = vm::setMemory, onClearMemory=vm::clearMemory, onClearAttachment = {
            val selected=attachments
            attachments=emptyList()
            selected.mapNotNull { it.receipt }.forEach { receipt ->
                scope.launch { uploader.delete(receipt) }
            }
        },
        onRestoreSession = {id->vm.ambient.hide(ambientEpoch);vm.restoreSession(id)}, onClear = {vm.clearScreen()},
        onNewSession={
            if(attachments.isNotEmpty() || attachmentLoading || pendingRemoteSelection.isNotEmpty())false
            else if(vm.clearScreen()){
                todayOpen=false;islandOpen=false
                vm.ambient.hide(ambientEpoch);true
            }else false
        },
        attachmentName = attachments.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name }?.take(150),
        attachmentPreviews=attachments,
        sentAttachmentPreviews=sentAttachmentPreview,
        attachmentSharingDisclosure=true,
        onRemoveAttachmentAt={index->attachments.getOrNull(index)?.let{removed->attachments=attachments.filterIndexed{i,_->i!=index};removed.receipt?.let{receipt->scope.launch{uploader.delete(receipt)}}}},
        attachmentLoading = attachmentLoading,
        uploadStatus = uploadStatus,
        onCancelUpload = { uploadJob?.cancel() },
        onPickAttachment = ::launchAttachmentPicker,
        onCamera = camera,
        onDismissError = { attachmentError = null; vm.dismissError() },
        onOverlayVisibilityChange = { overlayVisible=it }, sharedOverlay=workspaceChatOverlay,
        onOpenLinux={navigation.linux()},
        onOpenToday={navigation.today()},
        onPinSession=vm::pinSession,onRenameSession=vm::renameSession,onSearchMeaning=vm::searchMeaning,
        onContinueTask={vm.continueTask(it)},
        screenActive=currentPage==chatPage && !todayOpen,
        tutorialDraft=tutorialDraft?.takeIf{currentPage==chatPage},onTutorialDraftConsumed={tutorialDraft=null},
        externalRequest=chatLaunch?.takeIf{currentPage==chatPage},
        onExternalConsumed={ id->if(chatLaunch?.id==id)chatLaunch=null })
      }
      }
      val todayFocused=AksaraModalFocusLayer(todayBackdrop,dashboardFocus,Modifier.fillMaxSize())
      SideEffect { todayFocusForIsland=todayFocused }
      if(todayOpen) CompositionLocalProvider(LocalFocusedGlassBackdrop provides todayFocused) {
          TodayScreen(active=true,onBack={todayOpen=false},
              onDialogVisibilityChange={todayDialogVisible=it},modalBackdrop=todayBackdrop)
      }
      }
      val islandFocused=AksaraModalFocusLayer(islandScene,islandFocus,Modifier.fillMaxSize())
      SideEffect { islandFocusForIsland=islandFocused }
      BackHandler(enabled=islandOpen){islandOpen=false}
      }
      }
    }
    val registeredFocused=AksaraRegisteredModalHost(modalRegistry,workspaceBackdrop,registeredFocus)
    // Touching anywhere else shrinks the grown island again.
    if(islandOpen)Box(Modifier.fillMaxSize().clickable(remember{androidx.compose.foundation.interaction.MutableInteractionSource()},indication=null){islandOpen=false}.testTagCompat("dynamic-island-outside"))
    // One stable presentation above the registered modal stack: the same surface, small or grown.
    run {
        val voicePresentation=page==chatPage && !todayOpen && workspaceChatOverlay.value in setOf("voice","voice-audio","voice-fixture")
        val modalActive=voicePresentation||workspaceChatOverlay.value!=null||overlayVisible||linuxDialogVisible||todayOpen||registeredFocusVisible||pendingMcp!=null||pendingRemoteSelection.isNotEmpty()
        LaunchedEffect(modalActive){if(modalActive)islandOpen=false}
        // The space kept for the island is that of its small form; growing covers the page instead of moving it.
        var presentedHeight by remember{mutableIntStateOf(0)}
        LaunchedEffect(presentedHeight,islandFocusVisible){if(!islandFocusVisible)islandHeight=presentedHeight}
        CompositionLocalProvider(LocalBackdrop provides workspaceBackdrop,
            LocalFocusedGlassBackdrop provides (registeredFocused ?: islandFocusForIsland ?: todayFocusForIsland ?: pageFocusForIsland.value)) {
            val headerTop=aksaraDeviceMargins().top+if(page==chatPage&&workspaceHeaderHidden(keyboardOpen))0.dp else WorkspaceHeaderHeight
            Box(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top=if(modalActive)4.dp else headerTop)
                .then(launchVeil).onSizeChanged{presentedHeight=it.height}) {
                WorkspaceLiveActivity(page==linuxPage,workspaceChatState,vm::stop,forceVisible=true,allowInteraction=!modalActive,
                    allowVoiceStop=!registeredFocusVisible&&pendingMcp==null,allowVoiceOpen=!voicePresentation&&!registeredFocusVisible&&pendingMcp==null,onReserveSpaceChange={reserveIslandSpace=it},
                    expandedByHost=islandOpen,onCollapse={islandOpen=false},onBisikChange={headerBisik.value=it},onOpen={activity->
                        islandOpen=false
                        val target=activity.page
                        val from=WorkspaceDestination.entries.firstOrNull{it.page==page}
                        // Back from the voice page returns to the workspace it was opened from.
                        if(target=="voice"&&page!=chatPage&&from!=null)navigation.fromDirectory(from,target)
                        else if(target!=null)navigation.page(target)
                        else my.aksara.nativeapp.feature.dashboard.dashboardModule(activity.module)?.let{my.aksara.nativeapp.feature.dashboard.openModule(context,it,onRoute=navigation::page)}
                    })
            }
        }
    }
    LaunchWelcome.Content()
    }

    }
    }

    pendingMcp?.let { proposal ->
        AksaraNativeGlassDialog(onDismissRequest = { vm.resolveMcpApproval(proposal.id, ApprovalChoice.DENY) }) {
                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AksaraText(if(proposal.memory)uiLabel("Change Memory","Ubah Memori") else if(proposal.save)uiLabel("Save to app","Simpan ke aplikasi") else if(proposal.disclosure)uiLabel("Data Disclosure","Perkongsian Data") else if(proposal.engineering)uiLabel("Agent Approval","Kelulusan Agent") else if(proposal.serverConfirmation)uiLabel("Server Confirmation","Pengesahan Server") else uiLabel("MCP Approval","Kelulusan MCP"), size = 16f, weight = 650)
                        if(!proposal.memory){
                            AksaraText(proposal.server, size = 13f, weight = 600)
                            if(proposal.endpoint.isNotBlank())AksaraText(proposal.endpoint, size = if(proposal.save)13f else 10f, color = AksaraUnifiedGlass.secondary)
                            AksaraText(if(proposal.engineering)approvalScope(proposal.tool,uiLabel("en","ms")=="en") else proposal.tool, size = 12f)
                        }
                        var showExactData by remember(proposal.id){mutableStateOf(false)}
                        if(proposal.disclosure&&proposal.disclosureSummary.isNotBlank()){
                            AksaraText(proposal.disclosureSummary,size=11f,line=16f)
                            AksaraButton(if(showExactData)uiLabel("Hide exact data","Sembunyi data tepat") else uiLabel("View exact data","Lihat data tepat"),{showExactData=!showExactData},height=34.dp)
                        }
                        // Render ordinary MCP parameters as named fields, without changing the
                        // exact approved payload. Engineering and disclosure retain their existing review.
                        val fields=remember(proposal.id,proposal.arguments){
                            if(proposal.memory||proposal.save||proposal.engineering||proposal.disclosure||proposal.serverConfirmation)null
                            else runCatching{
                                val obj=org.json.JSONObject(proposal.arguments)
                                obj.keys().asSequence().map{key->key to obj.get(key).toString()}.toList()
                            }.getOrNull()?.takeIf{it.isNotEmpty()}
                        }
                        if(fields!=null){
                            AksaraButton(if(showExactData)uiLabel("Hide raw parameters","Sembunyikan parameter mentah") else uiLabel("View raw parameters","Lihat parameter mentah"),{showExactData=!showExactData},height=32.dp)
                        }
                        if((!proposal.disclosure||proposal.disclosureSummary.isBlank()||showExactData)&&proposal.arguments.isNotEmpty())
                            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                if(fields!=null&&!showExactData){
                                    fields.forEach{(name,value)->
                                        AksaraText(name,size=11f,weight=600,color=AksaraUnifiedGlass.primary)
                                        AksaraText(value,size=11f,line=16f)
                                    }
                                }else AksaraText(proposal.arguments, size = if(proposal.memory||proposal.save)14f else 11f, line = if(proposal.memory||proposal.save)20f else 16f)
                            }
                        if(!proposal.memory)AksaraText(if(proposal.save)uiLabel("Stays on this phone. Nothing that is already there is deleted.","Kekal dalam telefon ini. Tiada apa yang sedia ada dipadam.") else if(proposal.engineering)if(proposal.always)uiLabel("Runs with the permissions of this application. Always remembers only the patterns above, for this project folder, until you remove them in Cortex, OpenCode.","Berjalan dengan izin aplikasi ini. Sentiasa hanya mengingati corak di atas, untuk folder projek ini, sehingga dibuang di Cortex, OpenCode.") else uiLabel("Runs once with the permissions of this application.","Berjalan sekali dengan izin aplikasi ini.") else if(proposal.requestDisclosure)uiLabel("Allow this request and its authorized connector results to use this named route until the request ends. No provider fallback. Verified reads for a single named Google service or the named GitHub repository may reuse this approval; other actions require separate approval.","Benarkan permintaan ini dan hasil Connector yang diluluskan menggunakan laluan ini sehingga permintaan tamat. Tiada fallback penyedia. Tindakan baca disahkan bagi satu servis Google atau repositori GitHub yang dinamakan boleh menggunakan kelulusan ini; tindakan lain memerlukan kelulusan berasingan.") else if(proposal.disclosure)uiLabel("Allow this exact data to be sent once through the named route. No provider fallback.","Benarkan data tepat ini dihantar sekali melalui laluan yang dinyatakan. Tiada fallback provider.") else uiLabel("Parameters are sent to this server. Private results follow your Data Sharing setting.","Parameter dihantar ke server ini. Hasil peribadi mengikut tetapan Perkongsian Data."), size = 11f, color = AksaraUnifiedGlass.secondary)
                        if(proposal.engineering)Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if(proposal.always)AksaraButton(uiLabel("Always Allow","Sentiasa Benarkan"), { vm.resolveMcpApproval(proposal.id, ApprovalChoice.ALWAYS) }, Modifier.fillMaxWidth(), height = 40.dp)
                            AksaraButton(uiLabel("Allow Once","Benarkan Sekali"), { vm.resolveMcpApproval(proposal.id, ApprovalChoice.ONCE) }, Modifier.fillMaxWidth(), height = 40.dp)
                            AksaraButton(uiLabel("Deny","Tolak"), { vm.resolveMcpApproval(proposal.id, ApprovalChoice.DENY) }, Modifier.fillMaxWidth(), height = 40.dp)
                        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AksaraButton(uiLabel("Deny","Tolak"), { vm.resolveMcpApproval(proposal.id, ApprovalChoice.DENY) }, Modifier.weight(1f), height = 40.dp)
                            AksaraButton(if(proposal.requestDisclosure)uiLabel("Allow Request","Benarkan Permintaan")else if(proposal.disclosure||proposal.serverConfirmation)uiLabel("Allow Once","Benarkan Sekali") else if(proposal.save)uiLabel("Save","Simpan") else uiLabel("Approve","Benarkan"), { vm.resolveMcpApproval(proposal.id, ApprovalChoice.ONCE) }, Modifier.weight(1f), height = 40.dp)
                        }
                    }
                }
        }
    }

    // A document-picker selection is not consent for uploading multi-megabyte
    // files to a remote provider. Obtain a second explicit approval first.
    if(pendingRemoteSelection.isNotEmpty()) {
        AksaraNativeGlassDialog(onDismissRequest={cancelPendingAttachments()}) {
                AksaraGlassSurface(Modifier.fillMaxWidth(),radius=28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        AksaraText(uiLabel("Review attachments","Semak lampiran"),size=17f,weight=650)
                        Spacer(Modifier.height(8.dp))
                        AksaraText(uiLabel("Selected files may be sent to Gemini Files for analysis. Upload requires your approval. Avoid selecting sensitive documents unnecessarily.","Fail yang dipilih mungkin dihantar ke Gemini Files untuk dianalisis. Muat naik memerlukan kelulusan kau. Elakkan dokumen sensitif tanpa keperluan."),
                            size=12f,line=19f,color=AksaraColors.muted)
                        Spacer(Modifier.height(13.dp))
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            AksaraButton(uiLabel("Cancel","Batal"),{cancelPendingAttachments()},
                                Modifier.weight(1f),height=38.dp,size=11f)
                            AksaraButton(uiLabel("Allow upload","Benarkan upload"),{
                                val selected=pendingRemoteSelection
                                pendingRemoteSelection=emptyList()
                                beginAttachmentRead(selected,remoteApproved=true)
                            },Modifier.weight(1f),height=38.dp,size=10.5f)
                        }
                    }
                }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun AksaraScreen(state: ChatState, growingReply:(String)->Message?={null}, onSend: (String)->Boolean = {true}, onStop: ()->Unit = {}, onRefresh: ()->Unit = {},
    onQuote:(String)->Boolean={false}, onMode: (String)->Unit = {}, onRestoreSession: (String)->Unit = {}, onClear: ()->Unit = {}, attachmentName: String? = null,
    onPickAttachment: (String)->Unit = {}, onCamera: ()->Unit = {}, onDismissError: ()->Unit = {}, onMemory: (Boolean,String)->Unit = {_,_->}, onClearAttachment: ()->Unit = {}, initialOverlay: String? = null,
    attachmentLoading: Boolean = false,
    uploadStatus: String? = null, onCancelUpload: ()->Unit = {},
    onEditAndSend: (String,String)->Boolean = {_,_->false},
    onBranch: (String)->Boolean = {false}, onRegenerate: (String)->Boolean = {false},
    onExportSessions: ()->Unit = {}, onImportSessions: ()->Unit = {},
    onExportSession: (String?)->Unit = {}, onDeleteSession: suspend (String)->Boolean = { false },
    onDeleteMessage:suspend(String)->Boolean={false},
    sentUndo:SentTurnUndo?=null,onUndoSentTurn:suspend(SentTurnUndo)->String?={null},
    onSaveDraft: suspend(String)->Boolean = { false },
    onRemoveDraft: suspend(String)->Boolean = { false },
    onEraseLocal: suspend()->Boolean = { false },
    onWorkspaceCheckpoint:(String,Int,Int,Boolean,Boolean)->Unit={_,_,_,_,_->},
    onAttachWorkspace:(Uri)->Unit={},
    fixedTimestamp: Long? = null,
    onOverlayVisibilityChange:(Boolean)->Unit = {}, externalRequest:NativeLaunch?=null, onExternalConsumed:(String)->Unit={},onOpenLinux:()->Unit={},onOpenToday:()->Unit={},onContinueTask:(String)->Boolean={false},tutorialDraft:String?=null,onTutorialDraftConsumed:()->Unit={},screenActive:Boolean=true,
    onNewSession:()->Boolean={onClear();true},
    onSearchMeaning:suspend(String)->List<String> = {emptyList()},
    onPinSession:suspend(String,Boolean)->Boolean={_,_->false},onRenameSession:suspend(String,String)->Boolean={_,_->false},
     ambientEnabled:Boolean=false,ambientOpening:AmbientOpening?=null,onAmbientReplyVisible:(Boolean)->Unit={},
     attachmentPreviews:List<Attachment> = emptyList(),sentAttachmentPreviews:Pair<String,List<Attachment>>?=null,onRemoveAttachmentAt:(Int)->Unit={},attachmentSharingDisclosure:Boolean=false,undoDraft:String?=null,onUndoDraftConsumed:()->Unit={},sharedOverlay:MutableState<String?>?=null,onClearMemory:()->Unit={onMemory(false,"")},growingReplyLength:(String)->Int?={id->growingReply(id)?.text?.length},growingReplyChunks:(String)->StreamingMessageList?={null}) {
    val sendHapticView=androidx.compose.ui.platform.LocalView.current
    val rootBackdrop=LocalWorkspaceWallpaperBackdrop.current
    val backdrop = rootBackdrop ?: remember { HazeState() }
    val flatTheme=aksaraFlatTheme()
    val rootScene=LocalWorkspaceSceneBackdrop.current
    val localScene=remember { HazeState() }
    val scene = if(flatTheme) rootScene ?: localScene else backdrop
    // Modal visibility is transient; restoring it across workspaces can leave stale input shields.
    val localOverlay=remember(initialOverlay) { mutableStateOf(initialOverlay) }
    var overlay by (sharedOverlay ?: localOverlay)
    var messageActions by remember { mutableStateOf<List<MessageContextAction>>(emptyList()) }
    var messageActionId by remember { mutableStateOf<String?>(null) }
    var selectionMessageId by remember { mutableStateOf<String?>(null) }
    var connectionParent by remember { mutableStateOf<String?>(null) }
    var voiceParent by remember { mutableStateOf<String?>(null) }
    var sessionsParent by remember { mutableStateOf<String?>(null) }
    var literarySearchId by rememberSaveable { mutableIntStateOf(-1) }
    var composerThinkingOpen by remember { mutableStateOf(false) }
    var composerThinkingClosing by remember { mutableStateOf(false) }
    var composerThinkingPending by remember { mutableStateOf(false) }
    val thinkingMotionAllowed=aksaraMotionAllowed()
    fun dismissComposerThinking(){
        if(thinkingMotionAllowed)composerThinkingClosing=true else composerThinkingOpen=false
    }
    LaunchedEffect(composerThinkingClosing){
        if(composerThinkingClosing){
            kotlinx.coroutines.delay(AksaraMotionTokens.exitMs.toLong())
            composerThinkingOpen=false
            composerThinkingClosing=false
        }
    }
    val thinkingFocus=aksaraModalFocusProgress(composerThinkingOpen)
    var composerBounds by remember{mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)}
    val pageScope=rememberCoroutineScope()
    val pages=remember{FluidPages(pageScope)}
    // Set by a page that closes, so that the page it uncovers does not arrive as a new one.
    val returning=remember{booleanArrayOf(false)}
    remember(overlay){
        val before=pages.live?.kind
        val fromButton=before=="dashboard"||before==null&&overlay=="settings"
        pages.present(overlay,overlay?.let(::overlayFamily),overlay?.let(::flowsAway)==true,returning[0],if(fromButton&&!returning[0])WorkspacePointerOrigin.recent() else null)
        returning[0]=false
    }
    LaunchedEffect(overlay,thinkingMotionAllowed){pages.move(thinkingMotionAllowed)}
    // Read as facts, not as numbers: the screen is not composed again for every step of the motion.
    val pageFocusVisible by remember{derivedStateOf{pages.focus.value>.001f}}
    val pageFocusCovers by remember{derivedStateOf{pages.focus.value>=FluidMotion.COVERED}}
    val thinkingFocusShown by remember{derivedStateOf{thinkingFocus.value>.001f}}
    val thinkingFocusCovers by remember{derivedStateOf{thinkingFocus.value>=FluidMotion.COVERED}}
    val focusVisible=overlay!=null || pageFocusVisible
    val thinkingFocusVisible=composerThinkingOpen||thinkingFocusShown
    LaunchedEffect(focusVisible,thinkingFocusVisible) { onOverlayVisibilityChange(focusVisible||thinkingFocusVisible) }
    DisposableEffect(Unit) { onDispose { sharedOverlay?.value=null;onOverlayVisibilityChange(false) } }
    val voiceIndicator by my.aksara.nativeapp.feature.voice.VoiceConversation.link.collectAsStateWithLifecycle()
    var voiceFoundation by remember { mutableStateOf<String?>(null) }
    var finalizedDictation by remember { mutableStateOf("") }
    var confirmDictationOnResult by remember { mutableStateOf(false) }
    var voiceHolding by remember { mutableStateOf(false) }
    var voiceCancelling by remember { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var composerFocused by remember { mutableStateOf(false) }
    var previousComposerIme by remember { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTutorialDraft by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(undoDraft,screenActive){
        val restored=undoDraft?:return@LaunchedEffect
        if(!screenActive)return@LaunchedEffect
        if(!undoDraftNeedsConfirmation(draft,editingId!=null,restored)){draft=restored;overlay=null}
        else{pendingTutorialDraft=restored;overlay="undo-draft"}
        onUndoDraftConsumed()
    }
    LaunchedEffect(tutorialDraft){
        val text=tutorialDraft?:return@LaunchedEffect
        if(draft.isBlank()&&editingId==null){draft=text;overlay=null}
        else{pendingTutorialDraft=text;overlay="tutorial-draft"}
        onTutorialDraftConsumed()
    }
    var selectedResponseId by remember { mutableStateOf<String?>(null) }
    val jumpScope = rememberCoroutineScope()
    var startingNewSession by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val listenScope=rememberCoroutineScope()
    val listen=remember(context,listenScope){MessageListenEngine(context,listenScope)}
    val speech=remember(context){my.aksara.nativeapp.feature.voice.AksaraSpeechInput(context)}
    val listeningMode=ReplyListener.mode
    /** Where the chat was scrolled by hand while a reply is read, the voice does not pull it back. */
    var followVoice by remember{mutableStateOf(true)}
    LaunchedEffect(ReplyListener.messageId){followVoice=true}
    fun stopListening(){listen.stop();ReplyListener.listenTo(false,null)}
    var heldResult by remember{mutableStateOf<String?>(null)}
    var holdReleased by remember{mutableStateOf(false)}
    var holdRequested by remember{mutableStateOf(false)}
    val currentSend by rememberUpdatedState(onSend)
    fun submit(text:String):Boolean = currentSend(text)
    val activeScreen by rememberUpdatedState(screenActive)
    val holdMaySend by rememberUpdatedState(screenActive&&state.loaded&&!state.busy&&!attachmentLoading&&attachmentName.isNullOrBlank())
    fun appendSpeech(text:String){
        draft=ComposerDraft.append(draft,text," ")
    }
    fun commitHeld(text:String){
        if(holdMaySend&&draft.isBlank()&&editingId==null&&submit(text))return
        appendSpeech(text)
    }
    fun cancelSpeech(){speech.cancel();heldResult=null;holdReleased=false;holdRequested=false;finalizedDictation="";confirmDictationOnResult=false;voiceFoundation=null}
    fun beginDictation(){
        stopListening()
        voiceFoundation="microphone"
        finalizedDictation="";confirmDictationOnResult=false
        speech.start("dictation"){text->
            if(confirmDictationOnResult){appendSpeech(text);voiceFoundation=null;confirmDictationOnResult=false}
            else finalizedDictation=text
        }
    }
    val microphone=rememberAksaraPermission(AksaraPermission.MICROPHONE)
    fun requestDictation(){
        if(speech.owner!=null)return
        voiceFoundation="microphone"
        microphone.request(true){granted->
            if(granted&&activeScreen&&voiceFoundation=="microphone")beginDictation()
            else if(!granted&&voiceFoundation=="microphone")voiceFoundation=null
        }
    }
    BackHandler(enabled=screenActive&&voiceFoundation!=null&&overlay==null){cancelSpeech()}
    LaunchedEffect(screenActive){if(!screenActive){cancelSpeech();listen.stop()}}
    LaunchedEffect(speech.error){if(speech.error!=null&&holdReleased){holdReleased=false;holdRequested=false;heldResult=null}}
    RegisterWorkspaceCancellation("Microphone",speech.owner!=null,::cancelSpeech)
    RegisterWorkspaceCancellation("Reading Mode",listeningMode){stopListening()}
    LaunchedEffect(listeningMode){NativeRuntimeBus.publish("reading.mode",if(listeningMode)"active" else "idle")}
    LaunchedEffect(speech.owner,speech.preparingDictation){NativeRuntimeBus.publish("microphone.capture",if(speech.owner!=null&&!speech.preparingDictation)"running" else "idle")}
    DisposableEffect(Unit){onDispose{NativeRuntimeBus.publish("reading.mode","idle");NativeRuntimeBus.publish("microphone.capture","idle")}}
    DisposableEffect(speech){onDispose{speech.cancel()}}
    RegisterWorkspaceCancellation("Listen",listen.activeId!=null,listen::stop)
    LaunchedEffect(listen.error){if(listen.error!=null)NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.AUDIO_UNAVAILABLE)}
    val listenLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(listen,listenLifecycle){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP){listen.stop();cancelSpeech()}
        }
        listenLifecycle.addObserver(observer)
        onDispose{listenLifecycle.removeObserver(observer);listen.stop()}
    }

    val margins = aksaraDeviceMargins()
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    var autoFollow by rememberSaveable { mutableStateOf(true) }
    var checkpointRestored by rememberSaveable { mutableStateOf(false) }
    val ambientVisible=ambientOpening?.let{it.visible.isNotEmpty()&&!it.consumed&&it.anchor==state.messages.lastOrNull()?.id}==true
    LaunchedEffect(ambientVisible,autoFollow,screenActive,overlay) { onAmbientReplyVisible(ambientVisible&&autoFollow&&screenActive&&overlay==null) }
    DisposableEffect(Unit){onDispose{onAmbientReplyVisible(false)}}
    LaunchedEffect(state.loaded) {
        if(!state.loaded || checkpointRestored)return@LaunchedEffect
        state.restoredWorkspace?.let{saved->
            if(draft.isBlank())draft=saved.draft
            autoFollow=saved.follow
            if(!saved.follow)list.scrollToItem(saved.index.coerceIn(0,state.messages.size),saved.offset)
        }
        checkpointRestored=true
    }
    // A result of Search Chats: brought to the top of the chat and lit for a moment.
    var found by remember { mutableStateOf<ChatFound?>(null) }
    val foundShown=found?.takeIf{target->state.messages.any{it.id==target.id}}
    val foundLight=remember{androidx.compose.animation.core.Animatable(0f)}
    LaunchedEffect(foundShown) {
        val target=foundShown?:return@LaunchedEffect
        val index=state.messages.indexOfFirst{it.id==target.id}
        autoFollow=false
        foundLight.snapTo(1f)
        // The first item is the leading slot.
        list.scrollToItem(index+1)
        withFrameNanos { }
        val layout=list.layoutInfo
        val height=layout.visibleItemsInfo.firstOrNull{it.index==index+1}?.size?:0
        val room=layout.viewportEndOffset-layout.afterContentPadding
        // A long answer opens at the words, not at its first line.
        if(height>room)list.scrollBy((height*ChatSearch.depth(state.messages[index],target.query)-room*.3f).coerceAtLeast(0f))
        kotlinx.coroutines.delay(1_100)
        foundLight.animateTo(0f,androidx.compose.animation.core.tween(700))
    }
    val checkpointAction by rememberUpdatedState(onWorkspaceCheckpoint)
    val checkpointMessageId by rememberUpdatedState(state.messages.lastOrNull()?.id)
    LaunchedEffect(list,checkpointRestored) {
        if(checkpointRestored) snapshotFlow { listOf(draft,list.firstVisibleItemIndex,list.firstVisibleItemScrollOffset,autoFollow,checkpointMessageId) }
            .distinctUntilChanged().collect {
                checkpointAction(draft,list.firstVisibleItemIndex,list.firstVisibleItemScrollOffset,autoFollow,false)
            }
    }
    val checkpointLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(checkpointLifecycle,checkpointRestored) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(checkpointRestored && event==androidx.lifecycle.Lifecycle.Event.ON_STOP)
                checkpointAction(draft,list.firstVisibleItemIndex,list.firstVisibleItemScrollOffset,autoFollow,true)
        }
        checkpointLifecycle.addObserver(observer)
        onDispose { checkpointLifecycle.removeObserver(observer) }
    }
    DisposableEffect(checkpointRestored) {
        onDispose { if(checkpointRestored)checkpointAction(draft,list.firstVisibleItemIndex,list.firstVisibleItemScrollOffset,autoFollow,true) }
    }
    // Track only visibility transitions; the keyboard animates its insets every frame.
    // Pixel-by-pixel effect restarts caused expensive repeated LazyColumn scrolling.
    val imeDensity=LocalDensity.current
    val chatImeInsets=WindowInsets.ime
    val chatImeTargetInsets=WindowInsets.imeAnimationTarget
    val hasFollowContent by rememberUpdatedState(state.messages.isNotEmpty()||ambientOpening!=null)
    val lastReply by rememberUpdatedState(state.messages.lastOrNull())
    val followInputs by rememberUpdatedState(listOf(state.messages.size,state.messages.lastOrNull()?.id,
        state.messages.lastOrNull()?.text?.length,state.busy,state.responsePhase,state.executionTools,
        ambientOpening?.epoch,ambientOpening?.revealed,ambientOpening?.typing))
    // A single collector owns programmatic scrolling. Dragging suspends following,
    // while composer focus or returning to the bottom explicitly resumes it.
    LaunchedEffect(list) {
        launch {
            list.interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is DragInteraction.Start -> { autoFollow = false; followVoice = false }
                    is DragInteraction.Stop, is DragInteraction.Cancel -> {
                        if (!list.canScrollForward) autoFollow = true
                    }
                }
            }
        }
        launch {
            snapshotFlow { !list.canScrollForward }.collect { atBottom ->
                if (atBottom) autoFollow = true
            }
        }
    }
    // One tail-follow owner for IME, streaming and composer focus. During IME
    // animation the viewport is already resized by imePadding; avoid competing
    // scroll mutations and settle the actual overflow after the final inset.
    LaunchedEffect(list, chatImeInsets, chatImeTargetInsets, imeDensity) {
        snapshotFlow {
            Triple(autoFollow&&checkpointRestored&&hasFollowContent,followInputs to lastReply?.takeIf{it.incomplete}?.let{growingReplyLength(it.id)},
                settledImeBottom(chatImeInsets.getBottom(imeDensity),chatImeTargetInsets.getBottom(imeDensity)))
        }.collectLatest { (following,_,settled) ->
            if(!following||settled==null)return@collectLatest
            withFrameNanos { }
            if(!autoFollow)return@collectLatest
            val last=list.layoutInfo.totalItemsCount-1
            if(last<0)return@collectLatest
            if(list.layoutInfo.visibleItemsInfo.none{it.index==last})list.scrollToItem(last)
            if(!autoFollow)return@collectLatest
            val layout=list.layoutInfo
            val visibleLast=layout.visibleItemsInfo.lastOrNull{it.index==last}?:return@collectLatest
            val overflow=visibleMessageOverflow(visibleLast.offset,visibleLast.size,layout.viewportEndOffset,layout.afterContentPadding)
            if(overflow>0)list.scrollBy(overflow.toFloat())
        }
    }
    // The voice is followed to a message that has left the screen; within it, the text shows its own sentence.
    LaunchedEffect(followVoice,ReplyListener.messageId){
        val at=ReplyListener.messageId?.takeIf{followVoice}?.let{id->state.messages.indexOfFirst{it.id==id}}?.takeIf{it>=0}?:return@LaunchedEffect
        if(list.layoutInfo.visibleItemsInfo.none{it.index==at+1})list.scrollToItem(at+1)
    }
    val seenMotionMessages=remember(state.loaded){state.messages.mapTo(mutableSetOf<String>()){it.id}}
    val keyboard = LocalSoftwareKeyboardController.current
    val workspaceNavigation=LocalWorkspaceNavigation.current
    var connectorsParent by remember { mutableStateOf<String?>(null) }
    // Pages opened from the Dashboard or Settings return there; opened from the chat they return to the chat.
    var pageParent by rememberSaveable { mutableStateOf<String?>(null) }
    val dashboardScroll=androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    fun open(requested: String) {
        if(speech.owner!=null||voiceFoundation!=null)cancelSpeech()
        composerThinkingOpen=false;composerThinkingClosing=false;composerThinkingPending=false
        val value=my.aksara.nativeapp.feature.voice.VoiceEntryPolicy.route(requested,my.aksara.nativeapp.feature.voice.IlmuVoiceConsent.allowed(context))
        returning[0]=false
        focus.clearFocus(); keyboard?.hide()
        if(value=="today"){
            // Today opens above the current page, so its back returns to that page.
            workspaceNavigation?.today() ?: onOpenToday()
            return
        }
        if(value=="library-shortcut"||overlayPage(value)){
            if(overlay==null||!overlayPage(overlay!!))pageParent=overlay?.let{if(it=="dashboard"||it=="attachments")it else if(it=="settings"||it.startsWith("settings:"))"settings" else null}
        }
        if(value=="library-shortcut"){literarySearchId=-1;overlay="library";return}
        if(value=="novel"){overlay="library";return}
        if(value=="linux-page"){overlay=null;onOpenLinux();return}
        if(value in setOf("launch-ubuntu","launch-opencode")){
            overlay=null
            // CortexPreviewScreen consumes requestedSlot and selects its native agent panel.
            workspaceNavigation?.linux(value.removePrefix("launch-")) ?: onOpenLinux()
            return
        }
        if(value in setOf("voice","voice-audio","voice-permission","voice-permission-audio","voice-external-confirm","voice-foundation-notes","voice-foundation-translation")){cancelSpeech();stopListening()}
        val voiceRoutes=setOf("voice","voice-audio","voice-permission","voice-permission-audio","voice-external-confirm","voice-foundation-notes","voice-foundation-translation")
        if(value in voiceRoutes&&overlay !in voiceRoutes)voiceParent=overlay
        if(value=="memory-session-manager")sessionsParent=overlay?.let{if(it=="settings"||it.startsWith("settings:"))"settings:Chat & Lampiran" else it}
        if(value=="connection")connectionParent=overlay?.takeIf{it=="thinking"||it=="settings"||it.startsWith("settings:")}
        else connectionParent=null
        if(value=="connectors") connectorsParent=overlay?.let{when{it=="settings"||it.startsWith("settings:")->"settings:privacy";it=="dashboard"->it;else->null}}
        overlay = value
    }
    val composerFocusRequester=remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(externalRequest?.id) {
        val request=externalRequest?:return@LaunchedEffect
        if(request.text.isNotBlank()){
            draft=ComposerDraft.append(draft,request.text,"\n\n")
            editingId=null
        }
        when(request.target){
            "voice"->my.aksara.nativeapp.feature.voice.VoiceEntryPolicy.externalVoiceRoute(overlay,my.aksara.nativeapp.feature.voice.VoiceConversation.live.value)?.let(::open)
            "settings"->open("settings")
            // The Dashboard button in one of the integrated apps.
            "dashboard"->open("dashboard")
            // The Weather widget.
            "weather"->open("weather")
            "memory-summary"->open("settings:memory-summary")
            else->overlay=null
        }
        if(request.focusComposer){
            androidx.compose.runtime.withFrameNanos { }
            composerFocusRequester.requestFocus()
            keyboard?.show()
        }
        onExternalConsumed(request.id)
    }
    val fluidity=true // Shared visual tokens only; literary content access rules remain unchanged.
    fun dismissOverlay() {
        if(overlay=="message-actions"){messageActions=emptyList();messageActionId=null}
        if(overlay=="message-select-text")selectionMessageId=null
        if(overlay in setOf("tutorial-draft","undo-draft"))pendingTutorialDraft=null
        returning[0]=true
        overlay = when(overlay){
            "smart-clipboard"->"attachments"
            "web-search-info"->"dashboard"
            "connectors"->connectorsParent.also{connectorsParent=null}
            "connection"->connectionParent.also{connectionParent=null}
            "voice","voice-audio","voice-permission","voice-permission-audio","voice-external-confirm","voice-foundation-notes","voice-foundation-translation"->voiceParent.also{voiceParent=null}
            "memory-session-manager"->sessionsParent.also{sessionsParent=null}
            else->if(overlay?.let(::overlayPage)==true)pageParent.also{pageParent=null} else null
        }
        if(overlay==null)workspaceNavigation?.returnFromDirectory()
    }
    LaunchedEffect(workspaceNavigation?.requestedPage,screenActive){
        val page=workspaceNavigation?.requestedPage
        if(screenActive&&page!=null){workspaceNavigation.consumePage();open(page)}
    }
    fun startNewChat() {
        if(startingNewSession||!state.loaded||state.busy)return
        startingNewSession=true
        jumpScope.launch {
            try {
                if(attachmentLoading || attachmentName!=null) {
                    NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.ATTACHMENTS_PENDING)
                } else if(draft.isNotBlank()&&!onSaveDraft(draft)) {
                    NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.DRAFT_SAVE_FAILED)
                } else if(onNewSession()) {
                    draft="";editingId=null;pendingTutorialDraft=null;selectedResponseId=null;autoFollow=true;overlay=null
                } else NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.SESSION_BUSY)
            } finally {startingNewSession=false}
        }
    }
    val backProgress=fluidityBackProgress(enabled=screenActive && overlay!=null,animated=fluidity&&aksaraMotionAllowed(),pages=pages,closes={true},onBack={dismissOverlay()})
    val imeOpen by remember(chatImeInsets,imeDensity){derivedStateOf{chatImeInsets.getBottom(imeDensity)>0}}
    val composerExpanded=screenActive&&(composerFocused||imeOpen||draft.isNotEmpty()||!attachmentName.isNullOrBlank()||attachmentLoading||voiceHolding||composerThinkingOpen||composerThinkingPending)
    LaunchedEffect(imeOpen,screenActive){
        if(!screenActive){composerThinkingOpen=false;composerThinkingClosing=false;composerThinkingPending=false;composerFocused=false}
        else if(previousComposerIme&&!imeOpen){
            if(draft.isEmpty()&&attachmentName.isNullOrBlank())focus.clearFocus()
        }
        previousComposerIme=imeOpen&&screenActive
    }
    LaunchedEffect(imeOpen,composerThinkingPending,screenActive,overlay){
        if(!screenActive||overlay!=null)composerThinkingPending=false
        else if(composerThinkingPending&&!imeOpen){
            androidx.compose.runtime.withFrameNanos { }
            composerThinkingOpen=true;composerThinkingPending=false
        }
    }
    LaunchedEffect(composerExpanded,overlay){if(!composerExpanded||overlay!=null){composerThinkingOpen=false;composerThinkingClosing=false;composerThinkingPending=false}}
    val composerRadius by androidx.compose.animation.core.animateDpAsState(
        if(composerExpanded)20.dp else 24.dp,
        animationSpec=if(aksaraMotionAllowed())androidx.compose.animation.core.spring(dampingRatio=.85f,stiffness=600f) else androidx.compose.animation.core.snap(),label="composer radius")
    BackHandler(enabled=screenActive&&composerThinkingOpen){dismissComposerThinking()}
    CompositionLocalProvider(LocalBackdrop provides backdrop,LocalFluidityEnabled provides fluidity,LocalFluidityIme provides imeOpen) {
        // Keep the cinematic wallpaper and backdrop at a stable viewport size.
        // Only the actual content (and open overlays) follows the keyboard inset.
        BoxWithConstraints(Modifier.fillMaxSize().testTagCompat("app")) {
            val viewportHeight = maxHeight
            // Flat themes retain the foreground scene; wallpaper mode keeps it out of the optical source.
            Box(Modifier.fillMaxSize().then(if(flatTheme && (focusVisible||thinkingFocusVisible)) Modifier.hazeSource(scene,zIndex=1f) else Modifier)) {
            if(rootBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(backdrop))
            Column(Modifier.fillMaxSize().imePadding().safeDrawingPadding().aksaraModalForeground((pageFocusCovers||thinkingFocusCovers) && !flatTheme)
                .padding(start=margins.horizontal,end=margins.horizontal,
                    top=margins.top,bottom=margins.bottom),horizontalAlignment=Alignment.CenterHorizontally) {
                if(!workspaceHeaderHidden(imeOpen)) WorkspaceHeaderRow(Modifier.testTagCompat("topbar")) {
                    WorkspaceHeaderIcon("menu","Dashboard",{AksaraFeedback.play(context,AksaraSound.DASHBOARD);open("dashboard")})
                    Spacer(Modifier.weight(1f))
                    WorkspaceHeaderIcon("settings","Settings",{AksaraFeedback.play(context,AksaraSound.DIALOG_OPEN);open("settings")})
                }
                WorkspaceIslandSlot(false,state,onStop)
                // Messages pass behind the header up to the top of the screen and behind the composer down to its end.
                val chatRoom=remember{EdgeRoom()}
                val listRoom=remember{EdgeRoom()}
                val outer=rememberScrollEdge(chatRoom,above=margins.top,below=margins.bottom)
                val listEdge=with(imeDensity){outer.copy(bottom=outer.bottom+listRoom.below.toDp())}
                val chatBeyond=remember(list){list.beyond()}
                Box(Modifier.weight(1f).widthIn(max=WorkspaceContentMaxWidth).padding(top=viewportHeight*.011f)
                    .edgeRoom(chatRoom).testTagCompat("conversation").reachOut(outer.top,outer.bottom)) {
                    AksaraGlassSurface(Modifier.fillMaxSize(),radius=24.dp,blur=0.dp,role=LiquidGlassRole.Content,border=Color.Transparent,surfaceTint=Color.Transparent) {
                        Column(Modifier.fillMaxSize().padding(1.dp).padding(top=outer.top,bottom=outer.bottom)) {
                            Box(Modifier.weight(1f).fillMaxWidth().edgeRoom(listRoom)) {
                            LazyColumn(Modifier.reachOut(listEdge.top,listEdge.bottom).fillMaxSize().aksaraModalForeground(thinkingFocusCovers).scrollEdge(listEdge,chatBeyond).testTagCompat("messages"),state=list,contentPadding=PaddingValues(start=if(state.messages.isEmpty())17.dp else 12.dp,end=if(state.messages.isEmpty())17.dp else 12.dp,top=listEdge.top+if(state.messages.isEmpty())14.dp else 13.dp+ChatIslandRoom,bottom=listEdge.bottom+13.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                                // Keep the historical leading slot so saved scroll and jump indexes remain valid.
                                item(key="welcome-slot") {
                                    Spacer(Modifier.height(0.dp))
                                }
                                items(state.messages,key={it.id},contentType={it.role}) { settled ->
                                    val chunks=if(state.busy&&settled.incomplete&&settled.role=="assistant"&&LocalFluidityEnabled.current&&ReplyListener.messageId!=settled.id)
                                        growingReplyChunks(settled.id)?.takeIf{it.metadata.model!="local-philosophy-quote"&&it.metadata.provider!="aksara_local"&&it.metadata.studioImageId==null}
                                        else null
                                    val markdownCursor=remember(settled.id){StreamingMarkdownBlocks()}
                                    val streamingPieces=chunks?.let{remember(it){markdownCursor.pieces(it)}}
                                    // The bubble's existing metadata is enough for the incremental
                                    // formatted path. Full text is requested only for the fallback
                                    // renderer or an explicit copy/selection/export operation.
                                    val message=if(streamingPieces!=null)checkNotNull(chunks).metadata else if(settled.incomplete)growingReply(settled.id)?:settled else settled
                                    val animateMessage=remember(message.id){state.loaded && message.id !in seenMotionMessages && state.messages.takeLast(2).any{it.id==message.id}}
                                    SideEffect { seenMotionMessages.add(message.id) }
                                    Box(Modifier.fillMaxWidth().testTagCompat("chat-message-${message.id}").then(if(foundShown?.id==message.id)Modifier.foundLight{foundLight.value} else Modifier).then(when {
                                        !animateMessage -> Modifier
                                        message.model=="local-philosophy-quote" && !message.incomplete -> Modifier.reflectionReveal(message.id)
                                        else -> Modifier.aksaraMotionEntrance(message.id,enabled=animateMessage)
                                    })) {
                                    if(!(message.role=="assistant"&&message.incomplete&&streamingPieces==null&&message.text.isBlank()&&(!state.busy||message.id!=state.messages.lastOrNull()?.id))) SpokenMessage(message.id,{followVoice&&!(state.busy&&autoFollow)},listEdge.top+24.dp+ChatIslandRoom,{followVoice=true}) { AksaraChatBubble(message,fixedTimestamp=fixedTimestamp,streamingPieces=streamingPieces,sentAttachments=sentAttachmentPreviews?.takeIf{it.first==message.id}?.second.orEmpty(),onAttachArtifact=if(!state.busy)onAttachWorkspace else null,onContinueTask=if(!state.busy)onContinueTask else null,
                                        listening=ReplyListener.messageId==message.id,
                                        onMenu={actions->messageActions=actions;messageActionId=message.id;open("message-actions")},
                                        onSelectText={selectionMessageId=message.id;open("message-select-text")},
                                        onListen=if(message.role=="assistant" && !message.incomplete) ({if(speech.owner==null&&!voiceHolding){if(ReplyListener.messageId==message.id)ReplyListener.stop() else ReplyListener.start(context,message.id,UnifiedContextEngine.visibleAssistantText(message.text),state.messages.getOrNull(state.messages.indexOf(message)-1)?.text.orEmpty())}}) else null,
                                        onCopy={
                                            val full=if(message.incomplete)growingReply(message.id)?:chunks?.lastOrNull()?:message else message
                                            my.aksara.nativeapp.core.linux.CortexClipboardHistory.copy(
                                                context,"Aksara",if(full.role=="assistant")UnifiedContextEngine.visibleAssistantText(full.text,streaming=full.incomplete) else full.text,persist=false
                                            )
                                        },
                                        onReuse={draft=it.substringBefore("\n\n[Lampiran: ");editingId=null;autoFollow=true},
                                        onEdit=if(message.role=="user" && !message.incomplete &&
                                            !message.text.contains("[Lampiran: ") && !state.busy) ({
                                            editingId=message.id;draft=message.text;autoFollow=true
                                        }) else null,
                                        onDelete=if(!state.busy&&!message.incomplete) ({
                                            jumpScope.launch {
                                                if(onDeleteMessage(message.id)) {
                                                    if(editingId==message.id){editingId=null;draft=""}
                                                }
                                            }
                                        }) else null,
                                        onDetails=if(!message.incomplete||streamingPieces!=null||message.text.isNotBlank()) ({
                                            selectedResponseId=message.id
                                            open("response-details")
                                        }) else null,
                                        onRetry=if(message.role=="assistant" && message.id==state.messages.lastOrNull()?.id && !state.busy)
                                            ({if(onRegenerate(message.id)){editingId=null;draft="";autoFollow=true};Unit}) else null) }
                                    }
                                    // Feedback storage remains available; no permanent rating buttons.
                                }
                            }
                            if(state.messages.isEmpty()&&screenActive&&overlay?.startsWith("voice")!=true)SongOnEmptyChat()
                            }
                            if(ReplyListener.messageId!=null){ReplyReader();ReplyListenBar{followVoice=true}}
                            else if(state.messages.isNotEmpty()&&screenActive&&overlay?.startsWith("voice")!=true)SongInChat()
                            if(foundShown!=null)ChatFoundBar(foundShown,onMove={found=foundShown.copy(at=it)},onClose={found=null})
                            if(state.messages.isNotEmpty() && !autoFollow && list.canScrollForward) JumpToLatest(
                                Modifier.align(Alignment.CenterHorizontally).padding(vertical=4.dp).testTagCompat("chat-jump-latest")) {
                                autoFollow=true
                                jumpScope.launch {
                                    val last=(list.layoutInfo.totalItemsCount-1).coerceAtLeast(0)
                                    list.scrollToItem(last)
                                }
                            }

                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                if(attachmentPreviews.isNotEmpty()) Row(Modifier.widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=10.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    attachmentPreviews.forEachIndexed{index,attachment->
                        key(index,attachment.name){ComposerAttachmentPreview(attachment){onRemoveAttachmentAt(index)}}
                    }
                } else if(attachmentName!=null) Row(Modifier.widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().padding(horizontal=10.dp,vertical=2.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    AksaraIcon("attach",Modifier.size(14.dp),AksaraUnifiedGlass.primary)
                    AksaraText(attachmentName,Modifier.weight(1f).padding(start=5.dp),size=10.5f)
                    val removeDescription=uiLabel("Remove attachment","Buang lampiran")
                    Box(Modifier.size(36.dp).aksaraBouncyClick(onClick=onClearAttachment).semantics{contentDescription=removeDescription},contentAlignment=Alignment.Center){
                        AksaraIcon("trash",Modifier.size(18.dp),AksaraSemanticColour.error)
                    }
                }
                if(attachmentSharingDisclosure&&attachmentPreviews.isNotEmpty()) AksaraText(uiLabel("Sending shares selected attachments and this question with eligible cloud models. Chat history and memory require separate Adaptive approval.","Lampiran dan soalan ini dikongsi dengan model cloud yang layak apabila dihantar. Sejarah chat dan memori memerlukan kelulusan Adaptive berasingan."),Modifier.fillMaxWidth().padding(horizontal=10.dp),size=11f,color=AksaraUnifiedGlass.secondary)
                val hasAttachments = !attachmentName.isNullOrBlank()
                if(editingId!=null) Row(Modifier.widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().padding(horizontal=9.dp,vertical=4.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    AksaraText(uiLabel("Edit message · save as a new branch","Edit mesej · simpan sebagai cabang baharu"),
                        Modifier.weight(1f),size=10.5f,color=AksaraColors.foregroundInk)
                    AksaraButton(uiLabel("Cancel","Batal"),{editingId=null;draft=""},height=29.dp,size=10f)
                }
                val canSubmit = state.loaded && !state.busy && !attachmentLoading &&
                    (draft.isNotBlank() || hasAttachments) && (editingId==null || !hasAttachments) && !ComposerDraft.overLimit(draft)
                if(ComposerDraft.overLimit(draft)) AksaraText(uiLabel("Message is ${draft.length}/${ComposerDraft.MAX_CHARS} characters. Shorten it to send.",
                    "Mesej ${draft.length}/${ComposerDraft.MAX_CHARS} aksara. Pendekkan untuk menghantar."),
                    Modifier.fillMaxWidth().padding(horizontal=9.dp,vertical=4.dp),size=10.5f,color=AksaraSemanticColour.error)
                val attachmentsDescription=uiLabel("Attachments","Lampiran")
                val composerDescription=uiLabel("Write a message to Aksara","Tulis mesej untuk Aksara")
                val composerStyle=AksaraTypography.style(16f,24f,color=uiTextColor(if(fluidity)AksaraUnifiedGlass.primary else AksaraColors.text))
                    .copy(fontFamily=if(fluidity) FluidityTypography.body else AksaraTypography.body)
                AksaraGlassSurface(
                    Modifier.widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().heightIn(min=48.dp,max=164.dp).testTagCompat("composer-form").onGloballyPositioned{composerBounds=it.boundsInRoot()},
                    radius=composerRadius,blur=1.dp,role=LiquidGlassRole.Floating,border=Color.Transparent) {
                    if(voiceFoundation!=null) VoiceComposerFoundation(voiceFoundation!!,onCancel={cancelSpeech()},speech=speech,finalText=finalizedDictation,onDone={if(speech.owner=="dictation"){confirmDictationOnResult=true;speech.finish()} else if(finalizedDictation.isNotBlank()){appendSpeech(finalizedDictation);finalizedDictation="";voiceFoundation=null}else requestDictation()}) else AdaptiveComposerLayout(
                        draft=draft,style=composerStyle,animate=fluidity && aksaraMotionAllowed(),forceExpanded=composerExpanded,
                        attachment={
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            Box(Modifier.size(40.dp),contentAlignment=Alignment.Center) {
                                Box(Modifier.fillMaxSize().clip(CircleShape)
                                    .aksaraBouncyClick { if(overlay=="attachments") overlay=null else open("attachments") }
                                    .semantics {contentDescription=attachmentsDescription},contentAlignment=Alignment.Center) {
                                    AksaraIcon("attachment-plus",Modifier.size(21.dp),AksaraUnifiedGlass.primary)
                                }
                            }
                            if(composerExpanded) Box{
                                ComposerThinkingLabel(state.mode,ThinkingActivity.awaitingFirstReply(state)){
                                    if(composerThinkingOpen||composerThinkingPending){composerThinkingPending=false;dismissComposerThinking()}
                                    else {focus.clearFocus();keyboard?.hide();composerThinkingPending=true}
                                }
                            }
                            }
                        },
                        editor={
                            BasicTextField(draft,{draft=it},Modifier.focusRequester(composerFocusRequester).fillMaxWidth().padding(horizontal=3.dp,vertical=2.dp)
                                .onFocusChanged{composerFocused=it.isFocused;if(it.isFocused){autoFollow=true;composerThinkingPending=false;composerThinkingOpen=false;composerThinkingClosing=false}}
                                .semantics {contentDescription=composerDescription}
                                .testTagCompat("input"),
                                textStyle=composerStyle,singleLine=false,minLines=1,maxLines=Int.MAX_VALUE,
                                cursorBrush=SolidColor(uiAccent()),decorationBox={inner -> Box(Modifier.fillMaxWidth(),contentAlignment=if(composerExpanded)Alignment.CenterStart else Alignment.Center) {
                                    Box(Modifier.fillMaxWidth().alpha(if(voiceHolding)0f else 1f),contentAlignment=if(composerExpanded)Alignment.CenterStart else Alignment.Center) {
                                        if(draft.isEmpty()) AksaraComposerPlaceholder(
                                            uiLabel("Ask Aksara Anything...","Tanya Aksara Apa Sahaja..."),fontSize=11f)
                                        inner()
                                    }
                                    if(voiceHolding) AksaraText(if(voiceCancelling)uiLabel("Cancel","Batal") else speech.partial.ifBlank{speech.error?.let{uiStatusLabel(it)}?:uiLabel("Slide to cancel","Leret untuk batal")},size=11f,color=AksaraUnifiedGlass.secondary)
                                }})
                        },
                        actions={
                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                                Box {
                                    ComposerVoiceButton(voiceIndicator,motionVisible=overlay==null,onHoldState={holding,cancelling->
                                        voiceHolding=holding;voiceCancelling=cancelling
                                        // The dialog ends the press, so the user holds again after allowing it.
                                        if(holding&&!cancelling&&!microphone.granted)microphone.request(true){}
                                        else if(holding&&!cancelling&&!holdRequested&&speech.owner==null){
                                            holdRequested=true;holdReleased=false;heldResult=null
                                            stopListening()
                                            speech.start("hold"){text->if(holdReleased){commitHeld(text);heldResult=null;holdRequested=false;holdReleased=false}else heldResult=text}
                                        }
                                        if(cancelling){speech.cancel();heldResult=null}
                                        if(!holding&&!holdReleased){speech.cancel();heldResult=null;holdRequested=false}
                                    },onHoldFinished={send->
                                        if(send&&holdRequested){
                                            holdReleased=true
                                            val text=heldResult
                                            if(text!=null){commitHeld(text);heldResult=null;holdRequested=false;holdReleased=false}
                                            else if(speech.owner=="hold")speech.finish()
                                            else{speech.error?.let{NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.AUDIO_UNAVAILABLE)};holdRequested=false;holdReleased=false}
                                        }else{speech.cancel();heldResult=null;holdRequested=false;holdReleased=false}
                                    }){open("voice-menu")}
                                    
                                }
                                if(draft.isNotBlank()||hasAttachments) ReactiveSendButton(enabled=canSubmit,controlSize=40.dp) {
                                    val text=AttachmentSendPolicy.submissionText(draft,hasAttachments)
                                    val accepted=editingId?.let {onEditAndSend(it,text)} ?: submit(text)
                                    if(accepted) {AksaraHaptics.play(sendHapticView,AksaraHapticEvent.CONFIRM);draft="";editingId=null;autoFollow=true;composerThinkingOpen=false}
                                    else AksaraHaptics.play(sendHapticView,AksaraHapticEvent.REJECT)
                                }
                            }
                        }
                    )
                }
            if(!imeOpen) Spacer(Modifier.height(8.dp))
            if(!imeOpen) WorkspaceBottomNavigation(WorkspaceDestination.CHAT)
            }
            }
            val thinkingFocused=AksaraModalFocusLayer(scene,{thinkingFocus.value},Modifier.fillMaxSize(),takesTouch=composerThinkingOpen)
            if(composerThinkingOpen) CompositionLocalProvider(LocalBackdrop provides scene,LocalFocusedGlassBackdrop provides thinkingFocused){
                // The composer thinking sheet is a sibling of the IME-aware chat column.
                // Resize its own available viewport; the wallpaper and focus layer stay full-screen.
                Box(Modifier.fillMaxSize()){
                    Box(Modifier.fillMaxSize().clickable(indication=null,interactionSource=remember{androidx.compose.foundation.interaction.MutableInteractionSource()}){dismissComposerThinking()})
                    BoxWithConstraints(Modifier.fillMaxSize().imePadding()){
                    Column(Modifier.align(Alignment.BottomCenter).widthIn(max=WorkspaceContentMaxWidth).fillMaxWidth().heightIn(max=(maxHeight-margins.top-margins.bottom).coerceAtLeast(0.dp)).padding(horizontal=margins.horizontal).padding(bottom=margins.bottom),verticalArrangement=Arrangement.Bottom){
                        ComposerThinkingPopover(state,onDismiss={dismissComposerThinking()},onMode=onMode,modifier=Modifier.fillMaxWidth(),closing=composerThinkingClosing)
                    }
                    }
                }
            }
            val pageFocused=AksaraModalFocusLayer(scene,{pages.focus.value},Modifier.fillMaxSize(),takesTouch=overlay!=null)
            val workspaceFocus=LocalWorkspaceVisibleFocus.current
            SideEffect { if(screenActive) workspaceFocus?.value=pageFocused ?: thinkingFocused }
            DisposableEffect(workspaceFocus) { onDispose { workspaceFocus?.value=null } }
            fun closeOverlay(){overlay=null}
            // The page in front, and whichever is still on its way out.
            pages.pages.sortedBy{if(it.live)1 else if(it.above)2 else 0}.forEach{page->key(page.family){
            val overlay=page.kind
            fun reopen(){pages.live.let{if(it==null)open(page.kind)}}
            @Composable fun Content()=CompositionLocalProvider(LocalBackdrop provides scene,LocalFocusedGlassBackdrop provides pageFocused,LocalFluidityBackProgress provides (if(fluidity)backProgress else null),LocalAksaraMotionLocked provides false,LocalAksaraPrecisionProtected provides (overlay in setOf("library","novel","quote-library"))) {
                Box(Modifier.fillMaxSize().then(
                    if(overlayNeedsImeSpace(overlay)) Modifier.imePadding() else Modifier
                )) {
                if(overlay=="dashboard") my.aksara.nativeapp.feature.dashboard.DashboardPanel(state,dashboardScroll,active=screenActive&&page.live,onClose={dismissOverlay()},onNavigate={open(it)},
                    onNewChat={startNewChat()},onRestoreSession={id->cancelSpeech();stopListening();onRestoreSession(id)},
                    onPin=onPinSession,onRename=onRenameSession,onExportSession=onExportSession,onDeleteSession=onDeleteSession,
                    onSearchMeaning=onSearchMeaning,onFound={hit,query->
                        autoFollow=false
                        found=ChatFound(hit.messages.map{it.id}.ifEmpty{listOfNotNull(hit.target?.id)},hit.messages.lastIndex.coerceAtLeast(0),query).takeIf{it.ids.isNotEmpty()}
                        if(state.messages.none{it.id==found?.id}){cancelSpeech();stopListening();onRestoreSession(hit.session.startId)}
                    })
                else if(overlay=="attachments") AttachmentsPopover(onDismiss={closeOverlay()},composer={composerBounds},onPick=onPickAttachment,onCamera=onCamera,onSmartClipboard={open("smart-clipboard")},onSharedWorkspace={open("explorer")})
                else if(overlay=="web-search-info") WebSearchInfoDialog(onBack={dismissOverlay()})
                else if(overlay=="smart-clipboard") {
                    var items by remember { mutableStateOf(my.aksara.nativeapp.core.linux.CortexClipboardHistory.read(context)) }
                    AksaraGlassModal(onClose={dismissOverlay()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,refinedWallpaperOptics=true){
                        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraDialogHeader("Smart Clipboard",onBack={dismissOverlay()})
                            Column(Modifier.fillMaxWidth().heightIn(max=360.dp).verticalScroll(rememberScrollState())){
                                SmartClipboardContent(items,uiLabel("Main Chat","Chat utama"),onPaste={item->
                                    draft=listOf(draft,item).filter{it.isNotBlank()}.joinToString("\n\n")
                                    closeOverlay()
                                },onClear={
                                    my.aksara.nativeapp.core.linux.CortexClipboardHistory.clear(context)
                                    items=emptyList()
                                })
                            }
                        }
                    }
                }
                else if(overlay=="voice-menu") VoicePopover(onDismiss={closeOverlay()},composer={composerBounds},onSelect={kind->
                    when(kind){
                        "voice"->open("voice-permission")
                        "microphone"->{closeOverlay();requestDictation()}
                        "listen"->{closeOverlay();ReplyListener.listenTo(!listeningMode,state.messages.lastOrNull()?.id)}
                        "notes","translation"->open("voice-foundation-"+kind)
                    }
                })
                else if(overlay=="connectors") AksaraConnectorsDialog(onClose={dismissOverlay()})
                else if(overlay=="library") my.aksara.nativeapp.feature.library.PoetryLibrary(onClose={dismissOverlay()},initialPoemId=literarySearchId)
                else if(overlay=="gutenberg") GutenbergLibrary(onClose={dismissOverlay()})
                else if(overlay=="weather") my.aksara.nativeapp.feature.weather.WeatherExperience(onClose={dismissOverlay()})
                else if(overlay=="crypto") my.aksara.nativeapp.feature.crypto.CryptoExperience(onClose={dismissOverlay()})
                else if(overlay=="puzzles") my.aksara.nativeapp.feature.puzzles.OrdinaryPuzzles(onClose={dismissOverlay()})
                else if(overlay=="writing") my.aksara.nativeapp.feature.writing.WritingStudio(onClose={dismissOverlay()})
                else if(overlay=="quote-library") QuoteFilsafatLibrary(onClose={dismissOverlay()},enabled=state.loaded&&!state.busy,onSelect={question->
                    if(onQuote(question)){closeOverlay();autoFollow=true}
                })
                else if(overlay=="message-select-text") {
                    val selected=state.messages.firstOrNull{it.id==selectionMessageId}?.let{if(it.incomplete)growingReply(it.id)?:it else it}
                    if(selected==null)LaunchedEffect(selectionMessageId){dismissOverlay()}
                    else AksaraGlassModal(onClose={dismissOverlay()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified){
                        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraDialogHeader(uiLabel("Select text","Pilih teks"),onBack={dismissOverlay()})
                            Column(Modifier.heightIn(max=320.dp).fillMaxWidth().verticalScroll(rememberScrollState())){
                                CompositionLocalProvider(LocalTextSelectionColors provides TextSelectionColors(AksaraSemanticColour.primary,AksaraSemanticColour.primary.copy(alpha=.28f))){
                                    val selectedText=if(selected.role=="assistant")UnifiedContextEngine.visibleAssistantText(selected.text,streaming=selected.incomplete) else selected.text
                                    if(!markdownPresentationNeeded(selectedText))SelectionContainer{AksaraText(selectedText,Modifier.fillMaxWidth(),size=15f,line=23.85f)}
                                    else NativeMarkdown(selectedText,Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                }
                else if(overlay=="message-actions") MessageContextDialog(messageActions,onClose={dismissOverlay()},onSelect={action->
                    val valid=state.messages.any{it.id==messageActionId}
                    closeOverlay();messageActions=emptyList();messageActionId=null
                    if(valid)action.run()
                })
                else if(overlay in setOf("voice-foundation-notes","voice-foundation-translation")) VoiceDetailFoundation(overlay=="voice-foundation-notes",onClose={dismissOverlay()},speech=speech,listen=listen,onUseTranscript={text->appendSpeech(text);dismissOverlay()})
                else if(overlay in setOf("tutorial-draft","undo-draft")) AksaraGlassModal(onClose={pendingTutorialDraft=null;closeOverlay()},preferredHeight=Dp.Unspecified){
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        val undo=overlay=="undo-draft"
                        AksaraText(if(undo)uiLabel("Replace draft?","Gantikan draf?")else uiLabel("Replace chat draft?","Gantikan draf chat?"),size=16f,weight=700,color=AksaraColors.foregroundInk)
                        AksaraText(if(undo)uiLabel("Replace your current draft with the recalled message?","Gantikan draf semasa dengan mesej yang ditarik balik?")else uiLabel("The current draft has not been sent. The tutorial command only fills the composer; it does not execute automatically.","Draf semasa belum dihantar. Arahan tutorial hanya akan mengisi chatbox, bukan terus dijalankan."),size=12f,line=18f)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraButton(uiLabel("Cancel","Batal"),{pendingTutorialDraft=null;closeOverlay()},Modifier.weight(1f),height=38.dp)
                            AksaraButton(uiLabel("Replace","Gantikan"),{pendingTutorialDraft?.let{draft=it;editingId=null};pendingTutorialDraft=null;closeOverlay()},Modifier.weight(1f),height=38.dp)
                        }
                    }
                }else AksaraOverlay(overlay, state, onClose={dismissOverlay()}, onNavigate={open(it)},onRefresh=onRefresh,onMode=onMode,onMemory=onMemory,onClearMemory=onClearMemory,onAsk={question->closeOverlay();submit(question);Unit},
                    onExportSessions=onExportSessions,onImportSessions=onImportSessions,
                    onExportSession=onExportSession,onDeleteSession=onDeleteSession,
                    composerDraft=draft,onSaveDraft=onSaveDraft,onRemoveDraft=onRemoveDraft,
                    onUseDraft={pending->draft=pending;editingId=null;closeOverlay();autoFollow=true},
                    onEraseLocal={onEraseLocal().also{if(it){draft="";editingId=null}}},
                    selectedAnswer=state.messages.firstOrNull { it.id==selectedResponseId }?.let{if(it.incomplete)growingReply(it.id)?:it else it},
                    onAttachWorkspace={uri->closeOverlay();onAttachWorkspace(uri)})
                }
            }
            if(page.flows)FluidPageFrame(pages,page,still=overlay=="dashboard",onReopen={reopen()}){Content()} else Content()
            }}
        }
    }
}
private fun Modifier.testTagCompat(tag:String) = semantics { testTag=tag }
@OptIn(ExperimentalLayoutApi::class)
@Composable fun AksaraChatBubble(message:Message,fixedTimestamp:Long?=null,initial:Boolean=false,
    onCopy:(()->Unit)?=null,onReuse:((String)->Unit)?=null,
    onEdit:(()->Unit)?=null,onBranch:(()->Unit)?=null,
    onDetails:(()->Unit)?=null,onRetry:(()->Unit)?=null,onListen:(()->Unit)?=null,listening:Boolean=false,
    onMenu:((List<MessageContextAction>)->Unit)?=null,onDelete:(()->Unit)?=null,onSelectText:(()->Unit)?=null,onAttachArtifact:((Uri)->Unit)?=null,onContinueTask:((String)->Boolean)?=null,sentAttachments:List<Attachment> = emptyList(),streamingPieces:List<String>?=null) {
    val ai=message.role!="user"
    val attachmentSuffix=if(!ai&&message.text.endsWith("]"))message.text.substringAfterLast("\n\n[Lampiran: ","").removeSuffix("]").takeIf{it.isNotBlank()} else null
    val visibleMessage=if(attachmentSuffix!=null)message.text.substringBeforeLast("\n\n[Lampiran: ") else message.text
    val displayText=if(message.model=="local-philosophy-quote")compactPhilosophyAttribution(visibleMessage) else if(ai)UnifiedContextEngine.visibleAssistantText(visibleMessage,streaming=message.incomplete) else visibleMessage
    val formatted=remember(displayText,streamingPieces!=null){streamingPieces!=null||markdownPresentationNeeded(displayText)}
    val hasDisplayText=streamingPieces!=null||displayText.isNotBlank()
    // An answer watched in pieces remains in that layout at terminal materialization.
    // This latch has no effect on subsequent messages or ordinary history renders.
    var watchedPieces by remember(message.id){mutableStateOf(false)}
    SideEffect{if(streamingPieces!=null)watchedPieces=true}
    val showActions=!initial && !message.id.startsWith("welcome") && (!message.incomplete||hasDisplayText)
    val actions=if(showActions) buildList {
        if(ai&&onListen!=null)add(MessageContextAction(if(listening)"Stop" else "Listen",if(listening)"stop" else "speaker",onListen))
        if(onCopy!=null)add(MessageContextAction("Copy","copy",onCopy))
        if(onSelectText!=null&&hasDisplayText)add(MessageContextAction("Select text","file-text",onSelectText))
        if(!ai&&onEdit!=null)add(MessageContextAction("Edit","pencil",onEdit))
        if(!ai&&onReuse!=null)add(MessageContextAction("Reuse","repeat"){onReuse(message.text)})
        if(ai&&onRetry!=null)add(MessageContextAction(if(message.incomplete)"Retry" else "Regenerate",if(message.incomplete)"retry" else "refresh",onRetry))
        if(onDetails!=null)add(MessageContextAction("Details","inspector",onDetails))
        if(onDelete!=null)add(MessageContextAction("Delete","trash",onDelete))
    } else emptyList()
    val messageLongPress:(()->Unit)?=if(onMenu!=null&&actions.isNotEmpty())({onMenu(actions)}) else null
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val contentWidth=maxWidth
        val style=AksaraTypography.style(15f,23.85f).copy(letterSpacing=(-.12).sp,
            fontFamily=if(LocalFluidityEnabled.current) FluidityTypography.body else AksaraTypography.body)
        // Generated assets stay attached when the proposing provider composes the reply around them: the image id is
        // only ever set on-device (never parsed from a network reply) and artifacts are looked up locally by message id.
        val studio=ai && message.toolsUsed.contains("studio.generate") && message.studioImageId!=null
        val video=ai && !message.incomplete && message.researchStatus=="native_observation" && message.toolsUsed.any{it in setOf("autonomous.video","autonomous.artifact")}
        val accountName=LocalAksaraAccount.current?.name?:"Developer"
        // A reply has no edge of its own, so it needs only a little room for its shadow.
        val identityPadding=if(ai)4.dp else 13.dp
        val identityAvatar=13.dp
        val identityGap=6.dp
        val identityMinimum=if(ai)0.dp else singleLineIdentityWidth(
            accountName,contentWidth,aksaraResolvedTextStyle(11f,15f,550,AksaraUnifiedGlass.primary),
            horizontalPadding=identityPadding,avatar=identityAvatar,gap=identityGap,minimum=112.dp)
        val bubbleWidth=adaptiveMessageWidth(displayText,contentWidth,if(ai)8.dp else 30.dp,style,
            wide=streamingPieces!=null||studio||video||attachmentSuffix!=null,minimum=identityMinimum)
        Box(Modifier.fillMaxWidth(),contentAlignment=if(ai)Alignment.CenterStart else Alignment.CenterEnd) {
            MessageSurface(ai,
                Modifier.width(bubbleWidth).testTagCompat("bubble")
                    .then(if(messageLongPress!=null)Modifier.aksaraMotionCombinedClick(onLongClickLabel="Message actions",onLongClick=messageLongPress,onClick={}) else Modifier)
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal=identityPadding,vertical=11.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    if(!ai) {
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(identityGap)) {
                            LocalAccountAvatar(Modifier.size(identityAvatar))
                            // Give the name the measured remaining width rather than a wrap-content text node.
                            AksaraText(accountName,Modifier.weight(1f).testTagCompat("chat-profile-name"),size=11f,line=15f,weight=550,color=AksaraUnifiedGlass.primary,maxLines=1,softWrap=false,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                    val quoteFooter=displayText.substringAfterLast("\n\n","").takeIf{message.model=="local-philosophy-quote"&&it.contains(" • [Source](")&&it.endsWith(")")}
                    val loveCredit=if(message.model=="local-philosophy-quote")loveAttribution(displayText) else null
                    if(streamingPieces!=null){
                        StreamingMarkdownPieces(streamingPieces,Modifier.fillMaxWidth(),onMessageLongPress=messageLongPress)
                    } else if(loveCredit!=null){
                        AksaraText(displayText.substringBeforeLast("\n\n"),Modifier.fillMaxWidth(),size=15f,line=23.85f,tracking=-.12f)
                        AksaraText(loveCredit,Modifier.fillMaxWidth(),size=12f,line=18f,color=AksaraUnifiedGlass.secondary,
                            textAlign=androidx.compose.ui.text.style.TextAlign.Right)
                    } else if(quoteFooter!=null){
                        AksaraText(displayText.substringBeforeLast("\n\n"),Modifier.fillMaxWidth(),size=15f,line=23.85f,tracking=-.12f)
                        NativeMarkdown(quoteFooter,Modifier.fillMaxWidth(),alignEnd=true,onMessageLongPress=messageLongPress)
                    } else if(displayText.isEmpty() && message.incomplete && !studio && !video) {
                        AksaraText("•••",Modifier.fillMaxWidth(),size=15f,line=23f,color=AksaraUnifiedGlass.primary)
                    } else if(!studio && !video && (message.id.startsWith("welcome")||message.provider=="aksara_local" && message.text.startsWith("Puisi Gaya Bebas\n") ||!formatted)) {
                        val spoken=LocalSpokenOnScreen.current
                        if(spoken!=null)SpokenPlainText(displayText,spoken,Modifier.fillMaxWidth())
                        else AksaraText(displayText,Modifier.fillMaxWidth(),size=15f,line=23.85f,tracking=-.12f)
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            if(message.text.isNotEmpty()) NativeMarkdown(displayText,Modifier.fillMaxWidth(),growing=message.incomplete,onMessageLongPress=messageLongPress,preferPieces=watchedPieces)
                            if(studio) my.aksara.nativeapp.feature.studio.StudioChatImage(message.studioImageId!!)
                            if(video) AutonomousVideoCard(message.id,onAttachArtifact)
                        }
                    }
                    if(ai&&onContinueTask!=null&&!message.incomplete&&message.model in AutonomousTaskMessage.models)
                        AutonomousContinueButton(message.id){onContinueTask(message.id)}
                    if(attachmentSuffix!=null&&sentAttachments.isNotEmpty()){
                        sentAttachments.forEachIndexed{index,attachment->key(index,attachment.name){SentAttachmentCard(attachment)}}
                    }else if(attachmentSuffix!=null){
                        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                AksaraIcon("attachment-folder-open",Modifier.size(22.dp),AksaraUnifiedGlass.primary)
                                Column(Modifier.weight(1f)){
                                    AksaraText(uiLabel("Attachment","Lampiran"),size=10f,color=AksaraUnifiedGlass.secondary)
                                    AksaraText(attachmentSuffix,size=12f,line=17f)
                                }
                            }
                        }
                    }

                }
            }
        }
    }
}
/** Only what the user wrote has a bubble. A reply is a page on the wallpaper, laid out by the Markdown its provider chose. */
@Composable private fun MessageSurface(ai:Boolean,modifier:Modifier,content:@Composable ()->Unit) {
    if(ai)CompositionLocalProvider(LocalOpenText provides true){Box(modifier){content()}}
    else AksaraGlassSurface(modifier,radius=22.dp,role=LiquidGlassRole.Bubble,border=Color.Transparent,
        bubbleTint=AksaraUnifiedGlass.chatBubble){content()}
}
@Composable private fun NativeMarkdown(value:String,modifier:Modifier,alignEnd:Boolean=false,growing:Boolean=false,onMessageLongPress:(()->Unit)?=null,preferPieces:Boolean=false) {
    if(LocalFluidityEnabled.current||LocalSpokenOnScreen.current!=null||chatMathCandidate(value)||value.contains("```")||value.contains("~~~")){FluidityMarkdown(value,modifier,size=15f,line=23.85f,color=AksaraUnifiedGlass.primary,alignEnd=alignEnd,growing=growing,onMessageLongPress=onMessageLongPress,preferPieces=preferPieces);return}
    val context=LocalContext.current
    val renderer=remember {Markwon.builder(context).usePlugin(TablePlugin.create(context)).build()}
    val resolvedColor=uiTextColor(AksaraUnifiedGlass.primary)
    val textColor=resolvedColor.toArgb()
    val open=LocalOpenText.current
    AndroidView(modifier=Modifier.openEdge(open).then(modifier),factory={ ctx -> android.widget.TextView(ctx).apply {
        setTextColor(textColor);textSize=15f
        typeface=KeptTypefaces.cut(ctx,R.font.dm_sans,AksaraVisualPolicy.nativeBodyAxes);includeFontPadding=false
        paint.isLinearText=true;paint.isSubpixelText=true
        setLineHeight((23.85f*resources.displayMetrics.scaledDensity).toInt());letterSpacing=AksaraVisualPolicy.trackingSp(15f)/15f;setPadding(0,0,0,0)
        setLinkTextColor(textColor)
        configureMarkdownMessageGesture(this,onMessageLongPress)
    }},update={ view ->
        view.setTextColor(textColor)
        view.setLinkTextColor(textColor)
        val shadow=AksaraTypography.adaptiveShadow(resolvedColor,view.resources.displayMetrics.density,wallpaper=AksaraThemeState.isDefault,open=open)
        view.letterShadow(shadow,open)
        view.gravity=if(alignEnd)android.view.Gravity.END else android.view.Gravity.START
        if (view.tag != value) {
            renderer.setMarkdown(view,normalizeSafeInlineMarkdown(value))
            view.tag=value
        }
        configureMarkdownMessageGesture(view,onMessageLongPress)
    })
}

/** Preview already-admitted local bytes; no URI reopening or remote download. */
@Composable private fun ComposerAttachmentPreview(attachment:Attachment,onRemove:()->Unit){
    val media=attachment.media
    val data=media?.optString("data").orEmpty()
    val mime=attachment.previewMime.ifBlank{media?.optString("mimeType").orEmpty()}
    val image by produceState<ImageBitmap?>(null,data,mime){
        value=if(attachment.previewBitmap==null&&mime.startsWith("image/")) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){
            my.aksara.nativeapp.core.platform.AttachmentPreviewReader.imageThumbnail(attachment)?.asImageBitmap()
        }else null
    }
    val removeLabel=uiLabel("Remove attachment","Buang lampiran")
    val thumbnail=attachment.previewBitmap?.asImageBitmap()?:image
    val duration=attachment.durationMs?.let{ms->val seconds=ms/1000;String.format(java.util.Locale.ROOT,"%d:%02d",seconds/60,seconds%60)}
    val rows by produceState<Int?>(null,attachment.text,attachment.name){
        value=if(DocumentTable.named(attachment.name))kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default){DocumentTable.read(attachment.text,attachment.name.endsWith(".tsv",true))?.rows}else null
    }
    val table=rows?.let{count->uiLabel("$count rows, all counted","$count baris, semua dikira")+
        if(attachment.text.length>DocumentTextChunker.WHOLE_CHARS)uiLabel(". Only the first part is sent.",". Bahagian awal sahaja dihantar.") else ""}
    if(thumbnail!=null) Box(Modifier.size(width=96.dp,height=112.dp).clip(RoundedCornerShape(14.dp))){
        Image(thumbnail,contentDescription=attachment.name,modifier=Modifier.fillMaxSize(),contentScale=if(mime=="application/pdf")ContentScale.Fit else ContentScale.Crop)
        if(duration!=null)AksaraText(duration,Modifier.align(Alignment.BottomStart).background(Color.White.copy(alpha=.82f),RoundedCornerShape(8.dp)).padding(horizontal=6.dp,vertical=3.dp),size=11f,weight=600,color=Color(0xFF2B2520))
        Box(Modifier.align(Alignment.TopEnd).size(40.dp).background(Color.White.copy(alpha=.82f),CircleShape).aksaraBouncyClick(onClick=onRemove).semantics{contentDescription=removeLabel},contentAlignment=Alignment.Center){AksaraIcon("trash",Modifier.size(18.dp),AksaraSemanticColour.error)}
    } else AksaraGlassSurface(Modifier.widthIn(max=220.dp),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraIcon(when{mime.startsWith("audio/")->"audio";mime.startsWith("video/")->"video";mime.startsWith("image/")->"attachment-gallery";else->"attachment-folder-open"},Modifier.size(23.dp),AksaraUnifiedGlass.primary)
            Column(Modifier.widthIn(max=130.dp)){AksaraText(attachment.name,size=12f,maxLines=2);(duration?:table)?.let{AksaraText(it,size=10f,line=14f,color=AksaraUnifiedGlass.secondary)}}
            Box(Modifier.size(40.dp).aksaraBouncyClick(onClick=onRemove).semantics{contentDescription=removeLabel},contentAlignment=Alignment.Center){AksaraIcon("trash",Modifier.size(18.dp),AksaraSemanticColour.error)}
        }
    }
}

/** Show only a locally retained thumbnail. Historical rows without bytes keep a filename, not a fake open action. */
@Composable private fun SentAttachmentCard(attachment:Attachment){
    val bitmap=attachment.previewBitmap
    var open by remember(attachment.name,bitmap){mutableStateOf(false)}
    AksaraGlassSurface(Modifier.fillMaxWidth().then(if(bitmap!=null)Modifier.aksaraBouncyClick{open=true} else Modifier),radius=12.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Column(Modifier.fillMaxWidth().padding(8.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            if(bitmap!=null)Image(bitmap.asImageBitmap(),contentDescription=attachment.name,modifier=Modifier.fillMaxWidth().heightIn(max=180.dp),contentScale=ContentScale.Fit)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                AksaraIcon("attachment-folder-open",Modifier.size(20.dp),AksaraUnifiedGlass.primary)
                AksaraText(attachment.name,Modifier.weight(1f),size=12f,line=17f)
                if(bitmap!=null)AksaraText(uiLabel("Preview","Pratonton"),size=10f,color=AksaraUnifiedGlass.secondary)
            }
        }
    }
    if(open&&bitmap!=null)my.aksara.nativeapp.feature.studio.StudioViewer(bitmap,uiLabel("Attachment preview · ","Pratonton lampiran · ")+attachment.name){open=false}
}
