package my.aksara.nativeapp.core.linux

import android.app.Application
import android.content.Context
import androidx.compose.foundation.*
import androidx.lifecycle.Lifecycle
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.nativeapp.feature.chat.LocalWorkspaceWallpaperBackdrop
import my.aksara.nativeapp.feature.chat.LocalWorkspaceSceneBackdrop
import my.aksara.nativeapp.feature.chat.LocalWorkspaceNavigation
import my.aksara.nativeapp.feature.chat.WorkspaceBottomNavigation
import my.aksara.nativeapp.feature.chat.WorkspaceDestination
import my.aksara.nativeapp.feature.chat.WorkspaceHeaderIcon
import my.aksara.nativeapp.feature.chat.WorkspaceHeaderRow
import my.aksara.nativeapp.feature.chat.WorkspaceIslandSlot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.view.TerminalView
import kotlinx.coroutines.*

@Composable
fun CortexPreviewScreen(onBack: () -> Unit, onDialogVisibilityChange: (Boolean) -> Unit, onEraseLocal:suspend()->Boolean={false}, privacyEnabled:Boolean=false) {
    val context = LocalContext.current
    val vm = remember { CortexSessionOwner.model(context.applicationContext as Application) }
    // Drafts may contain secrets: retain across tabs, not saved-instance-state/process death.
    val mainHistory=vm.mainHistory
    val navigation=LocalWorkspaceNavigation.current
    val requestedSlot=navigation?.requestedSlot
    LaunchedEffect(requestedSlot) {
        val target=when(requestedSlot){
            "ubuntu"->CortexSlot.MAIN
            "opencode"->CortexSlot.OPENCODE
            else->null
        }
        if(target!=null){vm.selectSlot(target);navigation?.consumeSlot()}
    }
    LaunchedEffect(vm.status){if(vm.status!="Ready"&&vm.selectedSlot!=CortexSlot.MAIN)vm.selectSlot(CortexSlot.MAIN)}
    val selectedSlot=vm.selectedSlot
    val mainSelected=selectedSlot==CortexSlot.MAIN
    val project=vm.ssh.selected
    // Registered projects (local ones are registered in the Terminal with aksara-workspace) once Ubuntu is ready.
    LaunchedEffect(vm.status){if(vm.status=="Ready")vm.ssh.refresh()}
    val nativeSelected=!mainSelected && (!vm.raw(selectedSlot)||project==null&&vm.session==null&&vm.rawActive(selectedSlot))
    val hasProjectTerminal=project!=null&&vm.hasProjectTerminal(selectedSlot,project)
    val projectTerminalVisible=hasProjectTerminal&&!vm.projectTerminalHidden(selectedSlot)
    val sshAuthentication=(project==null||projectTerminalVisible)&&vm.sshAuthenticating(selectedSlot)
    val input=if(project!=null)vm.ssh.draft(selectedSlot,vm.automaticEngineering) else if(vm.automaticEngineering)vm.automaticDraft else when(selectedSlot){CortexSlot.MAIN->vm.mainDraft;CortexSlot.OPENCODE->vm.openDraft}
    // The task view owns the surface only in Main Session; extra keys belong to the visible terminal.
    val taskSlot=if(project==null&&mainSelected)vm.lastTaskSlot else null
    val taskInFront=taskSlot!=null&&!vm.terminalInFront&&vm.taskViewAvailable()
    fun setInput(value:String){if(project!=null)vm.ssh.setDraft(selectedSlot,value,vm.automaticEngineering) else if(vm.automaticEngineering)vm.automaticDraft=value else when(selectedSlot){CortexSlot.MAIN->vm.mainDraft=value;CortexSlot.OPENCODE->vm.openDraft=value}}
    val inputPreferences=remember(context){context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE)}
    val savedFolder=rememberSaveable { mutableStateOf("") }
    val dialogs=remember(inputPreferences){CortexDialogState(inputPreferences,savedFolder)}
    with(dialogs) {
    var directoryRoute by remember{mutableStateOf(false)}
    LaunchedEffect(requestedSlot){
        if(requestedSlot?.startsWith("route:")==true){
            val route=requestedSlot.removePrefix("route:")
            if(isCortexHubPage(route)){openFromExplore(route);directoryRoute=true}
            navigation?.consumeSlot()
        }
    }
    LaunchedEffect(dialog,directoryRoute){if(directoryRoute&&dialog.isEmpty()){directoryRoute=false;navigation?.returnFromDirectory()}}
    LaunchedEffect(selectedSlot){vm.resetExtraModifiers()}
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    // The shared guest IPC file cannot prove which program originated it. Bind each one-shot
    // request to the current visible workspace, not a claimed guest PID or model authorization.
    val approvalOwner=remember(selectedSlot,vm.session,project,vm.activeCount){Any()}
    val latestApprovalOwner by rememberUpdatedState(approvalOwner)
    var nativeRequest by remember { mutableStateOf<CortexNativeCommandBridge.Pending?>(null) }
    fun rejectNative(reason:String){
        val pending=nativeRequest ?: return
        nativeRequest=null
        runCatching { CortexNativeCommandBridge.deny(pending,reason) }
    }
    DisposableEffect(approvalOwner,lifecycle){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_PAUSE||event==Lifecycle.Event.ON_STOP){
                rejectNative("Workspace left the foreground; retry from the terminal.")
                browserRequest=null
            }
        }
        lifecycle.addObserver(observer)
        onDispose{
            lifecycle.removeObserver(observer)
            rejectNative("Terminal workspace changed; retry.")
            browserRequest=null
        }
    }
    LaunchedEffect(browserRequest,approvalOwner){
        val requested=browserRequest ?: return@LaunchedEffect
        delay(45_000)
        if(browserRequest==requested)browserRequest=null
    }
    LaunchedEffect(vm.activeCount,lifecycle,approvalOwner) {
        while (vm.activeCount > 0) {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                val pending=nativeRequest
                if(pending!=null && !runCatching { CortexNativeCommandBridge.current(context,pending,approvalOwner,true) }.getOrDefault(false))
                    rejectNative("Guest request expired or workspace changed; retry.")
                if (nativeRequest==null && !open) {
                    val requestedBrowser=withContext(Dispatchers.IO) { runCatching { CortexPreviewRuntime.takeBrowserRequest(context) }.getOrNull() }
                    if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && latestApprovalOwner===approvalOwner){
                        browserRequest=requestedBrowser
                        if(requestedBrowser==null)nativeRequest=runCatching { CortexNativeCommandBridge.poll(context,approvalOwner) }.getOrNull()
                    }
                }
            }
            delay(500)
        }
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val flatTheme=aksaraFlatTheme()
    val modalFocus by aksaraModalFocusProgress(open||nativeRequest!=null)
    val dashboardScroll=androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val focusVisible=open || nativeRequest!=null || modalFocus>.001f
    LaunchedEffect(focusVisible){onDialogVisibilityChange(focusVisible)}
    LaunchedEffect(dialog,browserRequest,nativeRequest) {
        if (open || nativeRequest!=null) { vm.dismissTerminalKeyboard(); focus.clearFocus(force=true); keyboard?.hide() }
    }
    DisposableEffect(Unit) { onDispose { onDialogVisibilityChange(false) } }
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed()) { if(nativeRequest!=null) rejectNative("The owner cancelled this Android request.") else if(browserRequest!=null) browserRequest=null else if (dialog.isNotEmpty()) closeDialog() else onBack() }
    val rootBackdrop=LocalWorkspaceWallpaperBackdrop.current
    val backdrop = rootBackdrop ?: remember { HazeState() }
    val rootScene=LocalWorkspaceSceneBackdrop.current
    val localScene=remember { HazeState() }
    val scene = if(flatTheme) rootScene ?: localScene else backdrop
    val margins = aksaraDeviceMargins()
    val imeDensity=androidx.compose.ui.platform.LocalDensity.current
    val imeInsets=WindowInsets.ime
    val imeOpen by remember(imeInsets,imeDensity){derivedStateOf{imeInsets.getBottom(imeDensity)>0}}
    CompositionLocalProvider(LocalBackdrop provides backdrop, LocalGlassOutlineAccent provides null,LocalFluidityEnabled provides true,LocalFluidityIme provides imeOpen) {
    ProvideTextStyle(AksaraTypography.style(size=13f,line=18f,color=AksaraUnifiedGlass.primary).copy(fontFamily=FluidityTypography.body)) {
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize()) {
    if(rootBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(backdrop))
    Column(Modifier.fillMaxSize().then(if(flatTheme && focusVisible) Modifier.hazeSource(scene,zIndex=1f) else Modifier).aksaraModalForeground(focusVisible && !flatTheme).imePadding().safeDrawingPadding().padding(horizontal=margins.horizontal)
        .padding(top=margins.top,bottom=margins.bottom),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        WorkspaceHeaderRow {
            WorkspaceHeaderIcon("menu","Dashboard",{vm.dismissTerminalKeyboard();focus.clearFocus();keyboard?.hide();AksaraFeedback.play(context,AksaraSound.DASHBOARD);openFromHeader(CortexDialogState.DASHBOARD)})
            Spacer(Modifier.weight(1f))
            WorkspaceHeaderIcon("settings","Settings",{vm.dismissTerminalKeyboard();focus.clearFocus();keyboard?.hide();navigation?.fromDirectory(WorkspaceDestination.CODE,"settings")})
        }
        WorkspaceIslandSlot(true)
        // Clean Workspace: the terminal and agent output sit directly on the shared wallpaper (same treatment and
        // dimming as Main Chat), with Main Chat's horizontal content inset. No panel, border, tint or shadow.
        Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize().padding(horizontal=13.dp,vertical=4.dp)) {
            if((project==null && !mainSelected && vm.raw(selectedSlot)) || hasProjectTerminal) {
                Row(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(project==null && !mainSelected && vm.raw(selectedSlot)) {
                        Text(uiLabel("Native UI","UI Native"),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp,modifier=Modifier.clickable{vm.showNative(selectedSlot)}.padding(6.dp))
                        if(vm.rawActive(selectedSlot)) Text(uiLabel("Stop","Henti"),color=AksaraSemanticColour.error,fontSize=11.sp,modifier=Modifier.clickable{vm.stopRaw(selectedSlot)}.padding(6.dp))
                        else Text(uiLabel("Relaunch","Lancarkan Semula"),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp,modifier=Modifier.clickable{vm.launchAgent(selectedSlot)}.padding(6.dp))
                    }
                    if(hasProjectTerminal)AgentButton(
                        if(projectTerminalVisible)uiLabel("Tasks","Tugasan") else uiLabel("Terminal","Terminal"),
                        !vm.ssh.taskLocked
                    ){vm.toggleProjectTerminal(selectedSlot)}
                }
            }
            if(project!=null&&!projectTerminalVisible){
                CortexSshConversation(vm.ssh,selectedSlot,vm.automaticEngineering,Modifier.weight(1f).fillMaxWidth(),
                    onProjectFiles={dialog="Project Files"},
                    onTerminal={
                        if(hasProjectTerminal)vm.toggleProjectTerminal(selectedSlot)
                        else if(!vm.openSshTerminal(project,"shell"))vm.ssh.report("No project terminal slot available.")
                    },
                    onInteractiveAgent={if(!vm.openSshTerminal(project,"agent"))vm.ssh.report("No interactive agent slot available.")},
                    onMcp={dialog="MCP Plugins"},
                    ready=vm::sshReady)
            } else if (!projectTerminalVisible && nativeSelected) {
                CortexNativeAgentPanel(selectedSlot,vm,Modifier.weight(1f).fillMaxWidth(),onArtifacts={folder->storageFolder=folder;dialog="Storage"},onMessageMenu={selectedMessage=it;dialog="Message Actions"})
            } else if (!mainSelected && vm.session==null) {
                CortexAgentSlotPreview(selectedSlot,vm.slotStatus(selectedSlot),vm.agentMessage(selectedSlot),Modifier.weight(1f).fillMaxWidth()){vm.launchAgent(selectedSlot)}
            } else if (vm.session != null) {
                vm.projectTerminal(selectedSlot)?.let{label->
                    Text(label,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp,maxLines=2)
                }
                val terminalTheme=AksaraThemeState.theme
                // Same global ordinary text resolver as Compose; capture both
                // the swatch and wallpaper signature as observable UI inputs.
                val terminalAppearance=CortexTerminalPalette.appearance(
                    terminalTheme,uiTextColor(AksaraThemeState.foreground).toArgb(),AksaraThemeState.wallpaperLuminance
                )
                if(taskSlot!=null&&!taskInFront&&vm.taskViewAvailable())CortexTaskReturn(vm.nativeAgents.isBusy(taskSlot),vm::showTaskView)
                // One workspace: the task (approval, run, review) has the whole surface while it is in front. The shell
                // session, its jobs and output live in the session, not in this view, and return unchanged.
                if(taskInFront&&taskSlot!=null)CortexNativeAgentPanel(taskSlot,vm,Modifier.weight(1f).fillMaxWidth(),onArtifacts={folder->storageFolder=folder;dialog="Storage"},onMessageMenu={selectedMessage=it;dialog="Message Actions"},onTerminal=vm::showTerminalView)
                else AndroidView(factory={ ctx -> TerminalView(ctx,null).apply {
                    CortexTerminalStyle.apply(this,terminalTheme)
                    isFocusable=true; isFocusableInTouchMode=true
                    vm.attach(this,terminalAppearance)
                } }, update={ CortexTerminalStyle.applyShadow(it,terminalTheme); vm.attach(it,terminalAppearance) }, onRelease={ vm.detach(it) }, modifier=Modifier.weight(1f).fillMaxWidth())
            } else {
                Column(Modifier.weight(1f).padding(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(vm.status in setOf("Setup","Installing")||vm.install?.failed==true) {
                        CortexInitialization(vm.status,vm.install,vm.installIssue,Modifier.weight(1f),onAgree={vm.submit("agree")},onRetry={vm.retryInstall()},onCancel={vm.cancelInstall()})
                    } else {
                        Text("Cortex Engine · " + vm.status,color=uiTextColor(AksaraUnifiedGlass.primary),fontFamily=FluidityTypography.heading,fontSize=14.sp)
                        Text(vm.detail,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=13.sp,modifier=Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()))
                        // Stopping ends the session and its command bar, so the way back is here.
                        if(vm.status=="Stopped"&&!vm.busy) CortexModalAction(uiLabel("Start Cortex","Mulakan Cortex"),"terminal"){vm.checkRuntime()}
                        if(vm.status=="Error") TextButton(onClick={vm.checkRuntime()}) { Text(uiLabel("Try Again","Cuba Lagi"),color=uiTextColor(AksaraUnifiedGlass.primary)) }
                    }
                }
            }
        }
        }
        // Outside the terminal's box: extra keys, notice and composer are the dock below it.
        if((project==null||projectTerminalVisible) && extraKeys && !nativeSelected && !taskInFront && vm.session?.isRunning==true) CortexExtraKeys(vm)
        if(!sshAuthentication&&!projectTerminalVisible)CortexComposerNotice(vm,input){setInput("")}
        if(sshAuthentication)Text(uiLabel("Authenticate directly in the terminal. Then verify your connection in Explore Cortex.","Sahkan log masuk terus dalam terminal. Kemudian semak sambungan di Explore Cortex."),color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=11.sp)
        else if(!projectTerminalVisible&&(project!=null||vm.session!=null||vm.status=="Ready")) CortexCommandBar(
            value=input,
            enabled=if(project!=null)vm.ssh.canReview(selectedSlot,input,vm.automaticEngineering,vm::sshReady) else (!vm.busy && (mainSelected || if(nativeSelected) vm.canRequestEngineering(input) else vm.session?.isRunning==true)),
            placeholder=if(project!=null) project.name else if(mainSelected) uiLabel("Command, or describe a task…","Arahan, atau terangkan tugasan…") else if(nativeSelected&&vm.automaticEngineering) "Describe Your Task…" else if(nativeSelected) if(selectedSlot==CortexSlot.OPENCODE) "Describe Your Coding Task…" else "Describe Your Task…" else "Agent Command…",
            syntaxHighlight=project==null&&mainSelected,
            adaptive=project!=null||nativeSelected,
            suggestion=if(project==null&&mainSelected&&input.isNotBlank())mainHistory.lastOrNull{it.startsWith(input)&&it.length>input.length}.orEmpty() else "",
            onValueChange={vm.composer.dropInterpretation();setInput(it)},
            onPaste={clipboardItems=vm.clipboard().map { item -> item.filter { it == '\n' || it == '\t' || !Character.isISOControl(it) } }.filter(String::isNotBlank);dialog="Smart Clipboard"},
            onEnter={val value=input;if(project!=null){vm.ssh.review(selectedSlot,value,vm.automaticEngineering,vm::sshReady)}else if(nativeSelected){if(vm.requestEngineering(value))setInput("")}else if(project==null&&mainSelected&&vm.composer.routeComposer(value)){setInput("")}else if(project==null&&mainSelected&&vm.composer.composerHeld){}else{if(mainSelected&&vm.session?.isRunning==true&&value.matches(Regex("(?:ls|cd|pwd|git status|git log|df|free|uname|python3 --version|node --version|pnpm --version|aksara-doctor)(?:[ \\t][a-zA-Z0-9._/ -]*)?"))){mainHistory.remove(value);mainHistory.add(value);if(mainHistory.size>50)mainHistory.removeAt(0)};setInput("");vm.showTerminalView();vm.submit(value)}},
            onInterrupt={if(project!=null)vm.ssh.cancel() else vm.interrupt()},
            canInterrupt=if(project!=null)vm.ssh.running else if(nativeSelected) vm.nativeAgents.isBusy(selectedSlot) else if(taskInFront)vm.nativeAgents.isBusy(taskSlot!!) else vm.session?.isRunning==true,
            // Composer text is submitted as a whole line; terminal modifiers never carry over into it.
            onFocused=vm::resetExtraModifiers
        )
        if(!imeOpen)WorkspaceBottomNavigation(WorkspaceDestination.CODE)
    }
    }
    val focused=AksaraModalFocusLayer(scene,modalFocus,Modifier.fillMaxSize())
    val workspaceFocus=my.aksara.nativeapp.feature.chat.LocalWorkspaceVisibleFocus.current
    SideEffect { workspaceFocus?.value=focused }
    DisposableEffect(workspaceFocus) { onDispose { workspaceFocus?.value=null } }
    CompositionLocalProvider(LocalBackdrop provides scene,LocalFluidityBackProgress provides backProgress,LocalFocusedGlassBackdrop provides focused) {
    val pendingNative=nativeRequest
    if(pendingNative!=null) {
        CortexNativeApprovalDialog(pendingNative,
            onDeny={rejectNative("The owner declined this Android request.")},
            onApprove={
                // A stale callback cannot admit another request or approve after switching terminal.
                if(nativeRequest===pendingNative){
                    nativeRequest=null
                    val foreground=lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)&&vm.activeCount>0
                    runCatching { CortexNativeCommandBridge.approve(context,pendingNative,latestApprovalOwner,foreground) }
                        .onFailure { runCatching { CortexNativeCommandBridge.deny(pendingNative,"Android request failed.") } }
                }
            })
    } else CortexDialogs(vm,dashboardScroll,::setInput,onEraseLocal,privacyEnabled)
    }
    }
    }
    }
    }
}

@Composable
private fun CortexAgentSlotPreview(slot:CortexSlot,status:String,message:String,modifier:Modifier=Modifier,onLaunch:()->Unit) {
    Box(modifier,contentAlignment=Alignment.Center) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            AksaraIcon(slot.icon,Modifier.size(42.dp),AksaraUnifiedGlass.primary,navigationInk=true)
            Text(slot.label,color=uiTextColor(AksaraUnifiedGlass.primary),fontSize=18.sp,fontFamily=FluidityTypography.heading)
            Text(status,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=12.sp)
            Text(message,color=uiTextColor(AksaraUnifiedGlass.secondary),fontSize=11.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            CortexModalAction("Launch "+slot.label,slot.icon,onLaunch)
        }
    }
}
