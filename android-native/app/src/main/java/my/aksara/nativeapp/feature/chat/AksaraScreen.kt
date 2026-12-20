package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.runCatchingCancellable
import my.aksara.nativeapp.BuildConfig

import android.content.Intent
import android.content.Context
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.chrisbanes.haze.*
import io.noties.markwon.Markwon
import io.noties.markwon.ext.tables.TablePlugin
import my.aksara.nativeapp.R
import my.aksara.nativeapp.NativeLaunch
import my.aksara.nativeapp.feature.today.TodayScreen
import my.aksara.nativeapp.core.linux.AksaraLinuxScreen
import my.aksara.nativeapp.feature.browser.AksaraBrowserActivity
import my.aksara.nativeapp.core.design.*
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
import java.time.format.DateTimeFormatter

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
    "search-hub","settings","studio","library","novel","knowledge","security","code","terminal","explorer","research","media","plugins","mcp-plugins","connectors","connection","thinking","quote-library","gutenberg"
)

const val WelcomeText = "Good to see you, curious mind."
@Composable internal fun AksaraApp(vm: ChatViewModel = viewModel(), nativeRequest:NativeLaunch?=null, onNativeConsumed:(String)->Unit={},workspaceModal:@Composable ()->Unit={}) {
    val context=LocalContext.current
    val appearance=remember(context.applicationContext){AksaraAppearanceController(context)}
    val account=remember(context.applicationContext){AksaraLocalAccount(context)}
    LaunchedEffect(account) { account.restorePicture() }
    val wallpaperPhoto=rememberAksaraWallpaperPhoto(appearance)
    CompositionLocalProvider(LocalAksaraAppearance provides appearance,LocalAksaraAccount provides account,LocalAksaraWallpaperPhoto provides wallpaperPhoto,
        androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(400)))) {
        AksaraAppContent(vm,nativeRequest,onNativeConsumed,workspaceModal)
    }
}
@Composable private fun AksaraAppContent(vm:ChatViewModel,nativeRequest:NativeLaunch?,onNativeConsumed:(String)->Unit,workspaceModal:@Composable ()->Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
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
    var attachments by remember { mutableStateOf<List<Attachment>>(emptyList()) }
    var sentAttachmentPreview by remember { mutableStateOf<Pair<String,List<Attachment>>?>(null) }
    val previewOwner=sentAttachmentPreview?.first
    val previewInSession=previewOwner!=null&&state.messages.any{it.id==previewOwner}
    LaunchedEffect(previewOwner,previewInSession){
        if(previewOwner!=null&&vm.state.value.messages.none{it.id==previewOwner})sentAttachmentPreview=null
    }
    var cameraVisionOpen by remember { mutableStateOf(false) }
    var cameraVisionMode by remember { mutableStateOf(CameraUltimateMode.PHOTO) }
    var cameraVisionPrompt by remember { mutableStateOf<String?>(null) }
    var attachmentError by remember { mutableStateOf<String?>(null) }
    var attachmentLoading by remember { mutableStateOf(false) }
    var uploadStatus by remember { mutableStateOf<String?>(null) }
    var uploadJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val uploader = remember(context) { LargeUploadClient() }
    var activePlugins by remember { mutableStateOf<List<ActiveOfficialSkill>>(emptyList()) }
    var pluginLoading by remember { mutableStateOf(false) }
    var pluginJob by remember { mutableStateOf<Job?>(null) }
    var dashboardRefreshing by remember { mutableStateOf(false) }
    val cancellations=NativeRuntimeBus.cancellations
    val autonomousId=mediaActivity?.takeIf{it.state in setOf("queued","running")}?.id
    DisposableEffect(cancellations,context,autonomousId){
        val owner=Any()
        if(autonomousId!=null)cancellations.register("Autonomous",owner){AutonomousMediaService.stop(context.applicationContext,autonomousId)}
        onDispose{cancellations.unregister("Autonomous",owner)}
    }
    DisposableEffect(cancellations,pluginJob){
        val job=pluginJob
        if(job!=null)cancellations.register("Skill Plugins",job){job.cancel()}
        onDispose{if(job!=null)cancellations.unregister("Skill Plugins",job)}
    }
    DisposableEffect(cancellations,uploadJob){
        val job=uploadJob
        if(job!=null)cancellations.register("Attachments",job){job.cancel()}
        onDispose{if(job!=null)cancellations.unregister("Attachments",job)}
    }
    val activityEnglish=uiLabel("en","ms")=="en"
    val saraActivityMode=AksaraThemeState.experience==AksaraExperience.SARA
    val liveActivity=remember(activityEnglish,saraActivityMode,state.busy,state.responsePhase,state.executionTools,state.saraTurn,state.operationStartedElapsedMs,pendingMcp!=null,runtimeSnapshot.latest,mediaActivity?.state,mediaActivity?.startedAtElapsedMs,dashboardRefreshing,attachmentLoading,uploadStatus,pluginLoading,state.providerRefreshing){activeWorkspaceOperations(state,runtimeSnapshot,mediaActivity,activityEnglish,approvalPending=pendingMcp!=null,saraExperience=saraActivityMode) + buildList {
        if(dashboardRefreshing)add(WorkspaceActivity("Dashboard","Refreshing Dashboard Data"))
        if(attachmentLoading)add(WorkspaceActivity("Attachments",uploadStatus ?: "Processing attachments",
            identity=if(saraActivityMode)UnifiedNotificationEngine.Identity.SARA else UnifiedNotificationEngine.Identity.AKSARA,
            saraStatusId=if(saraActivityMode)when(uploadStatus){
                "Processing PDF locally"->"sara.di.document.read"
                "Extracting document text"->"sara.di.document.extract"
                else->null
            }else null))
        if(pluginLoading)add(WorkspaceActivity("Skill Plugins","Loading skill"))
        if(state.providerRefreshing)add(WorkspaceActivity("Providers","Refreshing providers"))
    }}
    var pluginGeneration by remember { mutableIntStateOf(0) }
    fun clearPlugins() { pluginGeneration++;pluginJob?.cancel();pluginJob=null;activePlugins=emptyList(); pluginLoading=false }
    fun choosePlugin(skill:OfficialSkill) {
        if(pluginLoading || state.busy || activePlugins.any{it.skill.id==skill.id}) return
        val generation=pluginGeneration
        pluginLoading=true
        pluginJob=scope.launch(start=kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                val loaded=OfficialSkillLibrary.activate(context,skill)
                if(generation==pluginGeneration) {
                    val next=activePlugins+loaded
                    OfficialSkillLibrary.context(next) // Validate aggregate budget before changing selection.
                    activePlugins=next
                }
            } catch(e:CancellationException){throw e}
            catch(e:Exception){if(generation==pluginGeneration)attachmentError=e.message?:"Plugin tidak dapat dimuatkan."}
            finally {if(generation==pluginGeneration){pluginLoading=false;pluginJob=null}}
        }
        pluginJob?.start()
    }
    var exportSelectedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(SessionTransferCodec.MIME)) { uri ->
        if(uri!=null) scope.launch {
            try {
                val plain=vm.exportSessions(exportSelectedSessionId)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri,"wt")?.use {
                        it.write(plain.toByteArray(Charsets.UTF_8))
                    } ?: error("Fail eksport tidak boleh dibuka.")
                }
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.ARCHIVE_EXPORTED)
            } catch(e:Exception) { attachmentError="Eksport gagal: "+(e.message?:"cuba lagi") }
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
                                "Fail import melebihi 12 MB."
                            }
                            if(count>0)output.write(buffer,0,count)
                        }
                        output.toString("UTF-8")
                    } ?: error("Fail import tidak boleh dibuka.")
                }
                val count=vm.importSessions(data)
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.ARCHIVE_IMPORTED)
            } catch(e:Exception) { attachmentError="Import gagal: "+(e.message?:"format tidak sah") }
        }
    }
    var pendingRemoteSelection by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingCameraPrompt by remember { mutableStateOf<String?>(null) }
    var pendingCameraHandoff by remember { mutableStateOf(false) }
    fun releaseCameraCache(uris:List<Uri>) {
        uris.filter { uri ->
            uri.scheme=="content" && uri.authority=="${context.packageName}.autonomous.files" &&
                uri.pathSegments.size==2 && uri.pathSegments.first()=="camera_vision"
        }.distinct().forEach { uri -> runCatching { context.contentResolver.delete(uri,null,null) } }
    }
    fun cancelPendingAttachments() {
        if(pendingCameraHandoff) releaseCameraCache(pendingRemoteSelection)
        pendingRemoteSelection=emptyList()
        pendingCameraPrompt=null
        pendingCameraHandoff=false
    }
    fun beginAttachmentRead(uris:List<Uri>,cameraHandoff:Boolean=false,prompt:String?=null,remoteApproved:Boolean=false) {
        if(uris.isNotEmpty()&&!attachmentLoading) {
            attachmentLoading=true
            uploadJob=scope.launch {
                attachmentError=null
                val fresh=mutableListOf<Attachment>()
                var committed=false
                var parsingDocument=false
                val admittedSara=saraActivityMode
                try {
                    require(uris.size<=4 && attachments.size+uris.size<=4) {
                        "Maksimum 4 lampiran bagi satu mesej."
                    }
                    for(uri in uris){
                        val details=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){AttachmentReader.inspect(context,uri)}
                        val large=AttachmentReader.needsLargeUpload(details)
                        require(!large || remoteApproved) { "Fail memerlukan kelulusan upload." }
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
                        "Gabungan lampiran terlalu besar. Had payload backend mesti dipatuhi."
                    }
                    attachments=selected
                    committed=true
                    if(cameraHandoff) cameraVisionPrompt=prompt?.takeIf { it.isNotBlank() }
                    attachmentError=null
                }catch(_:CancellationException){
                    attachmentError="Muat naik dibatalkan."
                }catch(e:Exception){
                    attachmentError=e.message?:"Lampiran gagal dimuat naik."
                    if(admittedSara&&parsingDocument)vm.publishSaraDocumentFailure()
                }finally{
                    if(!committed) {
                        // Only discard receipts acquired in this failed batch; never prior selections.
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable){
                            kotlinx.coroutines.withTimeoutOrNull(5000){fresh.mapNotNull{it.receipt}.forEach{receipt->runCatchingCancellable{uploader.delete(receipt)}}}
                        }
                    }
                    if(cameraHandoff) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable+kotlinx.coroutines.Dispatchers.IO) {
                        releaseCameraCache(uris)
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
    // Dashboard is a transient modal. Persisting its open bit can restore an
    // invisible modal input shield after session/activity lifecycle changes.
    var todayOpen by remember { mutableStateOf(false) }
    val workspaceBackdrop=remember { HazeState() }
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
    fun openSaraChatLaunch(request:NativeLaunch) {
        chatLaunch=request
        navigation.chat()
    }
    var tutorialDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var undoDraft by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(nativeRequest?.id) {
        val request=nativeRequest?:return@LaunchedEffect
        when(request.target){
            "today"->{navigation.navigate(todayPage);onNativeConsumed(request.id)}
            "linux"->{navigation.navigate(linuxPage);onNativeConsumed(request.id)}
            else -> {
                navigation.navigate(chatPage)
                if(request.uris.isNotEmpty()){
                    if(!attachmentLoading && pendingRemoteSelection.isEmpty() && attachments.size+request.uris.size<=4) pendingRemoteSelection=request.uris
                    else attachmentError="Lampiran kongsi tidak dimuatkan; selesaikan pilihan semasa dahulu."
                }
                chatLaunch=request.copy(uris=emptyList())
                onNativeConsumed(request.id)
            }
        }
    }
    var overlayVisible by remember { mutableStateOf(false) }
    // Shared transient route: the root and VoiceScreen select one character in the same composition.
    // Restore only the connector route so ActivityResult can deliver a pending Google consent.
    // Other modal routes remain transient across Activity recreation.
    val workspaceChatOverlay=rememberSaveable(saver=androidx.compose.runtime.saveable.Saver<MutableState<String?>,String>(
        save={if(it.value=="connectors")"connectors" else ""},
        restore={mutableStateOf(it.takeIf{route->route=="connectors"})}
    )){mutableStateOf<String?>(null)}
    val saraCharacterOwner=remember { SaraCharacterOwner() }
    var todayDialogVisible by remember { mutableStateOf(false) }
    var linuxDialogVisible by remember { mutableStateOf(false) }
    val ambientLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // OAuth browser return follows the Activity, not the authentication dialog.
    DisposableEffect(ambientLifecycle){
        var left=false
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            when(event){
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE->left=true
                androidx.lifecycle.Lifecycle.Event.ON_RESUME->{if(left)ChatGptTrialOwner.browserReturned();left=false}
                else->Unit
            }
        }
        ambientLifecycle.addObserver(observer)
        onDispose{ambientLifecycle.removeObserver(observer)}
    }
    val ambientPresentation by vm.ambient.islandState.collectAsStateWithLifecycle()
    val ambientIsland=ambientPresentation?.takeIf{it.remaining(android.os.SystemClock.elapsedRealtime())>0L}?.text
    var islandHeight by remember{mutableIntStateOf(0)}
    var reserveIslandSpace by remember{mutableStateOf(true)}
    var saraShortcutsVisible by remember{mutableStateOf(false)}
    var saraOpenRequested by remember{mutableStateOf(false)}
    val saraHomeFocus by aksaraModalFocusProgress(saraShortcutsVisible)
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
    val ambientEligible by rememberUpdatedState(ambientEpoch>0L&&state.loaded&&!state.busy&&currentPage==chatPage&&!todayOpen&&!overlayVisible&&!islandOpen&&!cameraVisionOpen&&pendingMcp==null&&pendingRemoteSelection.isEmpty()&&!attachmentLoading&&!keyboardOpen&&liveActivity.isEmpty()&&!registeredFocusVisible)
    LaunchedEffect(ambientPresentation){
        val event=ambientPresentation?:return@LaunchedEffect
        kotlinx.coroutines.delay(event.remaining(android.os.SystemClock.elapsedRealtime()))
        vm.ambient.expireIsland(event)
    }
    val latestSaraAmbientMode by rememberUpdatedState(saraActivityMode)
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
                val message=vm.ambient.nextIsland(ambientEpoch,latestAmbientProfile,latestSaraAmbientMode)
                if(message!=null&&ambientEligible)vm.ambient.publishIsland(message,ambientEpoch,allowSaraReminders=latestSaraAmbientMode)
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
    fun navigateDashboard(page:Int) = navigation.navigate(page)
    val saraTaskStatusLabel=uiLabel("Show my active tasks","Tunjukkan tugasan aktif saya")
    // Main Chat requests foreground frame pacing even while the keyboard is
    // animating. Android owns the final refresh rate, power and thermal policy.
    // Preserve the existing policy for other destinations.
    val renderBudget=!keyboardOpen && !liveActivity.any { it.label in setOf("Ubuntu","OpenCode","Hermes") }
    FluidityRefreshHint(active=!overlayVisible && !todayOpen && (keyboardOpen || (currentPage==chatPage && state.busy)),
        permitted=currentPage==chatPage || (motionBudget && renderBudget))
    val workspaceSelection=androidx.compose.animation.core.animateFloatAsState(if(currentPage==linuxPage)1f else 0f,animationSpec=if(motionBudget && aksaraAnimationsEnabled())androidx.compose.animation.core.spring(dampingRatio=.88f,stiffness=650f) else androidx.compose.animation.core.snap(),label="shared workspace selection")
    val workspaceChatState=if(attachmentError==null)state else remember(state,attachmentError){state.copy(error=attachmentError)}
    val experienceTarget=if(AksaraThemeState.experience==AksaraExperience.SARA)1f else 0f
    val experienceProgress by androidx.compose.animation.core.animateFloatAsState(experienceTarget,
        animationSpec=if(motionBudget&&aksaraAnimationsEnabled())androidx.compose.animation.core.tween(320) else androidx.compose.animation.core.snap(),label="sara-experience-crossfade")
    val experienceCrossfade=motionBudget&&aksaraAnimationsEnabled()&&kotlin.math.abs(experienceProgress-experienceTarget)>.001f
    val islandSlotHeight by androidx.compose.animation.core.animateDpAsState(
        if(reserveIslandSpace)measuredIslandSlotHeight else 0.dp,
        animationSpec=if(motionBudget&&aksaraAnimationsEnabled())androidx.compose.animation.core.spring(dampingRatio=.9f,stiffness=650f) else androidx.compose.animation.core.snap(),
        label="adaptive-sara-anchor-space")
    CompositionLocalProvider(LocalAksaraModalRegistry provides modalRegistry,LocalSaraOpenRequest provides {saraOpenRequested=true}) {
    workspaceModal()
    CompositionLocalProvider(LocalAksaraMotionBudget provides motionBudget, LocalWorkspaceNavigation provides navigation,LocalWorkspaceActivity provides liveActivity,LocalWorkspaceAmbient provides ambientIsland,LocalWorkspaceNotice provides notice?.takeIf{it.remaining(android.os.SystemClock.elapsedRealtime())>0L},LocalWorkspaceIslandHeight provides islandSlotHeight,LocalWorkspaceChatState provides workspaceChatState,LocalWorkspaceRetry provides vm::regenerateFrom,LocalWorkspaceUndo provides sentUndo?.takeIf{it.available(state,android.os.SystemClock.elapsedRealtime())},LocalWorkspaceUndoAction provides {offer->scope.launch{vm.undoSentTurn(offer)?.let{restored->undoDraft=restored;navigation.chat()}};Unit},LocalWorkspaceDismiss provides {attachmentError=null;vm.dismissError()},LocalWorkspaceStop provides vm::stop,LocalWorkspaceCancellation provides cancellations,LocalWorkspaceInlineActivity provides false,LocalWorkspaceIslandOpen provides { islandOpen=true },LocalWorkspaceSelection provides workspaceSelection,LocalSaraExperienceCrossfade provides experienceCrossfade){
    val page=currentPage
    CompositionLocalProvider(LocalWorkspaceWallpaperBackdrop provides workspaceBackdrop,LocalWorkspaceSceneBackdrop provides workspaceScene,LocalSaraCharacterOwner provides saraCharacterOwner) {
    Box(Modifier.fillMaxSize()) {
        // The one wallpaper renderer is outside the destination's saveable-state scope.
        // Flat themes use the original scene sources; wallpaper mode remains wallpaper-only.
        Box(Modifier.fillMaxSize().then(if(flatTheme&&islandFocusVisible)Modifier.hazeSource(islandScene,zIndex=0f) else Modifier)) {
        Box(Modifier.fillMaxSize().then(if(flatTheme && dashboardFocusVisible) Modifier.hazeSource(todayBackdrop,zIndex=0f) else Modifier)) {
            Box(Modifier.fillMaxSize().then(if(flatTheme && (overlayVisible || linuxDialogVisible)) Modifier.hazeSource(workspaceScene,zIndex=0f) else Modifier)) {
                Box(Modifier.fillMaxSize().testTagCompat("workspace-wallpaper")) {
                    ChatWallpaper(Modifier.fillMaxSize().hazeSource(workspaceBackdrop),ocean=true)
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
      CompositionLocalProvider(LocalAksaraMotionBudget provides (destinationReady && motionBudget),LocalWorkspaceOpticsReady provides destinationReady) {
      // Never alpha-composite an entire Haze scene or embedded TerminalView
      // during routing. Local capsule and modal motion remain unchanged.
      Box(Modifier.fillMaxSize().aksaraModalForeground(registeredFocusVisible||(!flatTheme&&saraHomeFocus>.001f)).then(if(registeredFocusVisible)Modifier.clearAndSetSemantics{} else Modifier)) {
      Box(Modifier.fillMaxSize().then(if(flatTheme&&islandFocusVisible)Modifier.hazeSource(islandScene,zIndex=1f) else Modifier).aksaraModalForeground(islandFocusVisible&&!flatTheme)) {
      Box(Modifier.fillMaxSize().aksaraModalForeground(dashboardFocusVisible && !flatTheme)) {
      if (page == linuxPage) {
        if (my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) {
            my.aksara.nativeapp.core.linux.CortexPreviewScreen(onBack={ navigation.chat() }, onDialogVisibilityChange={ linuxDialogVisible=it },onEraseLocal=vm::eraseLocalData,privacyEnabled=state.loaded&&!state.busy)
        } else AksaraLinuxScreen(onBack={ navigation.chat() },onDialogVisibilityChange={ linuxDialogVisible=it })
      } else {
        AksaraScreen(workspaceChatState, onSend = { q ->
        val textDocs = attachments.filter { it.text.isNotBlank() }
        val text = textDocs.joinToString("\n\n") { "[DOKUMEN: " + it.name + "]\n" + it.text + "\n[TAMAT DOKUMEN]" }
        val name = textDocs.joinToString(", ") { it.name }.take(100)
        val media = JSONArray().apply { attachments.mapNotNull { it.media }.forEach { put(it) } }
        val uploadedFiles = JSONArray().apply { attachments.mapNotNull { it.receipt }.forEach { put(it) } }
        val guide=OfficialSkillLibrary.context(activePlugins)
        val beforeSendId=vm.state.value.messages.lastOrNull{it.role=="user"}?.id
        val accepted=vm.send(q, text, name, media, uploadedFiles,attachments.map { it.name },pluginContext=guide,attachmentSharing=attachments.isNotEmpty(),selectedSkillIds=OfficialSkillLibrary.selectedIds(activePlugins))
        if (accepted) {
            // The ViewModel has accepted the pending turn and will persist it before inference.
            // Do not carry sent media into the next message or discard it on a rejected turn.
            val admittedId=vm.state.value.messages.lastOrNull{it.role=="user"}?.id
            if(attachments.isNotEmpty()&&admittedId!=null&&admittedId!=beforeSendId){
                sentAttachmentPreview=admittedId to attachments.map{it.copy(text="",media=null,receipt=null)}
            }
            attachments = emptyList()
            attachmentError = null

        } else {
            attachmentError = vm.state.value.error ?: "Mesej belum dihantar. Cuba lagi selepas sambungan sedia."
        }
        accepted
    }, onJourney=vm::journey, onQuote=vm::selectQuote, onStop = vm::stop, onRefresh = { vm.refreshProviders(probe=true) }, onMode = vm::setMode,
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
        onEditAndSend = { id,q -> vm.forkAndSendFrom(id,q).also{if(it)clearPlugins()} },
        onBranch = { id -> vm.forkFrom(id).also{if(it)clearPlugins()} }, onRegenerate = vm::regenerateFrom,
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
        onMemory = vm::setMemory, onClearMemory=vm::clearMemory, onVoiceTurns = vm::acceptVoiceTurns, onClearAttachment = {
            val selected=attachments
            attachments=emptyList()
            selected.mapNotNull { it.receipt }.forEach { receipt ->
                scope.launch { uploader.delete(receipt) }
            }
        },
        onRestore = {vm.ambient.hide(ambientEpoch);clearPlugins();vm.restore()}, onRestoreSession = {id->vm.ambient.hide(ambientEpoch);clearPlugins();vm.restoreSession(id)}, onClear = {if(vm.clearScreen())clearPlugins()},
        onNewSession={
            if(attachments.isNotEmpty() || attachmentLoading || pendingRemoteSelection.isNotEmpty() || pluginLoading)false
            else if(vm.clearScreen()){
                todayOpen=false;islandOpen=false;saraShortcutsVisible=false
                vm.ambient.hide(ambientEpoch);clearPlugins();true
            }else false
        },
        attachmentName = attachments.takeIf { it.isNotEmpty() }?.joinToString(", ") { it.name }?.take(150),
        attachmentPreviews=attachments,
        sentAttachmentPreviews=sentAttachmentPreview,
        attachmentSharingDisclosure=true,
        onRemoveAttachmentAt={index->attachments.getOrNull(index)?.let{removed->attachments=attachments.filterIndexed{i,_->i!=index};removed.receipt?.let{receipt->scope.launch{uploader.delete(receipt)}}}},
        attachmentLoading = attachmentLoading,
        selectedPlugins=activePlugins.map{it.skill},pluginLoading=pluginLoading,
        onSelectPlugin=::choosePlugin,onRemovePlugin={id->activePlugins=activePlugins.filterNot{it.skill.id==id}},
        uploadStatus = uploadStatus,
        onCancelUpload = { uploadJob?.cancel() },
        onPickAttachment = ::launchAttachmentPicker,
        onCameraVision = { cameraVisionMode=CameraUltimateMode.PHOTO;cameraVisionOpen = true },
        cameraVisionPrompt = cameraVisionPrompt,
        onCameraVisionPromptConsumed = { cameraVisionPrompt = null },
        onDismissError = { attachmentError = null; vm.dismissError() },
        onOverlayVisibilityChange = { overlayVisible=it }, sharedOverlay=workspaceChatOverlay,
        onOpenLinux={navigation.linux()},
        onOpenToday={navigateDashboard(todayPage)},
        onTaskStatus={vm.showTaskQueueStatus(saraTaskStatusLabel)},
        screenActive=currentPage==chatPage && !todayOpen,
        tutorialDraft=tutorialDraft?.takeIf{currentPage==chatPage},onTutorialDraftConsumed={tutorialDraft=null},
        externalRequest=chatLaunch?.takeIf{currentPage==chatPage},
        onExternalConsumed={ id->if(chatLaunch?.id==id)chatLaunch=null })
        if(cameraVisionOpen) {
            // CameraVisionDialog is a sibling of AksaraScreen, so it does not
            // inherit the chat screen's LocalBackdrop. Reuse the workspace
            // wallpaper source explicitly before rendering its Liquid Glass.
            CompositionLocalProvider(LocalBackdrop provides workspaceBackdrop) {
                CameraVisionDialog(
                    onClose={ cameraVisionOpen=false },
                    initialMode=cameraVisionMode,
                    availableAttachmentSlots=if (attachmentLoading || pendingRemoteSelection.isNotEmpty()) 0 else (4-attachments.size).coerceAtLeast(0),
                    onCaptured={ uris, prompt ->
                        if (attachmentLoading || pendingRemoteSelection.isNotEmpty() || attachments.size + uris.size > 4) {
                            attachmentError="Selesaikan lampiran semasa dahulu."
                            false
                        } else {
                            val requiresApproval=uris.any { uri ->
                                runCatching { AttachmentReader.needsLargeUpload(AttachmentReader.inspect(context,uri)) }.getOrDefault(true)
                            }
                            cameraVisionOpen=false
                            if(requiresApproval) {
                                pendingCameraHandoff=true
                                pendingCameraPrompt=prompt
                                pendingRemoteSelection=uris
                            } else beginAttachmentRead(uris,cameraHandoff=true,prompt=prompt)
                            true
                        }
                    }
                )
            }
        }
      }
      }
      AksaraModalFocusLayer(todayBackdrop,dashboardFocus,Modifier.fillMaxSize())
      if(todayOpen) TodayScreen(active=true,onBack={todayOpen=false},
          onDialogVisibilityChange={todayDialogVisible=it},modalBackdrop=todayBackdrop,onRefreshActivity={dashboardRefreshing=it})
      }
      AksaraModalFocusLayer(islandScene,islandFocus,Modifier.fillMaxSize())
      BackHandler(enabled=islandOpen){islandOpen=false}
      if(islandOpen) CompositionLocalProvider(LocalBackdrop provides islandScene) {
          WorkspaceExecutionDialog(liveActivity,state,vm::stop,onClose={islandOpen=false})
      }
      }
      }
    }
    AksaraRegisteredModalHost(modalRegistry,workspaceBackdrop,registeredFocus)
    if(!flatTheme) AksaraModalFocusLayer(workspaceBackdrop,saraHomeFocus,Modifier.fillMaxSize())
    // One stable presentation above the registered modal stack; native Camera owns its separate window.
    if(!cameraVisionOpen&&!islandOpen) {
        val voicePresentation=page==chatPage && !todayOpen && workspaceChatOverlay.value in setOf("voice","voice-audio","voice-fixture")
        val modalActive=voicePresentation||overlayVisible||linuxDialogVisible||todayOpen||registeredFocusVisible||pendingMcp!=null||pendingRemoteSelection.isNotEmpty()||saraShortcutsVisible
        CompositionLocalProvider(LocalBackdrop provides workspaceBackdrop) {
            val headerTop=aksaraDeviceMargins().top+63.dp
            Box(Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top=if(modalActive&&!saraShortcutsVisible)4.dp else headerTop)
                .onSizeChanged{islandHeight=it.height}) {
                WorkspaceLiveActivity(page==linuxPage,workspaceChatState,vm::stop,forceVisible=true,allowInteraction=!modalActive,showSaraAnchor=true,
                    onTalk={openSaraChatLaunch(NativeLaunch(target="chat",focusComposer=true))},
                    onTasks={openSaraChatLaunch(my.aksara.nativeapp.feature.chat.saraTasksLaunch())},
                    onSchedule={
                        val intent=my.aksara.nativeapp.feature.chat.saraScheduleIntent()
                        if(intent.resolveActivity(context.packageManager)!=null)context.startActivity(intent)
                        else NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.CALENDAR_UNAVAILABLE)
                    },
                    onActivity={islandOpen=true},onShortcutsVisibilityChange={saraShortcutsVisible=it},showCharacter=!voicePresentation,allowVoiceStop=voicePresentation&&!registeredFocusVisible&&pendingMcp==null,
                    onTopicTalk={draft->openSaraChatLaunch(NativeLaunch(target="chat",text=draft,focusComposer=true))},
                    onMemoryReview={openSaraChatLaunch(NativeLaunch(target="memory-summary"))},
                    onGoalSave=vm::savePersonalGoal,onGoalDelete=vm::deletePersonalGoal,onDiscoverySave=vm::saveSaraDiscovery,allowPlayfulIdle=page==chatPage&&!modalActive,
                    onReserveSpaceChange={reserveIslandSpace=it},saraOpenRequested=saraOpenRequested,onSaraOpenConsumed={saraOpenRequested=false})
            }
        }
    } else SideEffect{islandHeight=0}
    // The root Sara layer stays mounted across anchor/island transitions; its idle bubble needs the shared workspace backdrop.
    CompositionLocalProvider(LocalBackdrop provides workspaceBackdrop) {
        SaraCharacterLayer(saraCharacterOwner,Modifier.matchParentSize(),visible=!cameraVisionOpen&&!islandOpen,
            hideIdleAnchor=overlayVisible||linuxDialogVisible||todayOpen||registeredFocusVisible||pendingMcp!=null||pendingRemoteSelection.isNotEmpty()||saraShortcutsVisible)
    }
    }

    }
    }

    pendingMcp?.let { proposal ->
        AksaraNativeGlassDialog(onDismissRequest = { vm.resolveMcpApproval(proposal.id, false) }) {
                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 28.dp,role=LiquidGlassRole.Modal,border=Color.Transparent) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AksaraText(if(proposal.disclosure)uiLabel("Data Disclosure","Perkongsian Data") else if(proposal.engineering)uiLabel("Agent Approval","Kelulusan Agent") else if(proposal.serverConfirmation)uiLabel("Server Confirmation","Pengesahan Server") else uiLabel("MCP Approval","Kelulusan MCP"), size = 16f, weight = 650)
                        AksaraText(proposal.server, size = 13f, weight = 600)
                        AksaraText(proposal.endpoint, size = 10f, color = AksaraUnifiedGlass.secondary)
                        AksaraText(proposal.tool, size = 12f)
                        var showExactData by remember(proposal.id){mutableStateOf(false)}
                        if(proposal.disclosure&&proposal.disclosureSummary.isNotBlank()){
                            AksaraText(proposal.disclosureSummary,size=11f,line=16f)
                            AksaraButton(if(showExactData)uiLabel("Hide exact data","Sembunyi data tepat") else uiLabel("View exact data","Lihat data tepat"),{showExactData=!showExactData},height=34.dp)
                        }
                        // Render ordinary MCP parameters as named fields, without changing the
                        // exact approved payload. Engineering and disclosure retain their existing review.
                        val fields=remember(proposal.id,proposal.arguments){
                            if(proposal.engineering||proposal.disclosure||proposal.serverConfirmation)null
                            else runCatching{
                                val obj=org.json.JSONObject(proposal.arguments)
                                obj.keys().asSequence().map{key->key to obj.get(key).toString()}.toList()
                            }.getOrNull()?.takeIf{it.isNotEmpty()}
                        }
                        if(fields!=null){
                            AksaraButton(if(showExactData)uiLabel("Hide raw parameters","Sembunyikan parameter mentah") else uiLabel("View raw parameters","Lihat parameter mentah"),{showExactData=!showExactData},height=32.dp)
                        }
                        if(!proposal.disclosure||proposal.disclosureSummary.isBlank()||showExactData)
                            Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                if(fields!=null&&!showExactData){
                                    fields.forEach{(name,value)->
                                        AksaraText(name,size=11f,weight=600,color=AksaraUnifiedGlass.primary)
                                        AksaraText(value,size=11f,line=16f)
                                    }
                                }else AksaraText(proposal.arguments, size = 11f, line = 16f)
                            }
                        AksaraText(if(proposal.engineering)uiLabel("Approve this exact command once with existing application permissions. No additional sandbox or permanent approval.","Benarkan arahan tepat ini sekali dengan izin aplikasi sedia ada. Tiada sandbox tambahan atau kelulusan kekal.") else if(proposal.requestDisclosure)uiLabel("Allow this request and its authorized connector results to use this named route until the request ends. No provider fallback. Verified reads for a single named Google service or the named GitHub repository may reuse this approval; other actions require separate approval.","Benarkan permintaan ini dan hasil Connector yang diluluskan menggunakan laluan ini sehingga permintaan tamat. Tiada fallback penyedia. Tindakan baca disahkan bagi satu servis Google atau repositori GitHub yang dinamakan boleh menggunakan kelulusan ini; tindakan lain memerlukan kelulusan berasingan.") else if(proposal.disclosure)uiLabel("Allow this exact data to be sent once through the named route. No provider fallback.","Benarkan data tepat ini dihantar sekali melalui laluan yang dinyatakan. Tiada fallback provider.") else uiLabel("Parameters are sent to this server. Private results follow your Data Sharing setting.","Parameter dihantar ke server ini. Hasil peribadi mengikut tetapan Perkongsian Data."), size = 11f, color = AksaraUnifiedGlass.secondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AksaraButton(uiLabel("Deny","Tolak"), { vm.resolveMcpApproval(proposal.id, false) }, Modifier.weight(1f), height = 40.dp)
                            AksaraButton(if(proposal.requestDisclosure)uiLabel("Allow Request","Benarkan Permintaan")else if(proposal.engineering||proposal.disclosure||proposal.serverConfirmation)uiLabel("Allow Once","Benarkan Sekali") else uiLabel("Approve","Benarkan"), { vm.resolveMcpApproval(proposal.id, true) }, Modifier.weight(1f), height = 40.dp)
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
                                val cameraHandoff=pendingCameraHandoff
                                val prompt=pendingCameraPrompt
                                pendingRemoteSelection=emptyList()
                                pendingCameraHandoff=false
                                pendingCameraPrompt=null
                                beginAttachmentRead(selected,cameraHandoff,prompt,remoteApproved=true)
                            },Modifier.weight(1f),height=38.dp,size=10.5f)
                        }
                    }
                }
        }
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun AksaraScreen(state: ChatState, onSend: (String)->Boolean = {true}, onStop: ()->Unit = {}, onRefresh: ()->Unit = {},
    onJourney: (String)->Unit = { onSend(it); Unit }, onQuote:(String)->Boolean={false}, onMode: (String)->Unit = {}, onRestore: ()->Unit = {}, onRestoreSession: (String)->Unit = {}, onClear: ()->Unit = {}, attachmentName: String? = null,
    onPickAttachment: (String)->Unit = {}, onCameraVision: ()->Unit = {}, cameraVisionPrompt: String? = null, onCameraVisionPromptConsumed: ()->Unit = {}, onDismissError: ()->Unit = {}, onMemory: (Boolean,String)->Unit = {_,_->}, onClearAttachment: ()->Unit = {}, initialOverlay: String? = null,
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
    fixedTimestamp: Long? = null, onVoiceTurns:(List<my.aksara.engine.voice.VoiceContextTurn>)->Unit = {},
    onOverlayVisibilityChange:(Boolean)->Unit = {}, externalRequest:NativeLaunch?=null, onExternalConsumed:(String)->Unit={},onOpenLinux:()->Unit={},onOpenToday:()->Unit={},onTaskStatus:()->Boolean={false},tutorialDraft:String?=null,onTutorialDraftConsumed:()->Unit={},screenActive:Boolean=true,
    selectedPlugins:List<OfficialSkill> = emptyList(), pluginLoading:Boolean=false,
    onSelectPlugin:(OfficialSkill)->Unit={},onRemovePlugin:(String)->Unit={},onNewSession:()->Boolean={onClear();true},
     ambientEnabled:Boolean=false,ambientOpening:AmbientOpening?=null,onAmbientReplyVisible:(Boolean)->Unit={},
     attachmentPreviews:List<Attachment> = emptyList(),sentAttachmentPreviews:Pair<String,List<Attachment>>?=null,onRemoveAttachmentAt:(Int)->Unit={},attachmentSharingDisclosure:Boolean=false,undoDraft:String?=null,onUndoDraftConsumed:()->Unit={},sharedOverlay:MutableState<String?>?=null,onClearMemory:()->Unit={onMemory(false,"")}) {
    val sendHapticView=androidx.compose.ui.platform.LocalView.current
    val rootBackdrop=LocalWorkspaceWallpaperBackdrop.current
    val backdrop = rootBackdrop ?: remember { HazeState() }
    val flatTheme=aksaraFlatTheme()
    val rootScene=LocalWorkspaceSceneBackdrop.current
    val localScene=remember { HazeState() }
    val scene = if(flatTheme) rootScene ?: localScene else backdrop
    val saraTaskStatusLabel=uiLabel("Show my active tasks","Tunjukkan tugasan aktif saya")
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
    val thinkingFocus by aksaraModalFocusProgress(composerThinkingOpen)
    val modalFocus by aksaraModalFocusProgress(overlay!=null)
    val focusVisible=overlay!=null || modalFocus>.001f
    val thinkingFocusVisible=composerThinkingOpen||thinkingFocus>.001f
    LaunchedEffect(focusVisible,thinkingFocusVisible) { onOverlayVisibilityChange(focusVisible||thinkingFocusVisible) }
    DisposableEffect(Unit) { onDispose { sharedOverlay?.value=null;onOverlayVisibilityChange(false) } }
    var voiceIndicator by remember { mutableStateOf(VoiceLinkState.IDLE) }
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
    LaunchedEffect(cameraVisionPrompt) {
        val prompt = cameraVisionPrompt ?: return@LaunchedEffect
        draft = if (draft.isBlank()) prompt else draft.trimEnd() + "\n\n" + prompt
        onCameraVisionPromptConsumed()
    }
    var selectedResponseId by remember { mutableStateOf<String?>(null) }
    val jumpScope = rememberCoroutineScope()
    var startingNewSession by remember { mutableStateOf(false) }
    var pendingJumpId by remember { mutableStateOf<String?>(null) }
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val listenScope=rememberCoroutineScope()
    val listen=remember(context,listenScope){MessageListenEngine(context,listenScope)}
    val speech=remember(context){my.aksara.nativeapp.feature.voice.AksaraSpeechInput(context)}
    var listeningMode by remember{mutableStateOf(false)}
    var lastSpokenMessage by remember{mutableStateOf<String?>(null)}
    var heldResult by remember{mutableStateOf<String?>(null)}
    var holdReleased by remember{mutableStateOf(false)}
    var holdRequested by remember{mutableStateOf(false)}
    val currentSend by rememberUpdatedState(onSend)
    fun submit(text:String):Boolean = currentSend(text)
    val activeScreen by rememberUpdatedState(screenActive)
    val holdMaySend by rememberUpdatedState(screenActive&&state.loaded&&!state.busy&&!attachmentLoading&&!pluginLoading&&attachmentName.isNullOrBlank()&&selectedPlugins.isEmpty())
    fun appendSpeech(text:String){
        draft=listOf(draft.trimEnd(),text).filter{it.isNotBlank()}.joinToString(" ").take(20000)
    }
    fun commitHeld(text:String){
        if(holdMaySend&&draft.isBlank()&&editingId==null&&submit(text))return
        appendSpeech(text)
    }
    fun cancelSpeech(){speech.cancel();heldResult=null;holdReleased=false;holdRequested=false;finalizedDictation="";confirmDictationOnResult=false;voiceFoundation=null}
    fun beginDictation(){
        listen.stop();listeningMode=false
        voiceFoundation="microphone"
        finalizedDictation="";confirmDictationOnResult=false
        speech.start("dictation"){text->
            if(confirmDictationOnResult){appendSpeech(text);voiceFoundation=null;confirmDictationOnResult=false}
            else finalizedDictation=text
        }
    }
    val microphonePermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted&&activeScreen&&voiceFoundation=="microphone")beginDictation()
        else if(!granted&&voiceFoundation=="microphone")voiceFoundation=null
    }
    fun requestDictation(){
        if(speech.owner!=null)return
        voiceFoundation="microphone"
        if(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED)beginDictation()
        else microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
    }
    BackHandler(enabled=screenActive&&voiceFoundation!=null&&overlay==null){cancelSpeech()}
    LaunchedEffect(screenActive){if(!screenActive){cancelSpeech();listeningMode=false;listen.stop()}}
    LaunchedEffect(listeningMode,state.busy,state.messages.lastOrNull()?.id){
        val latest=state.messages.lastOrNull()
        if(listeningMode&&!state.busy&&latest?.role=="assistant"&&!latest.incomplete&&latest.id!=lastSpokenMessage){
            lastSpokenMessage=latest.id
            if(speech.owner==null)listen.toggle(latest.id,latest.text)
        }
    }
    LaunchedEffect(speech.error){if(speech.error!=null&&holdReleased){holdReleased=false;holdRequested=false;heldResult=null}}
    RegisterWorkspaceCancellation("Microphone",speech.owner!=null,::cancelSpeech)
    RegisterWorkspaceCancellation("Reading Mode",listeningMode){listeningMode=false;listen.stop()}
    LaunchedEffect(listeningMode){listen.setReadingMode(listeningMode);NativeRuntimeBus.publish("reading.mode",if(listeningMode)"active" else "idle")}
    LaunchedEffect(speech.owner,speech.preparingDictation){NativeRuntimeBus.publish("microphone.capture",if(speech.owner!=null&&!speech.preparingDictation)"running" else "idle")}
    DisposableEffect(Unit){onDispose{NativeRuntimeBus.publish("reading.mode","idle");NativeRuntimeBus.publish("microphone.capture","idle")}}
    DisposableEffect(speech){onDispose{speech.cancel()}}
    RegisterWorkspaceCancellation("Listen",listen.activeId!=null,listen::stop)
    LaunchedEffect(listen.error){if(listen.error!=null)NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.AUDIO_UNAVAILABLE)}
    LaunchedEffect(screenActive){if(!screenActive)listen.stop()}
    val listenLifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(listen,listenLifecycle){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==androidx.lifecycle.Lifecycle.Event.ON_STOP){listen.setReadingMode(false);listen.stop();cancelSpeech();listeningMode=false}
        }
        listenLifecycle.addObserver(observer)
        onDispose{listenLifecycle.removeObserver(observer);listen.setReadingMode(false);listen.stop()}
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
    val followInputs by rememberUpdatedState(listOf(state.messages.size,state.messages.lastOrNull()?.id,
        state.messages.lastOrNull()?.text?.length,state.busy,state.responsePhase,state.executionTools,
        ambientOpening?.epoch,ambientOpening?.revealed,ambientOpening?.typing))
    // A single collector owns programmatic scrolling. Dragging suspends following,
    // while composer focus or returning to the bottom explicitly resumes it.
    LaunchedEffect(list) {
        launch {
            list.interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is DragInteraction.Start -> autoFollow = false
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
            Triple(autoFollow&&checkpointRestored&&hasFollowContent,followInputs,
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
    LaunchedEffect(pendingJumpId, if(pendingJumpId==null) null else state.messages.map { it.id }) {
        val id = pendingJumpId ?: return@LaunchedEffect
        val target = state.messages.indexOfFirst { it.id == id }
        if (target >= 0) {
            autoFollow = false
            withFrameNanos { }
            list.scrollToItem(target + 1)
            highlightedMessageId = id
            pendingJumpId = null
        }
    }
    LaunchedEffect(highlightedMessageId) {
        if (highlightedMessageId != null) {
            kotlinx.coroutines.delay(2000)
            highlightedMessageId = null
        }
    }
    val seenMotionMessages=remember(state.loaded){state.messages.mapTo(mutableSetOf<String>()){it.id}}
    val keyboard = LocalSoftwareKeyboardController.current
    val workspaceNavigation=LocalWorkspaceNavigation.current
    var connectorsParent by remember { mutableStateOf<String?>(null) }
    var libraryFromShortcut by remember { mutableStateOf(false) }
    var literatureChild by remember { mutableStateOf(false) }
    fun open(requested: String) {
        if(speech.owner!=null||voiceFoundation!=null)cancelSpeech()
        composerThinkingOpen=false;composerThinkingClosing=false;composerThinkingPending=false
        val microphoneGranted=context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED
        val value=when {
            microphoneGranted && requested=="voice-permission" -> "voice"
            microphoneGranted && requested=="voice-permission-audio" -> "voice-audio"
            requested=="plugin-hub" -> "connectors" // Legacy internal route aliases the shared directory.
            else -> requested
        }
        focus.clearFocus(); keyboard?.hide()
        if(value=="library-shortcut"){literatureChild=false;libraryFromShortcut=true;literarySearchId=-1;overlay="library";return}
        if(value.startsWith("literary-notice:")){
            literatureChild=false;libraryFromShortcut=false
            literarySearchId=value.substringAfter(':').toIntOrNull()?:-1
            overlay="library"
            return
        }
        if(value=="novel"){overlay="library";return}
        if(value=="browser"){context.startActivity(Intent(context,AksaraBrowserActivity::class.java));return}
        if(value=="literary-notice"){literarySearchId=-1;libraryFromShortcut=false;literatureChild=false;overlay="literature";return}
        if(value=="linux-page"){overlay=null;onOpenLinux();return}
        if(value in setOf("launch-ubuntu","launch-opencode","launch-hermes")){
            overlay=null
            val slot=value.removePrefix("launch-")
            if(slot=="ubuntu"){
                workspaceNavigation?.linux("ubuntu") ?: onOpenLinux()
            }else if(BuildConfig.CORTEX_PREVIEW){
                // CortexPreviewScreen consumes requestedSlot and selects its native agent panel.
                workspaceNavigation?.linux(slot) ?: onOpenLinux()
            }else{
                // Legacy Kali screen consumes the explicit AksaraLinuxRuntime request.
                my.aksara.nativeapp.core.linux.AksaraLinuxRuntime.requestAgent(slot)
                workspaceNavigation?.linux() ?: onOpenLinux()
            }
            return
        }
        if(value in setOf("voice","voice-audio","voice-permission","voice-permission-audio","voice-foundation-notes","voice-foundation-translation")){cancelSpeech();listen.stop();listeningMode=false}
        if(value in setOf("voice","voice-audio")) {voiceIndicator=VoiceLinkState.CONNECTING}
        val voiceRoutes=setOf("voice","voice-audio","voice-permission","voice-permission-audio","voice-foundation-notes","voice-foundation-translation")
        if(value in voiceRoutes&&overlay !in voiceRoutes)voiceParent=overlay
        if(value=="memory-session-manager")sessionsParent=overlay?.let{if(it=="settings"||it.startsWith("settings:"))"settings:Chat & Lampiran" else it}
        if(value=="connection")connectionParent=overlay?.takeIf{it=="thinking"||it=="settings"||it.startsWith("settings:")}
        else connectionParent=null
        if(value=="connectors") connectorsParent=overlay?.let{when{it=="settings"||it.startsWith("settings:")->"settings:privacy";it=="attachments"||it=="portal"->it;else->null}}
        overlay = value
    }
    val composerFocusRequester=remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(externalRequest?.id) {
        val request=externalRequest?:return@LaunchedEffect
        if(request.text.isNotBlank()){
            draft=(listOf(draft,request.text).filter{it.isNotBlank()}.joinToString("\n\n")).take(20000)
            editingId=null
        }
        when(request.target){
            "voice"->open("voice-permission")
            "settings"->open("settings")
            "memory-summary"->open("settings:memory-summary")
            "task-status"->{if(!onTaskStatus()){
                draft=saraTaskStatusLabel;editingId=null
                androidx.compose.runtime.withFrameNanos { }
                composerFocusRequester.requestFocus();keyboard?.show()
            }}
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
        if(literatureChild&&overlay in setOf("library","quote-library","gutenberg")){literatureChild=false;overlay="literature";return}
        if(overlay in setOf("voice","voice-audio")) voiceIndicator=VoiceLinkState.IDLE
        if(overlay=="message-actions"){messageActions=emptyList();messageActionId=null}
        if(overlay=="message-select-text")selectionMessageId=null
        if(overlay in setOf("tutorial-draft","undo-draft"))pendingTutorialDraft=null
        overlay = when(overlay){
            "explorer","monitor","research"->"settings"
            "library"->if(libraryFromShortcut){libraryFromShortcut=false;null}else "portal"
            "literature","novel","literary-notice","media","music-player","video-editor","linux-observe","studio-observe","studio"->"portal"
            "plugins","mcp-plugins"->"connectors"
            "smart-clipboard","web-search-info"->"attachments"
            "connectors"->connectorsParent.also{connectorsParent=null}
            "connection"->connectionParent.also{connectionParent=null}
            "voice","voice-audio","voice-permission","voice-permission-audio","voice-foundation-notes","voice-foundation-translation"->voiceParent.also{voiceParent=null}
            "memory-session-manager"->sessionsParent.also{sessionsParent=null}
            else->null
        }
    }
    val backProgress=fluidityBackProgress(enabled=screenActive && overlay!=null,animated=fluidity&&aksaraMotionAllowed(),onBack={dismissOverlay()})
    val imeOpen by remember(chatImeInsets,imeDensity){derivedStateOf{chatImeInsets.getBottom(imeDensity)>0}}
    val saraIdleOwner=LocalSaraCharacterOwner.current
    SideEffect{saraIdleOwner?.idleBlocked=!screenActive||imeOpen||draft.isNotEmpty()||list.isScrollInProgress||overlay!=null||attachmentLoading||pluginLoading||voiceHolding}
    DisposableEffect(saraIdleOwner){onDispose{saraIdleOwner?.idleBlocked=false}}
    val composerExpanded=screenActive&&(composerFocused||imeOpen||draft.isNotEmpty()||!attachmentName.isNullOrBlank()||attachmentLoading||selectedPlugins.isNotEmpty()||voiceHolding||composerThinkingOpen||composerThinkingPending)
    LaunchedEffect(imeOpen,screenActive){
        if(!screenActive){composerThinkingOpen=false;composerThinkingClosing=false;composerThinkingPending=false;composerFocused=false}
        else if(previousComposerIme&&!imeOpen){
            if(draft.isEmpty()&&attachmentName.isNullOrBlank()&&selectedPlugins.isEmpty())focus.clearFocus()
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
            if(rootBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(backdrop),ocean=true)
            Column(Modifier.fillMaxSize().imePadding().safeDrawingPadding().aksaraModalForeground((focusVisible||thinkingFocusVisible) && !flatTheme)
                .padding(start=margins.horizontal,end=margins.horizontal,
                    top=margins.top,bottom=margins.bottom)) {
                WorkspaceHeaderRow(Modifier.testTagCompat("topbar")) {
                    WorkspaceHeaderIcon("menu","Dashboard",{focus.clearFocus();keyboard?.hide();onOpenToday()})
                    WorkspaceHeaderIcon("search","Search",{open("search-hub")})
                    AksaraWorkspaceSwitch(false,Modifier.weight(1f))
                    WorkspaceHeaderIcon("grid","Aksara HUB",{open("portal")})
                    WorkspaceHeaderIcon("settings","Settings",{open("settings")})
                }
                WorkspaceIslandSlot(false,state,onStop)
                Box(Modifier.weight(1f).padding(top=viewportHeight*.011f)) {
                    AksaraGlassSurface(Modifier.fillMaxSize().testTagCompat("conversation"),radius=24.dp,blur=0.dp,role=LiquidGlassRole.Content,border=Color.Transparent,surfaceTint=Color.Transparent) {
                        Column(Modifier.fillMaxSize().padding(1.dp)) {
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                            LazyColumn(Modifier.fillMaxSize().aksaraModalForeground(thinkingFocusVisible).testTagCompat("messages"),state=list,contentPadding=PaddingValues(start=if(state.messages.isEmpty())17.dp else 12.dp,end=if(state.messages.isEmpty())17.dp else 12.dp,top=if(state.messages.isEmpty())14.dp else 13.dp,bottom=13.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                                // Keep the historical leading slot so saved scroll and jump indexes remain valid.
                                item(key="welcome-slot") {
                                    Spacer(Modifier.height(0.dp))
                                }
                                items(state.messages,key={it.id},contentType={it.role}) { message ->
                                    val animateMessage=remember(message.id){state.loaded && message.id !in seenMotionMessages && state.messages.takeLast(2).any{it.id==message.id}}
                                    SideEffect { seenMotionMessages.add(message.id) }
                                    Box(Modifier.fillMaxWidth().testTagCompat("chat-message-${message.id}").then(if(animateMessage)Modifier.aksaraMotionEntrance(message.id,enabled=animateMessage) else Modifier)) {
                                    if(!(message.role=="assistant"&&message.incomplete&&message.text.isBlank()&&(!state.busy||message.id!=state.messages.lastOrNull()?.id))) AksaraChatBubble(message,fixedTimestamp=fixedTimestamp,sentAttachments=sentAttachmentPreviews?.takeIf{it.first==message.id}?.second.orEmpty(),onAttachArtifact=if(!state.busy)onAttachWorkspace else null,
                                        highlighted=highlightedMessageId==message.id,
                                        listening=listen.activeId==message.id,
                                        onMenu={actions->messageActions=actions;messageActionId=message.id;open("message-actions")},
                                        onSelectText={selectionMessageId=message.id;open("message-select-text")},
                                        onListen=if(message.role=="assistant" && !message.incomplete) ({if(speech.owner==null&&!voiceHolding)listen.toggle(message.id,UnifiedContextEngine.visibleAssistantText(message.text))}) else null,
                                        onCopy={
                                            my.aksara.nativeapp.core.linux.CortexClipboardHistory.copy(
                                                context,"Aksara",if(message.role=="assistant")UnifiedContextEngine.visibleAssistantText(message.text,streaming=message.incomplete) else message.text,persist=false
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
                                                    if(listen.activeId==message.id)listen.stop()
                                                    if(editingId==message.id){editingId=null;draft=""}
                                                }
                                            }
                                        }) else null,
                                        onDetails=if(!message.incomplete||message.text.isNotBlank()) ({
                                            selectedResponseId=message.id
                                            open("response-details")
                                        }) else null,
                                        onRetry=if(message.role=="assistant" && message.id==state.messages.lastOrNull()?.id && !state.busy)
                                            ({if(onRegenerate(message.id)){editingId=null;draft="";autoFollow=true};Unit}) else null)
                                    }
                                    // Feedback storage remains available; no permanent rating buttons.
                                }
                            }
                            }
                            if(state.messages.isEmpty()) BoxWithConstraints(
                                Modifier.fillMaxWidth().testTagCompat("thinking-suggestion-row").padding(horizontal=8.dp,vertical=4.dp)) {
                                val shortcuts=listOf(
                                    Triple("Beyond the Code","Siapa sebenarnya kau?","person-outline"),
                                    Triple("Words of Wisdom","Words of Wisdom","aksara-book-mark"),
                                    Triple("Puisi Gaya Bebas","Puisi Gaya Bebas","novel"))
                                val measure=rememberTextMeasurer()
                                val style=aksaraResolvedTextStyle(11.5f,16.1f,500,AksaraColors.text)
                                val total=shortcuts.sumOf{measure.measure(AnnotatedString(it.first),style=style,softWrap=false,maxLines=1).size.width}
                                val available=with(LocalDensity.current){(maxWidth-66.dp).toPx()}
                                val fit=(available/total.coerceAtLeast(1)).coerceIn(.35f,1f)
                                // Keep the existing font fit and icon dimensions. Spend only the
                                // remaining horizontal space on the owner-approved 16dp gap.
                                val renderedTotal=if(fit==1f)total else {
                                    val fittedStyle=aksaraResolvedTextStyle(11.5f*fit,16.1f*fit,500,AksaraColors.text)
                                    shortcuts.sumOf{measure.measure(AnnotatedString(it.first),style=fittedStyle,softWrap=false,maxLines=1).size.width}
                                }
                                val itemGap=with(LocalDensity.current){
                                    val chrome=shortcuts.size*(12.dp.roundToPx()+4.dp.roundToPx()+2*1.dp.roundToPx())
                                    (maxWidth.roundToPx()-chrome-renderedTotal).coerceAtLeast(0).toDp()/(shortcuts.size-1)
                                }.coerceIn(0.dp,16.dp)
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(itemGap,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically){
                                    shortcuts.forEach { (title,question,artwork) ->
                                        Box(Modifier.height(37.dp)
                                            .aksaraBouncyClick { when(title){"Words of Wisdom"->open("quote-library");"Puisi Gaya Bebas"->open("library-shortcut");"Beyond the Code"->open("beyond-the-code");else->onJourney(question)} }.padding(horizontal=1.dp),contentAlignment=Alignment.Center) {
                                            Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                                                AksaraIcon(artwork,Modifier.size(12.dp),AksaraUnifiedGlass.primary)
                                                AksaraText(title,size=11.5f*fit,line=16.1f*fit,weight=500,color=AksaraColors.text,maxLines=1,softWrap=false)
                                            }
                                        }
                                    }
                                }
                            }
                            val nextJourney=if(state.messages.lastOrNull()?.model=="local-philosophy-quote") "Words of Wisdom" else state.nextJourney?.takeUnless{it=="Apa Itu Hybrid AI?"}
                            if(state.messages.isNotEmpty() && (nextJourney!=null || (!autoFollow && list.canScrollForward))) Row(
                                Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),
                                horizontalArrangement=Arrangement.spacedBy(6.dp),
                                verticalAlignment=Alignment.CenterVertically
                            ) {
                                if(nextJourney!=null) AksaraButton(nextJourney,{if(nextJourney=="Words of Wisdom")open("quote-library") else onJourney(nextJourney)},
                                    Modifier.weight(1f),icon="arrow-right",size=11f,height=37.dp,radius=999.dp,iconSize=12.dp)
                                else Spacer(Modifier.weight(1f))
                                if(!autoFollow && list.canScrollForward) AksaraButton(
                                    uiLabel("Jump to latest message","Ke mesej terkini"),{
                                        autoFollow=true
                                        jumpScope.launch {
                                            val last=(list.layoutInfo.totalItemsCount-1).coerceAtLeast(0)
                                            list.scrollToItem(last)
                                        }
                                    },Modifier.testTagCompat("chat-jump-latest"),
                                    size=9.5f,height=33.dp,radius=999.dp
                                )
                            }

                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                if(attachmentPreviews.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=10.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    attachmentPreviews.forEachIndexed{index,attachment->
                        key(index,attachment.name){ComposerAttachmentPreview(attachment){onRemoveAttachmentAt(index)}}
                    }
                } else if(attachmentName!=null) Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=2.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    AksaraIcon("attach",Modifier.size(14.dp),AksaraUnifiedGlass.primary)
                    AksaraText(attachmentName,Modifier.weight(1f).padding(start=5.dp),size=10.5f)
                    val removeDescription=uiLabel("Remove attachment","Buang lampiran")
                    Box(Modifier.size(36.dp).aksaraBouncyClick(onClick=onClearAttachment).semantics{contentDescription=removeDescription},contentAlignment=Alignment.Center){
                        AksaraIcon("trash",Modifier.size(18.dp),AksaraSemanticColour.error)
                    }
                }
                if(attachmentSharingDisclosure&&attachmentPreviews.isNotEmpty()) AksaraText(uiLabel("Sending shares selected attachments and this question with eligible cloud models. Chat history and memory require separate Adaptive approval.","Lampiran dan soalan ini dikongsi dengan model cloud yang layak apabila dihantar. Sejarah chat dan memori memerlukan kelulusan Adaptive berasingan."),Modifier.fillMaxWidth().padding(horizontal=10.dp),size=11f,color=AksaraUnifiedGlass.secondary)
                if(selectedPlugins.isNotEmpty()) FlowRow(Modifier.fillMaxWidth().padding(horizontal=8.dp,vertical=3.dp),
                    horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    selectedPlugins.forEach { skill ->
                        AksaraGlassSurface(Modifier.height(30.dp),radius=999.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                            Row(Modifier.padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                AksaraIcon("plugin",Modifier.size(15.dp),AksaraUnifiedGlass.highlightInk)
                                AksaraText(skill.name,size=11f,color=AksaraUnifiedGlass.primary)
                                val removeSkillDescription=uiLabel("Remove ","Buang ")+skill.name
                                Box(Modifier.size(23.dp).clickable{onRemovePlugin(skill.id)}
                                    .semantics{contentDescription=removeSkillDescription},contentAlignment=Alignment.Center){
                                    AksaraIcon("close",Modifier.size(14.dp),AksaraUnifiedGlass.secondary)
                                }
                            }
                        }
                    }
                }
                val hasAttachments = !attachmentName.isNullOrBlank()
                if(editingId!=null) Row(Modifier.fillMaxWidth().padding(horizontal=9.dp,vertical=4.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    AksaraText(uiLabel("Edit message · save as a new branch","Edit mesej · simpan sebagai cabang baharu"),
                        Modifier.weight(1f),size=10.5f,color=AksaraColors.foregroundInk)
                    AksaraButton(uiLabel("Cancel","Batal"),{editingId=null;draft=""},height=29.dp,size=10f)
                }
                val canSubmit = state.loaded && (!state.busy || (editingId==null&&!hasAttachments&&AutonomousTaskQueue.isControl(draft))) && !attachmentLoading && !pluginLoading &&
                    (draft.isNotBlank() || hasAttachments) && (editingId==null || (!hasAttachments && selectedPlugins.isEmpty()))
                val attachmentsDescription=uiLabel("Attachments","Lampiran")
                val composerDescription=uiLabel("Write a message to Aksara","Tulis mesej untuk Aksara")
                val composerStyle=AksaraTypography.style(16f,24f,color=uiTextColor(if(fluidity)AksaraUnifiedGlass.primary else AksaraColors.text))
                    .copy(fontFamily=if(fluidity) FluidityTypography.body else AksaraTypography.body)
                AksaraGlassSurface(
                    Modifier.fillMaxWidth().heightIn(min=48.dp,max=164.dp).testTagCompat("composer-form"),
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
                                            if(AksaraThemeState.experience==AksaraExperience.SARA)uiLabel("Talk to me...","Ceritakan pada saya...") else uiLabel("Ask Aksara Anything...","Tanya Aksara Apa Sahaja..."),fontSize=11f)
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
                                        if(holding&&!cancelling&&!holdRequested&&speech.owner==null){
                                            holdRequested=true;holdReleased=false;heldResult=null
                                            listen.stop();listeningMode=false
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
            }
            }
            AksaraModalFocusLayer(scene,thinkingFocus,Modifier.fillMaxSize())
            if(composerThinkingOpen) CompositionLocalProvider(LocalBackdrop provides scene){
                // The composer provider sheet is a sibling of the IME-aware chat column.
                // Resize its own available viewport; the wallpaper and focus layer stay full-screen.
                Box(Modifier.fillMaxSize()){
                    Box(Modifier.fillMaxSize().clickable(indication=null,interactionSource=remember{androidx.compose.foundation.interaction.MutableInteractionSource()}){dismissComposerThinking()})
                    BoxWithConstraints(Modifier.fillMaxSize().imePadding()){
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max=(maxHeight-margins.top-margins.bottom).coerceAtLeast(0.dp)).padding(horizontal=margins.horizontal).padding(bottom=margins.bottom),verticalArrangement=Arrangement.Bottom){
                        ComposerThinkingPopover(state,onRefresh,onDismiss={dismissComposerThinking()},onMode=onMode,modifier=Modifier.fillMaxWidth(),closing=composerThinkingClosing,onHybridInfo={dismissComposerThinking();onJourney("Apa Itu Hybrid AI?")})
                    }
                    }
                }
            }
            AksaraModalFocusLayer(scene,modalFocus,Modifier.fillMaxSize())
            if(overlay!=null) CompositionLocalProvider(LocalBackdrop provides scene,LocalFluidityBackProgress provides (if(fluidity)backProgress else null),LocalAksaraMotionLocked provides false,LocalAksaraPrecisionProtected provides (overlay in setOf("library","novel","literary-notice","quote-library","terminal"))) {
                Box(Modifier.fillMaxSize().then(
                    if(overlayNeedsImeSpace(overlay!!)) Modifier.imePadding() else Modifier
                )) {
                if(overlay=="attachments") AttachmentsPopover(onDismiss={overlay=null},onPick=onPickAttachment,onCameraVision=onCameraVision,onConnectors={open("connectors")},onSmartClipboard={open("smart-clipboard")},onWebSearch={open("web-search-info")})
                else if(overlay=="web-search-info") WebSearchInfoDialog(onBack={dismissOverlay()})
                else if(overlay=="smart-clipboard") {
                    var items by remember { mutableStateOf(my.aksara.nativeapp.core.linux.CortexClipboardHistory.read(context)) }
                    AksaraGlassModal(onClose={dismissOverlay()},preferredHeight=androidx.compose.ui.unit.Dp.Unspecified,refinedWallpaperOptics=true){
                        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraDialogHeader("Smart Clipboard",onBack={dismissOverlay()})
                            Column(Modifier.fillMaxWidth().heightIn(max=360.dp).verticalScroll(rememberScrollState())){
                                SmartClipboardContent(items,uiLabel("Main Chat","Chat utama"),onPaste={item->
                                    draft=listOf(draft,item).filter{it.isNotBlank()}.joinToString("\n\n")
                                    overlay=null
                                },onClear={
                                    my.aksara.nativeapp.core.linux.CortexClipboardHistory.clear(context)
                                    items=emptyList()
                                })
                            }
                        }
                    }
                }
                else if(overlay=="voice-menu") VoicePopover(onDismiss={overlay=null},onSelect={kind->
                    when(kind){
                        "voice"->open("voice-permission")
                        "microphone"->{overlay=null;requestDictation()}
                        "listen"->{overlay=null;listeningMode=!listeningMode;lastSpokenMessage=state.messages.lastOrNull()?.id;if(!listeningMode)listen.stop()}
                        "notes","translation"->open("voice-foundation-"+kind)
                    }
                })
                else if(overlay=="plugins") OfficialPluginsDialog(onClose={dismissOverlay()},selected=selectedPlugins.map{it.id}.toSet(),onSelect={skill->
                    if(!state.busy&&editingId==null){onSelectPlugin(skill);overlay=null}
                })
                else if(overlay=="mcp-plugins") McpPluginsDialog(onClose={dismissOverlay()})
                else if(overlay=="connectors") AksaraConnectorsDialog(onClose={dismissOverlay()},onSkill={open("plugins")},onMcp={open("mcp-plugins")})
                else if(overlay=="literature") LiteratureDirectory(onClose={dismissOverlay()},onSelect={destination->literatureChild=true;overlay=destination})
                else if(overlay=="gutenberg") GutenbergLibrary(onClose={dismissOverlay()})
                else if(overlay=="beyond-the-code") BeyondTheCodeLibrary(onClose={dismissOverlay()})
                else if(overlay=="quote-library") QuoteFilsafatLibrary(onClose={dismissOverlay()},enabled=state.loaded&&!state.busy,onSelect={question->
                    if(onQuote(question)){literatureChild=false;overlay=null;autoFollow=true}
                })
                else if(overlay=="message-select-text") {
                    val selected=state.messages.firstOrNull{it.id==selectionMessageId}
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
                    overlay=null;messageActions=emptyList();messageActionId=null
                    if(valid)action.run()
                })
                else if(overlay in setOf("voice-foundation-notes","voice-foundation-translation")) VoiceDetailFoundation(overlay=="voice-foundation-notes",onClose={dismissOverlay()},speech=speech,listen=listen,onUseTranscript={text->appendSpeech(text);dismissOverlay()})
                else if(overlay in setOf("tutorial-draft","undo-draft")) AksaraGlassModal(onClose={pendingTutorialDraft=null;overlay=null},preferredHeight=Dp.Unspecified){
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        val undo=overlay=="undo-draft"
                        AksaraText(if(undo)uiLabel("Replace draft?","Gantikan draf?")else uiLabel("Replace chat draft?","Gantikan draf chat?"),size=16f,weight=700,color=AksaraColors.foregroundInk)
                        AksaraText(if(undo)uiLabel("Replace your current draft with the recalled message?","Gantikan draf semasa dengan mesej yang ditarik balik?")else uiLabel("The current draft has not been sent. The tutorial command only fills the composer; it does not execute automatically.","Draf semasa belum dihantar. Arahan tutorial hanya akan mengisi chatbox, bukan terus dijalankan."),size=12f,line=18f)
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            AksaraButton(uiLabel("Cancel","Batal"),{pendingTutorialDraft=null;overlay=null},Modifier.weight(1f),height=38.dp)
                            AksaraButton(uiLabel("Replace","Gantikan"),{pendingTutorialDraft?.let{draft=it;editingId=null};pendingTutorialDraft=null;overlay=null},Modifier.weight(1f),height=38.dp)
                        }
                    }
                }else AksaraOverlay(overlay!!, state, onClose={dismissOverlay()}, onNavigate={open(it)},onRefresh=onRefresh,onMode=onMode,onRestore={cancelSpeech();listen.stop();listeningMode=false;onRestore()},onRestoreSession={id->cancelSpeech();listen.stop();listeningMode=false;onRestoreSession(id)},onClear={cancelSpeech();listen.stop();listeningMode=false;onClear()},onNewMessage={
                        if(!startingNewSession && state.loaded && !state.busy) {
                            startingNewSession=true
                            jumpScope.launch {
                                try {
                                    if(attachmentLoading || attachmentName!=null || pluginLoading) {
                                        NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.ATTACHMENTS_PENDING)
                                    } else if(draft.isNotBlank()&&!onSaveDraft(draft)) {
                                        NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.DRAFT_SAVE_FAILED)
                                    } else if(onNewSession()) {
                                        draft="";editingId=null;pendingTutorialDraft=null;pendingJumpId=null;highlightedMessageId=null;selectedResponseId=null;autoFollow=true;overlay=null
                                    } else NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.SESSION_BUSY)
                                } finally {startingNewSession=false}
                            }
                        }
                    },onPickAttachment=onPickAttachment,onMemory=onMemory,onClearMemory=onClearMemory,onAsk={question->overlay=null;submit(question);Unit},onVoiceTurns=onVoiceTurns,
                    onExportSessions=onExportSessions,onImportSessions=onImportSessions,
                    onExportSession=onExportSession,onDeleteSession=onDeleteSession,
                    composerDraft=draft,onSaveDraft=onSaveDraft,onRemoveDraft=onRemoveDraft,
                    onUseDraft={pending->draft=pending;editingId=null;overlay=null;autoFollow=true},
                    onEraseLocal={onEraseLocal().also{if(it){draft="";editingId=null}}},
                    onJumpToMessage={id->pendingJumpId=id},
                    onVoiceState={phase,ready->voiceIndicator=VoiceLinkState.from(phase,ready)},
                    selectedAnswer=state.messages.firstOrNull { it.id==selectedResponseId },
                    selectedAttachmentNames=attachmentName,literarySearchId=literarySearchId,onAttachWorkspace={uri->overlay=null;onAttachWorkspace(uri)})
                }
            }
        }
    }
}
private fun Modifier.testTagCompat(tag:String) = semantics { testTag=tag }
private val ChatDateFormatter = DateTimeFormatter.ofPattern("d MMM",java.util.Locale.ENGLISH).withZone(ZoneId.of("Asia/Kuala_Lumpur"))
private val ChatTimeFormatter = DateTimeFormatter.ofPattern("HH:mm",java.util.Locale.ENGLISH).withZone(ZoneId.of("Asia/Kuala_Lumpur"))
@OptIn(ExperimentalLayoutApi::class)
@Composable fun AksaraChatBubble(message:Message,fixedTimestamp:Long?=null,initial:Boolean=false,highlighted:Boolean=false,
    onCopy:(()->Unit)?=null,onReuse:((String)->Unit)?=null,
    onEdit:(()->Unit)?=null,onBranch:(()->Unit)?=null,
    onDetails:(()->Unit)?=null,onRetry:(()->Unit)?=null,onListen:(()->Unit)?=null,listening:Boolean=false,
    onMenu:((List<MessageContextAction>)->Unit)?=null,onDelete:(()->Unit)?=null,onSelectText:(()->Unit)?=null,onAttachArtifact:((Uri)->Unit)?=null,sentAttachments:List<Attachment> = emptyList()) {
    val ai=message.role!="user"
    val attachmentSuffix=if(!ai&&message.text.endsWith("]"))message.text.substringAfterLast("\n\n[Lampiran: ","").removeSuffix("]").takeIf{it.isNotBlank()} else null
    val visibleMessage=if(attachmentSuffix!=null)message.text.substringBeforeLast("\n\n[Lampiran: ") else message.text
    val displayText=if(message.model=="local-philosophy-quote")compactPhilosophyAttribution(visibleMessage) else if(ai)UnifiedContextEngine.visibleAssistantText(visibleMessage,streaming=message.incomplete) else visibleMessage
    val showActions=!initial && !message.id.startsWith("welcome") && (!message.incomplete||displayText.isNotBlank())
    val actions=if(showActions) buildList {
        if(ai&&onListen!=null)add(MessageContextAction(if(listening)"Stop" else "Listen",if(listening)"stop" else "speaker",onListen))
        if(onCopy!=null)add(MessageContextAction("Copy","copy",onCopy))
        if(onSelectText!=null&&displayText.isNotBlank())add(MessageContextAction("Select text","file-text",onSelectText))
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
        val identityPadding=13.dp
        val identityAvatar=13.dp
        val identityGap=6.dp
        val identityMinimum=if(ai)220.dp else singleLineIdentityWidth(
            accountName,contentWidth,aksaraResolvedTextStyle(11f,15f,550,AksaraUnifiedGlass.primary),
            horizontalPadding=identityPadding,avatar=identityAvatar,gap=identityGap,minimum=112.dp)
        val bubbleWidth=adaptiveMessageWidth(displayText,contentWidth,if(ai)26.dp else 30.dp,style,
            wide=studio||video||attachmentSuffix!=null,minimum=identityMinimum)
        Box(Modifier.fillMaxWidth(),contentAlignment=if(ai)Alignment.CenterStart else Alignment.CenterEnd) {
            AksaraGlassSurface(
                Modifier.width(bubbleWidth).testTagCompat("bubble")
                    .then(if(messageLongPress!=null)Modifier.aksaraMotionCombinedClick(onLongClickLabel="Message actions",onLongClick=messageLongPress,onClick={}) else Modifier),
                radius=22.dp,shape=chatBubbleShape(AksaraThemeState.experience),role=LiquidGlassRole.Bubble,
                border=if(highlighted)uiAccent().copy(alpha=.92f) else Color.Transparent,
                bubbleTint=if(ai)AksaraUnifiedGlass.assistantBubble else AksaraUnifiedGlass.userBubble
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
                    if(loveCredit!=null){
                        AksaraText(displayText.substringBeforeLast("\n\n"),Modifier.fillMaxWidth(),size=15f,line=23.85f,tracking=-.12f)
                        AksaraText(loveCredit,Modifier.fillMaxWidth(),size=12f,line=18f,color=AksaraUnifiedGlass.secondary,
                            textAlign=androidx.compose.ui.text.style.TextAlign.Right)
                    } else if(quoteFooter!=null){
                        AksaraText(displayText.substringBeforeLast("\n\n"),Modifier.fillMaxWidth(),size=15f,line=23.85f,tracking=-.12f)
                        NativeMarkdown(quoteFooter,Modifier.fillMaxWidth(),alignEnd=true,onMessageLongPress=messageLongPress)
                    } else if(displayText.isEmpty() && message.incomplete && !studio && !video) {
                        AksaraText("•••",Modifier.fillMaxWidth(),size=15f,line=23f,color=AksaraUnifiedGlass.primary)
                    } else if(!studio && !video && (message.id.startsWith("welcome")||message.provider=="aksara_local" && message.text.startsWith("Puisi Gaya Bebas\n") ||!markdownPresentationNeeded(displayText))) {
                        AksaraText(displayText,Modifier.fillMaxWidth(),size=15f,line=23.85f,tracking=-.12f)
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            if(message.text.isNotEmpty()) NativeMarkdown(displayText,Modifier.fillMaxWidth(),onMessageLongPress=messageLongPress)
                            if(studio) my.aksara.nativeapp.feature.studio.StudioChatImage(message.studioImageId!!)
                            if(video) AutonomousVideoCard(message.id,onAttachArtifact)
                        }
                    }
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
internal fun chatBubbleShape(experience:AksaraExperience):androidx.compose.ui.graphics.Shape =
    if(experience==AksaraExperience.SARA)CloudChatBubbleShape else RoundedCornerShape(22.dp)

/** Scalloped bubble outline within the existing content bounds. */
private val CloudChatBubbleShape=androidx.compose.foundation.shape.GenericShape { size, _ ->
    val w=size.width;val h=size.height
    val r=minOf(w*.18f,h*.32f,44f)
    val wave=minOf(r*.22f,7f)
    val span=(w-2*r).coerceAtLeast(0f)
    val count=(span/52f).toInt().coerceIn(1,24)
    val step=span/count
    moveTo(r,wave)
    repeat(count){i->quadraticBezierTo(r+(i+.5f)*step,-wave,r+(i+1)*step,wave)}
    quadraticBezierTo(w,0f,w,r)
    lineTo(w,h-r)
    quadraticBezierTo(w,h,w-r,h-wave)
    repeat(count){i->quadraticBezierTo(w-r-(i+.5f)*step,h+wave,w-r-(i+1)*step,h-wave)}
    quadraticBezierTo(0f,h,0f,h-r)
    lineTo(0f,r)
    quadraticBezierTo(0f,0f,r,wave)
    close()
}
/** Restored Aksara identity: a small circular avatar, independent of provider provenance. */
@Composable private fun AksaraBrandAvatar() {
    val shape=CircleShape
    Box(Modifier.size(13.dp).clip(shape)) {
        Image(painter=painterResource(if(AksaraThemeState.theme=="dark")R.drawable.aksara_logo_dark else R.drawable.aksara_icon_transparent),
            contentDescription=uiLabel("Aksara circular avatar","Avatar bulat Aksara"),modifier=Modifier.fillMaxSize(),
            contentScale=ContentScale.FillBounds)
    }
}
@Composable private fun NativeMarkdown(value:String,modifier:Modifier,alignEnd:Boolean=false,onMessageLongPress:(()->Unit)?=null) {
    if(LocalFluidityEnabled.current||chatMathCandidate(value)||value.contains("```")||value.contains("~~~")){FluidityMarkdown(value,modifier,size=15f,line=23.85f,color=AksaraUnifiedGlass.primary,alignEnd=alignEnd,onMessageLongPress=onMessageLongPress);return}
    val context=LocalContext.current
    val renderer=remember {Markwon.builder(context).usePlugin(TablePlugin.create(context)).build()}
    val resolvedColor=uiTextColor(AksaraUnifiedGlass.primary)
    val textColor=resolvedColor.toArgb()
    AndroidView(modifier=modifier,factory={ ctx -> android.widget.TextView(ctx).apply {
        setTextColor(textColor);textSize=15f
        typeface=ctx.resources.getFont(R.font.dm_sans);fontVariationSettings=AksaraVisualPolicy.nativeBodyAxes;includeFontPadding=false
        paint.isLinearText=true;paint.isSubpixelText=true
        setLineHeight((23.85f*resources.displayMetrics.scaledDensity).toInt());letterSpacing=AksaraVisualPolicy.trackingSp(15f)/15f;setPadding(0,0,0,0)
        setLinkTextColor(textColor)
        configureMarkdownMessageGesture(this,onMessageLongPress)
    }},update={ view ->
        view.setTextColor(textColor)
        view.setLinkTextColor(textColor)
        val shadow=AksaraTypography.adaptiveShadow(resolvedColor,view.resources.displayMetrics.density,wallpaper=AksaraThemeState.isDefault)
        if(shadow!=null)view.setShadowLayer(shadow.blurRadius,shadow.offset.x,shadow.offset.y,shadow.color.toArgb()) else view.setShadowLayer(0f,0f,0f,0)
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
    if(thumbnail!=null) Box(Modifier.size(width=96.dp,height=112.dp).clip(RoundedCornerShape(14.dp))){
        Image(thumbnail,contentDescription=attachment.name,modifier=Modifier.fillMaxSize(),contentScale=if(mime=="application/pdf")ContentScale.Fit else ContentScale.Crop)
        if(duration!=null)AksaraText(duration,Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha=.65f),RoundedCornerShape(6.dp)).padding(4.dp),size=10f,color=Color.White)
        Box(Modifier.align(Alignment.TopEnd).size(40.dp).background(Color.Black.copy(alpha=.55f),CircleShape).aksaraBouncyClick(onClick=onRemove).semantics{contentDescription=removeLabel},contentAlignment=Alignment.Center){AksaraIcon("trash",Modifier.size(18.dp),AksaraSemanticColour.error)}
    } else AksaraGlassSurface(Modifier.widthIn(max=220.dp),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
        Row(Modifier.padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            AksaraIcon(when{mime.startsWith("audio/")->"audio";mime.startsWith("video/")->"video";mime.startsWith("image/")->"attachment-gallery";else->"attachment-folder-open"},Modifier.size(23.dp),AksaraUnifiedGlass.primary)
            Column(Modifier.widthIn(max=130.dp)){AksaraText(attachment.name,size=12f,maxLines=2);if(duration!=null)AksaraText(duration,size=10f,color=AksaraUnifiedGlass.secondary)}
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
