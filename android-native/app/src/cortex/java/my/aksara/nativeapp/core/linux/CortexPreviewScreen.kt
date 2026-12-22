package my.aksara.nativeapp.core.linux

import my.aksara.nativeapp.feature.chat.aksaraGlobalSelectionRow

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.sin
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import my.aksara.nativeapp.R
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.nativeapp.feature.chat.AdaptiveComposerLayout
import my.aksara.nativeapp.feature.chat.AksaraComposerPlaceholder
import my.aksara.nativeapp.feature.chat.AksaraSendGlyph
import my.aksara.nativeapp.feature.chat.LocalWorkspaceWallpaperBackdrop
import my.aksara.nativeapp.feature.chat.LocalWorkspaceSceneBackdrop
import my.aksara.nativeapp.feature.chat.LocalWorkspaceNavigation
import my.aksara.nativeapp.feature.chat.AksaraWorkspaceSwitch
import my.aksara.nativeapp.feature.chat.WorkspaceHeaderIcon
import my.aksara.nativeapp.feature.chat.WorkspaceHeaderRow
import my.aksara.nativeapp.feature.chat.WorkspaceIslandSlot
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraModalStyle
import my.aksara.nativeapp.feature.chat.AksaraSettingsCluster
import my.aksara.nativeapp.feature.chat.AksaraSettingsRow
import my.aksara.nativeapp.feature.chat.AksaraReportIssuePage
import my.aksara.nativeapp.feature.chat.LocalAccountSettings
import my.aksara.nativeapp.feature.chat.AksaraRuntimeJournal
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
import my.aksara.nativeapp.feature.chat.EngineeringRoutePolicy
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import my.aksara.nativeapp.feature.chat.AksaraRuntimeService
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import java.io.File

private val red get() = AksaraThemeState.foreground
private val gold get() = AksaraUnifiedGlass.primary
private val pale get() = AksaraUnifiedGlass.primary
private val muted get() = AksaraUnifiedGlass.secondary
private val green get() = AksaraUnifiedGlass.ready
private val glassEdge get() = AksaraUnifiedGlass.edge
// Dialog surface uses shared AksaraGlassModal / DialogGradient from Main Chat.
private val shape = RoundedCornerShape(16.dp)
private const val MAX_CORTEX_SESSIONS = 3
internal enum class CortexSlot(val label:String,val icon:String,val purpose:String) {
    MAIN("Main Session","terminal","Ubuntu · Git · Developer Toolkit"),
    OPENCODE("OpenCode","opencode","Agentic coding · Debugging · Project development"),
    HERMES("Hermes Agent","hermes-agent","Autonomous tasks · Tools · Workflow");

    // Navigation alias only. Terminal/session identity remains "Main Session".
    val navigationLabel:String get()=if(this==MAIN)"Ubuntu" else label
}

private object CortexSessionOwner {
    private val store = ViewModelStore()
    fun model(app: Application): CortexPreviewViewModel =
        ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[CortexPreviewViewModel::class.java]
}

class CortexPreviewViewModel(app: Application) : AndroidViewModel(app), TerminalSessionClient, TerminalViewClient {
    var status by mutableStateOf("Checking")
        private set
    /** Installer lifecycle (stages, measured progress, rate, estimate); null when no installation ran. */
    internal var install by mutableStateOf<CortexInstallTracker.View?>(null)
        private set
    /** Why the last installation is not healthy (failure or Doctor findings); empty when it is. */
    var installIssue by mutableStateOf("")
        private set
    var readySince by mutableLongStateOf(0L)
        private set
    var developerOverlayReady by mutableStateOf<Boolean?>(null)
        private set
    var detail by mutableStateOf("Menyemak Cortex ARM64…")
        private set
    // Fixed identities: each slot owns its own lazily launched PTY.
    private val sessions = mutableStateMapOf<CortexSlot,TerminalSession>()
    // Keep command drafts in memory only across workspace switches, never in saved-instance state.
    internal var mainDraft by mutableStateOf("")
    internal var openDraft by mutableStateOf("")
    internal var hermesDraft by mutableStateOf("")
    internal var automaticDraft by mutableStateOf("")
    internal var automaticEngineering by mutableStateOf(false)
        private set
    internal val mainHistory=mutableStateListOf<String>()
    internal var selectedSlot by mutableStateOf(CortexSlot.MAIN)
        private set
    val session: TerminalSession? get() = sessions[selectedSlot]?.takeIf {
        val project=projectTerminals[selectedSlot]
        ssh.selected?.let { target->project?.target==target&&!projectTerminalHidden(selectedSlot) } ?: (project?.sshScoped!=true)
    }
    var activeCount by mutableIntStateOf(0)
        private set
    private val installedAgents=mutableStateMapOf<CortexSlot,String>()
    private val agentExit=mutableStateMapOf<CortexSlot,Int>()
    private val agentErrors=mutableStateMapOf<CortexSlot,String>()
    internal val nativeAgents=CortexNativeAgentController(app,viewModelScope){ publishSessions() }
    internal val ssh=CortexSshManager(app,viewModelScope,nativeAgents)
    private val rawSlots=mutableStateMapOf<CortexSlot,Boolean>()
    private val rawOperations=mutableMapOf<CortexSlot,String>()
    private data class ProjectTerminal(val target:CortexProject,val sshScoped:Boolean)
    private val projectTerminals=mutableStateMapOf<CortexSlot,ProjectTerminal>()
    private val hiddenProjectTerminals=mutableStateMapOf<CortexSlot,Boolean>()
    private val sshMasters=mutableStateMapOf<CortexSlot,String>()
    internal fun sshMasterActive(target:CortexProject)=sshMasters.any{(slot,revision)->revision==target.revision&&rawActive(slot)}
    internal fun sshAuthenticating(slot:CortexSlot)=sshMasters[slot]!=null&&rawActive(slot)
    internal fun disconnectSsh(target:CortexProject){
        if(ssh.taskLocked)return
        ssh.invalidate(target.revision)
        sshMasters.filterValues{it==target.revision}.keys.toList().forEach{stopRaw(it)}
    }
    internal fun projectTerminal(slot:CortexSlot)=projectTerminals[slot]?.target?.label
    internal fun hasProjectTerminal(slot:CortexSlot,target:CortexProject)=projectTerminals[slot]?.target==target&&sessions[slot]!=null
    internal fun projectTerminalHidden(slot:CortexSlot)=hiddenProjectTerminals[slot]==true
    internal fun toggleProjectTerminal(slot:CortexSlot){
        if(projectTerminals[slot]?.target!=ssh.selected||ssh.taskLocked)return
        dismissTerminalKeyboard()
        if(projectTerminalHidden(slot))hiddenProjectTerminals.remove(slot)
        else hiddenProjectTerminals[slot]=true
    }
    internal fun raw(slot:CortexSlot)=rawSlots[slot]==true
    internal fun rawActive(slot:CortexSlot)=sessions[slot]?.isRunning==true
    internal fun showRaw(slot:CortexSlot,operation:String="run") {
        if(nativeAgents.isBusy(slot)||nativeAgents.queueRunning(slot))return
        if(slot==CortexSlot.HERMES&&operation in setOf("provider","antigravity"))return
        if(operation in setOf("provider","setup","update","repair","install","execution-policy","antigravity"))nativeAgents.invalidateVerification(slot)
        rawSlots[slot]=true
        if(!rawActive(slot)) launchAgent(slot,operation)
    }
    internal fun showNative(slot:CortexSlot){
        // Release the agent session lock before returning to native headless execution.
        if(rawActive(slot)) stopRaw(slot)
        rawSlots[slot]=false
    }
    internal fun stopRaw(slot:CortexSlot){sessions[slot]?.finishIfRunning()}
    internal fun agentUsable(slot:CortexSlot)=installedAgents[slot] in setOf("Installed","Verified","Setup Required")
    internal fun readyForNativeRun(slot:CortexSlot):Boolean = nativeAgents.historyReady(slot)&&(installedAgents[slot] in setOf("Installed","Verified")||installedAgents[slot]=="Setup Required"&&nativeAgents.hasNativeProvider(slot))
    internal fun requestNative(slot:CortexSlot,operation:String,prompt:String="",directory:String=""):Boolean {
        if(slot==CortexSlot.MAIN||status!="Ready"||busy||rawActive(slot)||agentLaunchJob?.isActive==true)return false
        if(operation=="run"&&!readyForNativeRun(slot))return false
        return nativeAgents.request(slot,operation,prompt,directory=directory)
    }
    internal fun installNative(slot:CortexSlot) {
        if(requestNative(slot,"install"))confirmNative(slot)
    }
    internal fun confirmNative(slot:CortexSlot) {
        if(status!="Ready"||busy||rawActive(slot)||agentLaunchJob?.isActive==true)return
        nativeAgents.confirm(slot){refreshAgents()}
    }
    internal fun startNativeQueue(slot:CortexSlot,input:String?):Boolean =
        nativeAgents.startQueue(slot,input,{
            status=="Ready"&&!busy&&!rawActive(slot)&&agentLaunchJob?.isActive!=true&&readyForNativeRun(slot)
        }){refreshAgents()}
    internal fun refreshNative(){refreshAgents()}
    internal fun slotStatus(slot:CortexSlot):String = when {
        nativeAgents.isBusy(slot) -> if(nativeAgents.state(slot).operation=="install") "Installing" else "Active"
        sessions[slot]?.isRunning==true -> "Active"
        slot!=CortexSlot.MAIN && agentUsable(slot) && nativeAgents.isOnline(slot) -> "Online"
        slot!=CortexSlot.MAIN && agentUsable(slot) && nativeAgents.state(slot).status=="Failed" -> "Error"
        slot!=CortexSlot.MAIN -> installedAgents[slot]?.let{if(it=="Verified") "Installed" else it} ?: "Checking"
        status=="Ready" -> "Standby"
        else -> status
    }
    private var runtimeJob: Job? = null
    private var refreshPending = false
    private var agentLaunchJob: Job? = null
    private var agentRefreshJob: Job? = null
    private fun agentId(slot:CortexSlot)=if(slot==CortexSlot.OPENCODE) "opencode" else "hermes"
    private fun refreshAgents() {
        if (agentRefreshJob?.isActive == true) { refreshPending = true; return }
        agentRefreshJob = viewModelScope.launch {
            val app=getApplication<Application>()
            val snapshot=kotlinx.coroutines.runInterruptible(Dispatchers.IO){CortexAgentRuntime.healthSnapshot(app)}
            val found=CortexSlot.entries.filter{it!=CortexSlot.MAIN}.associateWith{snapshot.getValue(agentId(it))}
            installedAgents.putAll(found)
            agentRefreshJob = null
            if (refreshPending) { refreshPending = false; refreshAgents() }
        }
    }
    private var runtimeBusy by mutableStateOf(false)
    var busy:Boolean
        get()=runtimeBusy
        private set(value){
            runtimeBusy=value
            my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("cortex.agent.ubuntu",if(value)"checking" else "idle")
        }
    private var terminal: TerminalView? = null
    /** Extra-key Ctrl/Alt: one-shot, consumed by the next key or character the terminal receives. */
    private val modifiers=TerminalModifierLatch()
    val extraCtrl get()=modifiers.ctrl
    val extraAlt get()=modifiers.alt
    fun resetExtraModifiers()=modifiers.release()
    fun showTerminalKeyboard() {
        val view=terminal ?: return
        view.requestFocus()
        view.post {
            if (terminal === view && view.isAttachedToWindow) {
                val manager=getApplication<Application>().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                manager.showSoftInput(view,0)
            }
        }
    }
    fun extraKey(label:String) {
        if(session?.isRunning!=true)return
        if(label=="Keyboard"){showTerminalKeyboard();return}
        if(label=="Ctrl"||label=="Alt"){
            if(label=="Ctrl")modifiers.toggleCtrl() else modifiers.toggleAlt()
            // The modified key is typed next: it must reach the terminal, never the composer.
            if(modifiers.engaged)showTerminalKeyboard()
            return
        }
        val view=terminal?:return
        val code=TerminalExtraKeys.keyCode(label)?:return
        // The latched modifiers belong to this key: taken (and released) before it is delivered.
        TerminalExtraKeys.dispatch(view,code,modifiers.takeMeta())
    }
    // Metadata only: never persist commands, transcript, credentials or replay an agent.
    private val sessionJournal = app.getSharedPreferences("cortex_session_lifecycle", Context.MODE_PRIVATE)
    private val interruptedSlots = sessionJournal.getStringSet("active_slots",emptySet()).orEmpty().toSet()
    private var journalSlots: Set<String> = interruptedSlots
    init {
        for (slot in CortexSlot.entries) {
            if (slot != CortexSlot.MAIN && slot.name in interruptedSlots) {
                agentErrors[slot] = "Proses Android sebelumnya terhenti. Launch semula secara manual; tiada tugasan diulang automatik."
            }
        }
        if (interruptedSlots.isNotEmpty()) {
            sessionJournal.edit().remove("active_slots").apply()
            journalSlots = emptySet()
        }
        AksaraRuntimeService.stopTerminal = { stopSession() }
        checkRuntime()
    }

    private fun publishSessions() {
        val activeSlots = (sessions.filterValues { it.isRunning }.keys + nativeAgents.activeSlots()).map { it.name }.toSet()
        activeCount = activeSlots.size
        if (activeSlots != journalSlots) {
            journalSlots = activeSlots
            sessionJournal.edit().putStringSet("active_slots",activeSlots).apply()
        }
        AksaraRuntimeService.updateTerminalCount(activeCount)
    }

    private fun stopSession() {
        dropInterpretation()
        nativeAgents.cancelAll()
        ssh.dismiss()
        ssh.invalidateAll()
        sshMasters.clear()
        projectTerminals.keys.forEach {
            rawSlots.remove(it)
            rawOperations.remove(it)
        }
        projectTerminals.clear()
        hiddenProjectTerminals.clear()
        // A running installation is cancelled; it stays busy until its worker has actually stopped, so nothing
        // can start a second installation over it in the meantime. Its own cleanup clears the flag.
        val installing = status == "Installing" && runtimeJob?.isActive == true
        runtimeJob?.cancel()
        agentLaunchJob?.cancel()
        agentRefreshJob?.cancel()
        agentRefreshJob=null
        refreshPending=false
        agentLaunchJob=null
        runtimeJob = null
        busy = installing
        val closing = sessions.values.toList()
        sessions.clear()
        closing.forEach { it.finishIfRunning() }
        terminal = null
        status = "Stopped"
        readySince = 0L
        detail = "Runtime dihentikan. Tekan Enter di Main Session untuk memulakan semula."
        publishSessions()
    }

    internal fun selectSlot(slot:CortexSlot) {
        if(ssh.taskLocked || (slot!=CortexSlot.MAIN&&status!="Ready"))return
        if(selectedSlot!=slot)dismissTerminalKeyboard()
        automaticEngineering=false
        selectedSlot = slot
        if(slot!=CortexSlot.MAIN&&ssh.selected==null) refreshAgents()
        session?.let { next ->
            terminal?.let { if(it.currentSession !== next) it.attachSession(next) }
        }
        publishSessions()
    }

    // Automatic is a route choice, not a new agent, session store or execution owner.
    internal fun selectAutomaticEngineering(){
        if(ssh.taskLocked||status!="Ready")return
        if(ssh.selected!=null){
            val slot=CortexSlot.entries.firstOrNull{it!=CortexSlot.MAIN&&!rawActive(it)}?:return
            selectSlot(slot)
            automaticEngineering=true
            return
        }
        val candidate=selectedSlot.takeIf{it!=CortexSlot.MAIN&&!raw(it)}
            ?:listOf(CortexSlot.OPENCODE,CortexSlot.HERMES).firstOrNull{!raw(it)&&readyForNativeRun(it)}
            ?:listOf(CortexSlot.OPENCODE,CortexSlot.HERMES).firstOrNull{!raw(it)}
            ?:return
        selectSlot(candidate)
        automaticEngineering=true
    }
    /** The engineering agent whose task is shown inside the Terminal workspace. Tasks run on the same
     * native agent state as before; the Terminal never changes slot to host them. */
    internal var lastTaskSlot by mutableStateOf<CortexSlot?>(null)
        private set
    /** The one workspace shows either the task or the live shell; the other keeps running untouched behind it. */
    internal var terminalInFront by mutableStateOf(true)
        private set
    internal fun showTerminalView(){terminalInFront=true}
    internal fun showTaskView(){if(lastTaskSlot!=null){dismissTerminalKeyboard();terminalInFront=false}}
    /** The task view has something to show: a request to approve, a run, or its reply. */
    internal fun taskViewAvailable():Boolean=lastTaskSlot?.let{slot->
        val state=nativeAgents.state(slot)
        nativeAgents.isBusy(slot)||nativeAgents.queueRunning(slot)||state.pending!=null||state.approval!=null||state.prompt.isNotEmpty()||state.answer.isNotEmpty()
    }==true
    internal fun canSubmitTask(prompt:String):Boolean=selectedSlot==CortexSlot.MAIN&&ssh.selected==null&&prompt.isNotBlank()&&automaticRoute(prompt)!=null
    /** [directory] is the Terminal's resolved working directory: the task runs there, not in a default workspace. */
    internal fun submitTask(prompt:String,directory:String=""):Boolean{
        if(!canSubmitTask(prompt))return false
        val target=automaticRoute(prompt)?:return false
        if(!requestNative(target,"run",prompt,directory))return false
        lastTaskSlot=target
        showTaskView()
        return true
    }
    /** Who owns the Terminal at this moment, from the shell's own report and the kernel. */
    private class ShellView(val root:java.io.File,val state:CortexComposerRoute.ShellState?,val shellPid:Int)
    private fun shellView(terminal:TerminalSession):ShellView{
        val root=org.cortex.terminal.runtime.Environment.getCortexRoot(getApplication()).canonicalFile
        val report=CortexComposerRoute.readState(root)
        if(report?.idle==true)lastIdleShell=report
        val alive={pid:Int->java.io.File("/proc/$pid").exists()}
        val pid=CortexComposerRoute.liveShellPid(report,lastIdleShell,terminal.pid,alive)
        val owns=CortexComposerRoute.shellOwnsTerminal(java.io.File("/proc"),terminal.pid,pid)
        return ShellView(root,CortexComposerRoute.effectiveState(report,lastIdleShell,owns,alive),pid)
    }
    private fun composerTerminal():TerminalSession? = session?.takeIf{selectedSlot==CortexSlot.MAIN&&ssh.selected==null&&it.isRunning}
    /**
     * One input for the Terminal. A line the idle shell could not start (see [CortexComposerRoute]) is a task:
     * it runs on the engineering agents in the environment the Terminal is in (a registered local project when
     * the shell's working directory is inside it, otherwise the shell's directory). Returns false when the line is
     * shell input, or when it is held ([composerHeld]) because nothing here can tell yet.
     * [asTask] is the answer when the text could be either; it still never overrides a running program.
     */
    internal fun routeComposer(line:String,asTask:Boolean=false):Boolean{
        // Enter again on a line that is still being looked up does not start a second lookup.
        if(!asTask&&interpretation?.isActive==true&&interpretedLine==line)return false
        dropInterpretation()
        val view=shellView(composerTerminal()?:return false)
        val root=view.root;val state=view.state
        val decision=CortexComposerRoute.route(line,state,true,exists(view)){CortexComposerRoute.onGuestPath(root,it)}
        if(decision.target==CortexComposerRoute.Target.SHELL&&!(asTask&&state?.idle==true))return false
        if(decision.target==CortexComposerRoute.Target.ASK&&!asTask){
            if(line.trim() !in confirmedCommands)interpret(line,state?.cwd,decision)
            return false
        }
        if(line.length>CortexNativeAgentController.MAX_PROMPT){composerNotice=ComposerHold.TOO_LONG;return false}
        // From here the line is not something the shell can start: it never falls through to Bash.
        val local=state?.cwd?.let{cwd->ssh.profiles.firstOrNull{!it.remote&&CortexComposerRoute.within(cwd,CortexComposerRoute.localPath(it.label))}}
        if(status=="Ready"&&local!=null&&!ssh.taskLocked){
            ssh.select(local)
            automaticEngineering=true
            ssh.review(selectedSlot,line,true,::sshReady)
            return true
        }
        // The task runs in the directory the shell is actually in (kernel cwd, else the shell's own report).
        val place=CortexWorkingDirectory.resolve(java.io.File("/proc"),view.shellPid,root,state?.cwd,
            CortexAgentRuntime.rootAliases(getApplication()))
        if(place is CortexWorkingDirectory.Result.Unavailable){
            directoryIssue=place
            composerNotice=ComposerHold.DIRECTORY_UNAVAILABLE
            return false
        }
        val directory=(place as CortexWorkingDirectory.Result.Ready).host.path
        if(status=="Ready"&&submitTask(line,directory))return true
        composerNotice=if(lastTaskSlot?.let{nativeAgents.isBusy(it)||nativeAgents.queueRunning(it)}==true||nativeAgents.activeSlots().isNotEmpty())
            ComposerHold.TASK_RUNNING else ComposerHold.AGENT_NOT_READY
        return false
    }
    private fun exists(view:ShellView):(String)->Boolean{
        val folder by lazy{view.state?.cwd?.let{CortexWorkingDirectory.fromGuest(view.root,it,CortexAgentRuntime.rootAliases(getApplication()))} as? CortexWorkingDirectory.Result.Ready}
        return {word->folder?.let{java.nio.file.Files.exists(java.io.File(it.host,word).toPath(),java.nio.file.LinkOption.NOFOLLOW_LINKS)}==true}
    }
    private var interpretation:Job?=null
    private var interpretedLine=""
    /** The user's own "Run in Terminal" answers in this session; the same line is not asked about twice. */
    private val confirmedCommands=LinkedHashSet<String>()
    /** The selected AI provider is reading the held line; the user can answer first. */
    internal var interpreting by mutableStateOf(false)
        private set
    /** The composer keeps its text: it is being looked up, or the notice explains why nothing ran. */
    internal val composerHeld:Boolean get()=composerNotice!=null||interpretation?.isActive==true
    /** Editing, answering, interrupting or closing the Terminal ends a pending interpretation. */
    internal fun dropInterpretation(){interpretation?.cancel();interpretation=null;interpreting=false;composerNotice=null}
    /**
     * Settles a line local syntax cannot: first the programs named on it (their completion, no network), then one
     * request to the selected AI provider with the choice already on screen. Without a clear answer the user decides.
     */
    private fun interpret(line:String,cwd:String?,decision:CortexComposerRoute.Decision){
        val app=getApplication<Application>()
        interpretedLine=line
        interpretation=viewModelScope.launch{
            val target=CortexComposerRoute.resolve(decision,
                known={if(cwd==null)emptySet() else CortexCommandEvidence.known(app,cwd,it)},
                held={composerNotice=ComposerHold.SHELL_OR_TASK;interpreting=CortexIntentReader.available(app,line)},
                provider={if(interpreting&&mainDraft==line)CortexIntentReader.read(app,line,it) else null})
            interpreting=false
            // The text, the workspace and the shell must still be what the answer was about.
            if(mainDraft!=line||composerTerminal()==null)return@launch
            interpretation=null
            when(target){
                CortexComposerRoute.Target.SHELL->if(shellView(composerTerminal()?:return@launch).state?.idle==true)runComposerLine(line)
                    else composerNotice=ComposerHold.SHELL_OR_TASK
                CortexComposerRoute.Target.TASK->if(routeComposer(line,asTask=true))mainDraft="" else if(composerNotice==null)composerNotice=ComposerHold.SHELL_OR_TASK
                CortexComposerRoute.Target.ASK->Unit
            }
        }
    }
    private fun runComposerLine(line:String){composerNotice=null;mainDraft="";showTerminalView();submit(line)}
    /** The user's answer "Run in Terminal". */
    internal fun confirmCommand(line:String){
        dropInterpretation()
        confirmedCommands+=line.trim()
        if(confirmedCommands.size>200)confirmedCommands.remove(confirmedCommands.first())
        runComposerLine(line)
    }
    /** Why the last composer line was kept instead of running; cleared on the next routed line. */
    internal enum class ComposerHold { TASK_RUNNING, AGENT_NOT_READY, DIRECTORY_UNAVAILABLE, SHELL_OR_TASK, TOO_LONG }
    internal var composerNotice by mutableStateOf<ComposerHold?>(null)
    /** Why the Terminal directory cannot host a task; shown with DIRECTORY_UNAVAILABLE. */
    internal var directoryIssue by mutableStateOf<CortexWorkingDirectory.Result.Unavailable?>(null)
    
    private var lastIdleShell:CortexComposerRoute.ShellState?=null
    private fun automaticRoute(prompt:String):CortexSlot?{
        val origin=selectedSlot.takeIf{it!=CortexSlot.MAIN}?:lastTaskSlot?:CortexSlot.OPENCODE
        if(status!="Ready"||busy||agentLaunchJob?.isActive==true||raw(origin)||rawActive(origin)||nativeAgents.activeSlots().isNotEmpty()||
            listOf(CortexSlot.OPENCODE,CortexSlot.HERMES).any{nativeAgents.queueRunning(it)||nativeAgents.state(it).pending!=null})return null
        val current=nativeAgents.state(origin)
        fun engine(slot:CortexSlot)=EngineeringRoutePolicy.Engine.valueOf(slot.name)
        val eligible=listOf(CortexSlot.OPENCODE,CortexSlot.HERMES).filter{slot->
            val target=nativeAgents.state(slot)
            !raw(slot)&&!rawActive(slot)&&readyForNativeRun(slot)&&target.workspace==current.workspace&&
                (slot==origin||target.session.isBlank()&&target.mode==current.mode&&target.profileId==current.profileId&&target.provider==current.provider)
        }.map(::engine).toSet()
        val pinned=engine(origin).takeIf{current.session.isNotBlank()||current.status in setOf("Interrupted","Outcome Unknown")}
        val route=EngineeringRoutePolicy.select(EngineeringRoutePolicy.preferred(),eligible,pinned)?:return null
        return CortexSlot.valueOf(route.name)
    }
    // Composer readiness and actual dispatch must agree on the same pinned/eligible route.
    internal fun canRequestEngineering(prompt:String):Boolean{
        if(automaticEngineering)return automaticRoute(prompt)!=null
        val slot=selectedSlot
        return slot!=CortexSlot.MAIN&&status=="Ready"&&!busy&&!rawActive(slot)&&agentLaunchJob?.isActive!=true&&
            !nativeAgents.isBusy(slot)&&!nativeAgents.queueRunning(slot)&&nativeAgents.state(slot).pending==null&&readyForNativeRun(slot)
    }
    internal fun requestEngineering(prompt:String):Boolean{
        if(!automaticEngineering)return requestNative(selectedSlot,"run",prompt)
        val target=automaticRoute(prompt)?:return false
        if(!requestNative(target,"run",prompt))return false
        selectSlot(target)
        automaticEngineering=true
        return true
    }
    internal fun resumeHermesApproval(){
        val slot=CortexSlot.HERMES
        val session=nativeAgents.state(slot).session
        if(!Regex("[A-Za-z0-9_.:-]{1,160}").matches(session)||nativeAgents.isBusy(slot)||nativeAgents.queueRunning(slot))return
        rawSlots[slot]=true
        launchAgent(slot,"resume-approval",session)
    }
    internal fun sshReady(slot:CortexSlot):Boolean {
        val owner=if(slot==CortexSlot.MAIN)CortexSlot.OPENCODE else slot
        return status=="Ready"&&!busy&&agentLaunchJob?.isActive!=true&&(!rawActive(owner)||rawOperations[owner]=="connect")
    }
    internal fun chooseSsh(target:CortexProject?){
        if(ssh.taskLocked)return
        val previous=ssh.selected
        if(previous!=target)dismissTerminalKeyboard()
        if(target!=null)automaticEngineering=false
        ssh.select(target)
        if(previous!=null&&ssh.selected==null&&selectedSlot!=CortexSlot.MAIN)refreshAgents()
    }
    internal fun openSshTerminal(target:CortexProject,operation:String):Boolean {
        val environment=ssh.selected
        if(ssh.checking||ssh.taskLocked||target !in ssh.profiles||status!="Ready"||busy||agentLaunchJob?.isActive==true)return false
        if(operation !in setOf("connect","shell","sftp","agent")||
            (!target.remote&&operation in setOf("connect","sftp"))||
            (environment!=target&&(operation!="connect"||environment!=null)))return false
        val slots=CortexSlot.entries.filter { it!=CortexSlot.MAIN&&(operation!="agent"||it==selectedSlot) }
            .sortedBy { it!=selectedSlot }
        val slot=slots.firstOrNull{!rawActive(it)&&!nativeAgents.isBusy(it)&&!nativeAgents.queueRunning(it)&&nativeAgents.state(it).pending==null}?:return false
        val wasAutomatic=automaticEngineering
        selectSlot(slot)
        if(wasAutomatic&&environment==target)automaticEngineering=true
        launchAgent(slot,operation,project=target)
        return true
    }
    internal fun launchAgent(slot:CortexSlot,operation:String="run",resumeId:String="",project:CortexProject?=null) {
        if(project!=null&&(operation !in setOf("shell","agent","sftp","connect")||nativeAgents.queueRunning(slot)||status!="Ready"))return
        if((project==null&&operation !in setOf("run","provider","execution-policy","resume-approval")) || (operation in setOf("execution-policy","resume-approval")&&slot!=CortexSlot.HERMES) || (operation=="resume-approval"&&!Regex("[A-Za-z0-9_.:-]{1,160}").matches(resumeId)) || slot==CortexSlot.MAIN || busy || nativeAgents.isBusy(slot) || agentLaunchJob?.isActive==true || sessions[slot]?.isRunning==true) return
        val environment=ssh.selected
        val app=getApplication<Application>()
        val info = android.app.ActivityManager.MemoryInfo()
        app.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(info)
        val thermal = app.getSystemService(android.os.PowerManager::class.java).currentThermalStatus
        val resourceWarning = if(info.lowMemory || thermal >= android.os.PowerManager.THERMAL_STATUS_SEVERE)
            "Android melaporkan tekanan RAM atau suhu; prestasi mungkin berkurang." else null
        AksaraRuntimeService.start(app)
        agentLaunchJob=viewModelScope.launch {
            try {
                val prepared=withContext(Dispatchers.IO) {
                    check(CortexPreviewRuntime.installed(app)) { "Install Ubuntu from the Main Session first." }
                    CortexPreviewRuntime.prepareAgentScripts(app)
                    Triple(CortexPreviewRuntime.runner(app).absolutePath,CortexPreviewRuntime.agentPath(app,CortexPreviewRuntime.home(app).absolutePath),
                        if(project!=null){
                            val args=listOf(operation,project.name,"--revision",project.revision)+
                                if(operation=="agent")listOf(agentId(slot)) else emptyList()
                            CortexPreviewRuntime.agentArgv(app,"-c","exec /usr/local/bin/aksara-workspace \"\$@\"","aksara",*args.toTypedArray())
                        }else CortexPreviewRuntime.agentArgv(app,"-c","exec bash /usr/local/bin/aksara-agents "+operation+" "+agentId(slot)+if(operation=="resume-approval")" "+resumeId else ""))
                }
                if(project!=null&&(selectedSlot!=slot||ssh.selected!=environment||nativeAgents.isBusy(slot)||nativeAgents.queueRunning(slot)))return@launch
                sessions.remove(slot)?.finishIfRunning()
                val next=TerminalSession(prepared.first,prepared.second,prepared.third,CortexPreviewRuntime.agentEnv(app,slot==CortexSlot.HERMES),3000,this@CortexPreviewViewModel)
                agentExit.remove(slot)
                if(resourceWarning==null) agentErrors.remove(slot) else agentErrors[slot]=resourceWarning
                if(project!=null){
                    projectTerminals[slot]=ProjectTerminal(project,sshScoped=environment!=null)
                    hiddenProjectTerminals.remove(slot)
                    if(operation=="connect")sshMasters[slot]=project.revision
                    rawSlots[slot]=true
                }
                rawOperations[slot]=operation
                sessions[slot]=next
                if(session===next)terminal?.let{if(it.currentSession!==next)it.attachSession(next)}
                publishSessions()
            } catch(e:CancellationException){throw e}
            catch(e:Exception){agentErrors[slot]="Agent launch failed: "+e.message.orEmpty().take(200);agentExit[slot]=-1}
        }
    }
    internal fun agentMessage(slot:CortexSlot):String=agentErrors[slot] ?: agentExit[slot]?.let{"Session ended (exit $it). Launch again if needed."} ?: "Provider configuration is done in the agent CLI. Installed status is not proof of inference."

    fun checkRuntime() {
        if (busy || sessions[CortexSlot.MAIN]?.isRunning==true) return
        sessions.remove(CortexSlot.MAIN)?.finishIfRunning()
        busy = true
        status = "Checking"
        runtimeJob = viewModelScope.launch {
            try {
                val installed = withContext(Dispatchers.IO) {
                    check(CortexPreviewRuntime.available(getApplication())) { "The Cortex payload or ARM64 ABI is not available on this device." }
                    CortexPreviewRuntime.installed(getApplication())
                }
                if (installed) {
                    val developerReady = withContext(Dispatchers.IO) { CortexPreviewRuntime.verifyShell(getApplication()) }
                    startSession(developerReady)
                } else {
                    // An installation interrupted earlier (cancelled, or the app was stopped) is shown as such, never as ready.
                    val phase = withContext(Dispatchers.IO) { CortexPreviewRuntime.installPhase(getApplication()) }
                    installIssue = if (phase == CortexInstallTransaction.Phase.NONE) "" else interruptedInstallNotice(phase, cancelled = false)
                    status = "Setup"
                    installedAgents.putAll(CortexSlot.entries.filter { it != CortexSlot.MAIN }.associateWith { "Not Installed" })
                    detail = "Cortex Initialization · Awaiting Consent"
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "Error"; detail = e.message.orEmpty().take(750) }
            finally { busy = false }
        }
    }

    fun submit(text: String) {
        if (busy) return
        if(selectedSlot!=CortexSlot.MAIN && session?.isRunning!=true) return
        if (session?.isRunning == true) {
            AksaraRuntimeService.start(getApplication<Application>())
            val current=session ?: return
            if((selectedSlot!=CortexSlot.MAIN && text.isNotEmpty()) || text.contains('\n')) {
                // Keep the paste event and Enter distinct for interactive agent TUIs. Several lines for the shell go
                // the same way: a bracketed paste reaches Readline as one edit (no PS2 prompt per line) and Enter
                // runs it exactly as typed; heredocs and indentation are untouched. Where the program has not
                // enabled bracketed paste, the emulator sends the lines as typed input.
                current.emulator?.paste(text.trimEnd('\n','\r')) ?: current.write(text)
                current.write("\r")
            } else current.write(text + "\r")
        } else if (status=="Setup" && (text.trim().equals("setuju", true)||text.trim().equals("agree", true))) {
            startInstall()
        } else checkRuntime()
    }

    /** Install Ubuntu once; reports measured stages to the installer screen and the Dynamic Island. */
    private fun startInstall() {
        if (busy) return
        val app = getApplication<Application>()
        busy = true
        status = "Installing"
        installIssue = ""
        // Foreground lease: the installation continues while the app is in the background.
        AksaraRuntimeService.start(app)
        val bus = my.aksara.nativeapp.feature.chat.NativeRuntimeBus
        bus.publish("cortex.ubuntu.progress","idle")
        bus.publish("cortex.agent.ubuntu","installing")
        val tracker = CortexInstallTracker(android.os.SystemClock::elapsedRealtime, CortexPreviewRuntime.isBasic(app))
        install = tracker.view()
        detail = "Cortex Initialization · Installing"
        var published = ""
        fun publish() {
            val view = tracker.view()
            install = view
            // The Island shows the current stage's measured percent, or no number when it cannot be measured.
            val value = view.fraction?.takeIf { view.current in setOf(CortexInstallStage.DOWNLOAD, CortexInstallStage.EXTRACT) }?.let { (it * 100).toInt().coerceIn(0, 100).toString() } ?: "idle"
            if (value != published) { published = value; bus.publish("cortex.ubuntu.progress", value) }
        }
        val ticker = viewModelScope.launch { while (true) { delay(1000); install = tracker.view() } }
        runtimeJob = viewModelScope.launch {
            try {
                val developerReady = runInterruptible(Dispatchers.IO) {
                    CortexPreviewRuntime.install(app) { update -> tracker.update(update); viewModelScope.launch { if (status == "Installing") publish() } }
                }
                // Interruptible: Cancel stops the Doctor child process instead of waiting for its timeout.
                // The Doctor runs against the extracted rootfs before the installation is recorded complete; the
                // runtime grants it verification access only, never public readiness.
                var doctorFailure: String? = null
                val doctor = runInterruptible(Dispatchers.IO) {
                    try { CortexPreviewRuntime.quickDoctor(app) }
                    catch (e: InterruptedException) { throw e }
                    catch (e: Exception) { doctorFailure = e.message?.take(240); CortexDoctorReport(-1, emptyList()) }
                }
                // The installation is recorded complete only after a Doctor check that ran to its end. Otherwise it
                // stays incomplete: no session starts, and Retry resumes from configuration without extracting again.
                check(doctor.completed) {
                    "Doctor verification did not complete (" + (doctorFailure ?: "exit ${doctor.exit}") + "). Retry continues from configuration; Ubuntu is not extracted again."
                }
                tracker.update(CortexInstallUpdate(CortexInstallStage.PREPARE)); publish()
                // Completion and the first session are one step, so a late Cancel cannot leave a recorded-complete
                // installation behind an error message.
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) { CortexPreviewRuntime.completeInstall(app) }
                    startSession(developerReady)
                }
                tracker.finish()
                // A new installation that fails functional verification is usable for repair but never reported healthy.
                if (!doctor.healthy) {
                    val problems = doctor.problems.joinToString(", ") { it.label }
                    installIssue = if (doctor.entries.isEmpty()) "Doctor verification did not complete (exit ${doctor.exit}). Run aksara-doctor --quick."
                        else "Doctor found issues: $problems. Run aksara-doctor --quick for details."
                    detail = "Ubuntu installed · not verified healthy. $installIssue"
                }
            } catch (e: CancellationException) {
                tracker.fail()
                // A cancelled install stays recorded as incomplete: it is never treated as installed, and Retry continues it.
                val phase = withContext(NonCancellable + Dispatchers.IO) { runCatching { CortexPreviewRuntime.installPhase(app) }.getOrNull() }
                status = "Error"
                installIssue = interruptedInstallNotice(phase, cancelled = true)
                detail = installIssue
                throw e
            }
            catch (e: Exception) { tracker.fail(); status = "Error"; installIssue = e.message.orEmpty().take(400); detail = e.message.orEmpty().take(750) }
            finally {
                ticker.cancel()
                install = tracker.view()
                busy = false
                bus.publish("cortex.ubuntu.progress","idle")
                // The foreground lease was taken for the installation; without a session it is released, not left behind.
                if (sessions.values.none { it.isRunning } && nativeAgents.activeSlots().isEmpty()) AksaraRuntimeService.releaseIfIdle()
                val summary = tracker.summary()
                withContext(NonCancellable + Dispatchers.IO) { CortexDiagnosticJournal(File(app.filesDir,"cortex-diagnostics"),"installer").append(summary) }
            }
        }
    }

    private fun interruptedInstallNotice(phase: CortexInstallTransaction.Phase?, cancelled: Boolean): String {
        val what = if (cancelled) "Installation cancelled." else "The previous installation did not finish."
        return when (phase) {
            CortexInstallTransaction.Phase.FINALIZE -> "$what Ubuntu was extracted but not yet configured and verified; it is not used. Installing continues from configuration without extracting again."
            CortexInstallTransaction.Phase.EXTRACT -> "$what Extraction did not finish; the incomplete Ubuntu is not used. Installing extracts it again."
            else -> "$what The incomplete Ubuntu is not used. Installing continues it."
        }
    }

    /** Stop a running installation at its next interruptible point. */
    fun cancelInstall() { if (status == "Installing") runtimeJob?.cancel() }

    /** Retry after a failed installation; a complete rootfs is not extracted again. */
    fun retryInstall() { if (!busy && status == "Error" && install?.failed == true) { status = "Setup"; startInstall() } }

    var maintenanceNotice by mutableStateOf("")
        private set

    fun cleanInstallerCache() {
        if (busy) return
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) { runCatching { CortexPreviewRuntime.cleanInstallerCache(getApplication()) }.getOrDefault(0L) }
            maintenanceNotice = "Installer cache cleaned · " + CortexInstallMaintenance.gib(freed) + " freed"
        }
    }

    /** Explicitly confirmed by the user: stops every session and agent, then removes Ubuntu and its home. */
    fun uninstallUbuntu() {
        if (busy) return
        busy = true
        status = "Checking"
        runtimeJob = viewModelScope.launch {
            try {
                nativeAgents.cancelAll()
                sessions.values.toList().forEach { it.finishIfRunning() }
                sessions.clear()
                publishSessions()
                withContext(Dispatchers.IO) { CortexPreviewRuntime.uninstall(getApplication()) }
                install = null
                installIssue = ""
                maintenanceNotice = "Ubuntu removed"
                status = "Setup"
                detail = "Cortex Initialization · Awaiting Consent"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "Error"; detail = e.message.orEmpty().take(750) }
            finally { busy = false }
        }
    }

    private suspend fun startSession(developerReady: Boolean) {
        val app = getApplication<Application>()
        AksaraRuntimeService.start(app)
        if (sessions[CortexSlot.MAIN]?.isRunning==true) return
        sessions.remove(CortexSlot.MAIN)?.finishIfRunning()
        val profile=withContext(Dispatchers.IO){CortexProfileVault.selected(app,CortexSlot.MAIN)}
        val shellEnv=CortexPreviewRuntime.agentEnv(app).associate{it.substringBefore("=") to it.substringAfter("=","")}.toMutableMap()
        profile?.credential()?.applyTo(shellEnv)
        shellEnv.remove("AKSARA_NATIVE_PROVIDER_ENV")
        shellEnv["AKSARA_ANDROID_RELEASE"]=android.os.Build.VERSION.RELEASE
        if(profile!=null)shellEnv["AKSARA_MODEL"]=profile.info.model
        val next = TerminalSession(CortexPreviewRuntime.runner(app).absolutePath,
            CortexPreviewRuntime.agentPath(app,CortexPreviewRuntime.home(app).absolutePath),
            CortexPreviewRuntime.agentArgv(app, "--rcfile", "/usr/local/bin/aksara-signature-terminal", "-i"), shellEnv.map{(k,v)->"$k=$v"}.toTypedArray(), 3000, this)
        sessions[CortexSlot.MAIN] = next
        if(selectedSlot==CortexSlot.MAIN) terminal?.let { if(it.currentSession !== next) it.attachSession(next) }
        status = "Ready"
        developerOverlayReady = developerReady
        readySince = android.os.SystemClock.elapsedRealtime()
        refreshAgents()
        publishSessions()
        detail = if(CortexPreviewRuntime.hasWorkstation(app)) "Full Workstation · Ubuntu, OpenCode and Hermes are available; set up a provider if needed." else if (developerReady) "Ubuntu is ready. OpenCode and Hermes install missing tools automatically." else "Ubuntu passed; the glibc development overlay is incomplete. Close the session and run Doctor again."
        CortexPreviewRuntime.workstationWarning?.let { warning ->
            detail = "Ubuntu sedia · Full Workstation Degraded. " + warning
        }
        if (CortexSlot.MAIN.name in interruptedSlots) detail += " The previous session was interrupted; commands were not repeated."
    }

    private var paletteEmulator:com.termux.terminal.TerminalEmulator?=null
    private var paletteTheme:String?=null
    private fun applyTerminalPalette(){
        val emulator=session?.emulator?:return
        val theme=AksaraThemeState.theme
        if(paletteEmulator===emulator&&paletteTheme==theme)return
        val colors=emulator.mColors.mCurrentColors
        val light=theme=="light"
        val palette=if(light)intArrayOf(0xFF211E1B.toInt(),0xFF972D35.toInt(),0xFF176B43.toInt(),0xFF725222.toInt(),0xFF254C91.toInt(),0xFF79407D.toInt(),0xFF155D55.toInt(),0xFF514A43.toInt(),0xFF5C554D.toInt(),0xFFAD303A.toInt(),0xFF176B43.toInt(),0xFF725222.toInt(),0xFF254C91.toInt(),0xFF79407D.toInt(),0xFF155D55.toInt(),0xFF211E1B.toInt())
            // Wallpaper/Dark: every ANSI colour is light enough to read over a bright wallpaper with only a glyph shadow
            // (post-build #754 audit raised the low-contrast grey, black-as-grey and green entries); hues are unchanged.
            else intArrayOf(0xFFC2C9D2.toInt(),0xFFF7B7B3.toInt(),0xFFA3EBC4.toInt(),0xFFFFD2B8.toInt(),0xFFB9D3F6.toInt(),0xFFE0C2E4.toInt(),0xFF9BE3D6.toInt(),0xFFE6ECF2.toInt(),0xFFCAD2DC.toInt(),0xFFFFC4C0.toInt(),0xFFB8F2D2.toInt(),0xFFFFDDC8.toInt(),0xFFC9DEFA.toInt(),0xFFEAD2EE.toInt(),0xFFB2EEE4.toInt(),0xFFFFFFFF.toInt())
        palette.copyInto(colors)
        colors[256]=if(light)0xFF211E1B.toInt() else 0xFFFFFFFF.toInt() // default foreground: solid white over the wallpaper
        colors[257]=if(light)0xFFF5F1EB.toInt() else 0xFF101010.toInt() // inverse-video/default background
        colors[258]=colors[256] // cursor follows the readable terminal foreground
        // Keep the existing transparent terminal host and PTY unchanged.
        paletteEmulator=emulator;paletteTheme=theme
        terminal?.invalidate()
    }

    fun attach(view: TerminalView) {
        if(terminal === view && view.currentSession === session){applyTerminalPalette();return}
        // A different view or session: a latch engaged for the previous one never applies here.
        modifiers.release()
        terminal = view
        view.setTerminalViewClient(this)
        session?.let { if (view.currentSession !== it) view.attachSession(it) }
        applyTerminalPalette()
        publishSessions()
    }
    fun detach(view: TerminalView) { if (terminal === view) terminal = null; if(pendingTerminalFrame === view) pendingTerminalFrame=null }
    fun dismissTerminalKeyboard() {
        terminal?.let { view ->
            (getApplication<Application>().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken,0)
            view.clearFocus()
        }
    }
    fun interrupt() {
        dropInterpretation()
        // Interrupt acts on what is in front: Ctrl+C in the shell, or the task (also stoppable from the Island).
        val task=lastTaskSlot?.takeIf{selectedSlot==CortexSlot.MAIN&&!terminalInFront&&nativeAgents.isBusy(it)}
        if(task!=null)nativeAgents.cancel(task)
        else if(selectedSlot!=CortexSlot.MAIN&&!raw(selectedSlot))nativeAgents.cancel(selectedSlot) else session?.takeIf { it.isRunning }?.write("\u0003")
    }
    fun clipboard(): List<String> = CortexClipboardHistory.read(getApplication<Application>())
    fun importDocument(uri: Uri) {
        viewModelScope.launch { detail = try { CortexPreviewRuntime.importFile(getApplication(), uri) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { "Import failed: " + e.message.orEmpty().take(150) } }
    }
    fun exportDocument(relative: String, uri: Uri) {
        viewModelScope.launch { detail = try { CortexPreviewRuntime.exportFile(getApplication(), relative, uri); "Export selesai." }
            catch (e: CancellationException) { throw e } catch (e: Exception) { "Export failed: " + e.message.orEmpty().take(150) } }
    }
    override fun onCleared() { stopSession(); AksaraRuntimeService.stopTerminal=null; super.onCleared() }
    // PTY output is never dropped: only coalesce the screen invalidation to the next display frame.
    private var pendingTerminalFrame: TerminalView? = null
    override fun onTextChanged(changedSession: TerminalSession) {
        if(session !== changedSession) return
        val view=terminal ?: return
        applyTerminalPalette()
        if(pendingTerminalFrame === view) return
        pendingTerminalFrame=view
        view.postOnAnimation {
            if(pendingTerminalFrame === view) {
                pendingTerminalFrame=null
                if(terminal === view && view.currentSession === session) view.onScreenUpdated()
            }
        }
    }
    override fun onTitleChanged(changedSession: TerminalSession) { if (session === changedSession) terminal?.invalidate() }
    override fun onSessionFinished(finishedSession: TerminalSession) {
        if (sessions[CortexSlot.MAIN] === finishedSession) {
            status = "Stopped"
            readySince = 0L
            detail = "Session ended (exit " + runCatching { finishedSession.exitStatus }.getOrDefault(-1) + "). Press Enter to start again."
            if(session===finishedSession) terminal?.onScreenUpdated()
        }
        sessions.entries.firstOrNull{it.key!=CortexSlot.MAIN && it.value===finishedSession}?.let{ entry->
            val code=runCatching{finishedSession.exitStatus}.getOrDefault(-1)
            agentExit[entry.key]=code
            val finishedOperation=rawOperations.remove(entry.key)
            sshMasters.remove(entry.key)?.let(ssh::invalidate)
            if(finishedOperation=="provider"&&code==0)rawSlots[entry.key]=false
            val project=projectTerminals.remove(entry.key)?.target
            hiddenProjectTerminals.remove(entry.key)
            if(project!=null){
                rawSlots[entry.key]=false
                if(ssh.selected==project)ssh.report("Project terminal exited with status $code.")
            }
            if(session===finishedSession) terminal?.onScreenUpdated()
            if(project?.remote!=true)refreshAgents()
        }
        publishSessions()
    }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        CortexClipboardHistory.copy(getApplication<Application>(), "Aksara Cortex", text, persist=false)
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        if (session != null && session === this.session && session.isRunning) {
            // Read the active Android clipboard item; clipboard() is the history-list API.
            val app = getApplication<Application>()
            val manager = app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val rawText = manager.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(app)?.toString().orEmpty()
            // Reject control sequences from clipboard; preserve tabs, Unicode and newlines.
            val text = rawText.replace("\r\n","\n").replace('\r','\n')
                .filter { it == '\n' || it == '\t' || !Character.isISOControl(it) }
            session.emulator?.paste(text)
        }
    }
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) { if (this.session === session) { terminal?.setBackgroundColor(android.graphics.Color.TRANSPARENT); terminal?.invalidate() } }
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int? = null
    override fun onScale(scale: Float) = 1f
    override fun onSingleTapUp(e: MotionEvent) {
        showTerminalKeyboard()
    }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    // A latched extra-key modifier applies to this key only: the press is delivered once more with the modifier in
    // its meta state, and the latch is released before TerminalView reads it again.
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        val view=terminal ?: return false
        val modified=modifiers.keyDown(e) ?: return false
        view.onKeyDown(keyCode,modified)
        return true
    }
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = modifiers.ctrl
    override fun readAltKey() = modifiers.alt
    override fun readShiftKey() = false
    override fun readFnKey() = false
    // TerminalView has already applied the latched modifiers to this character.
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean { modifiers.onCodePoint(); return false }
    override fun onEmulatorSet() { applyTerminalPalette(); terminal?.onScreenUpdated(); publishSessions() }
    override fun logError(tag: String, message: String) { android.util.Log.e(tag,message) }
    override fun logWarn(tag: String, message: String) { android.util.Log.w(tag,message) }
    override fun logInfo(tag: String, message: String) { android.util.Log.i(tag,message) }
    override fun logDebug(tag: String, message: String) { android.util.Log.d(tag,message) }
    override fun logVerbose(tag: String, message: String) { android.util.Log.v(tag,message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { android.util.Log.e(tag,message,e) }
    override fun logStackTrace(tag: String, e: Exception) { android.util.Log.e(tag,"Terminal",e) }
}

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
            "hermes"->CortexSlot.HERMES
            else->null
        }
        if(target!=null){vm.selectSlot(target);navigation?.consumeSlot()}
    }
    LaunchedEffect(vm.status){if(vm.status!="Ready"&&vm.selectedSlot!=CortexSlot.MAIN)vm.selectSlot(CortexSlot.MAIN)}
    val selectedSlot=vm.selectedSlot
    val mainSelected=selectedSlot==CortexSlot.MAIN
    val nativeState=vm.nativeAgents.state(selectedSlot)
    val project=vm.ssh.selected
    // Registered projects (local ones are registered in the Terminal with aksara-workspace) once Ubuntu is ready.
    LaunchedEffect(vm.status){if(vm.status=="Ready")vm.ssh.refresh()}
    val nativeSelected=!mainSelected && (!vm.raw(selectedSlot)||project==null&&vm.session==null&&vm.rawActive(selectedSlot))
    val hasProjectTerminal=project!=null&&vm.hasProjectTerminal(selectedSlot,project)
    val projectTerminalVisible=hasProjectTerminal&&!vm.projectTerminalHidden(selectedSlot)
    val sshAuthentication=(project==null||projectTerminalVisible)&&vm.sshAuthenticating(selectedSlot)
    val input=if(project!=null)vm.ssh.draft(selectedSlot,vm.automaticEngineering) else if(vm.automaticEngineering)vm.automaticDraft else when(selectedSlot){CortexSlot.MAIN->vm.mainDraft;CortexSlot.OPENCODE->vm.openDraft;CortexSlot.HERMES->vm.hermesDraft}
    // The task view owns the surface only in Main Session; extra keys belong to the visible terminal.
    val taskSlot=if(project==null&&mainSelected)vm.lastTaskSlot else null
    val taskInFront=taskSlot!=null&&!vm.terminalInFront&&vm.taskViewAvailable()
    fun setInput(value:String){if(project!=null)vm.ssh.setDraft(selectedSlot,value,vm.automaticEngineering) else if(vm.automaticEngineering)vm.automaticDraft=value else when(selectedSlot){CortexSlot.MAIN->vm.mainDraft=value;CortexSlot.OPENCODE->vm.openDraft=value;CortexSlot.HERMES->vm.hermesDraft=value}}
    var dialog by remember { mutableStateOf("") }
    var selectedMessage by remember { mutableStateOf<CortexMessageSelection?>(null) }
    var dialogOrigin by remember { mutableStateOf("") }
    val inputPreferences=remember(context){context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE)}
    var extraKeys by remember { mutableStateOf(inputPreferences.getBoolean("extra_keys",false)) }
    var clipboardItems by remember { mutableStateOf(emptyList<String>()) }
    fun closeDialog(){
        clipboardItems=emptyList()
        dialog=when {
            dialog in setOf("Runtime Event Journal","Dependency Inventory") ->
                if(dialogOrigin=="Cortex HUB") "Doctor" else "Settings:Doctor"
            dialog=="Uninstall Ubuntu" -> "Settings:Ubuntu"
            dialogOrigin=="Cortex HUB" && dialog in setOf("SSH","GitHub","Packages","Doctor","Storage") -> {
                dialogOrigin=""
                "Cortex HUB"
            }
            dialog.startsWith("Settings:") -> "Settings"
            else -> {
                dialogOrigin=""
                ""
            }
        }
    }
    fun openRuntimeSetup(){dialog="";dialogOrigin="";vm.selectSlot(CortexSlot.MAIN);if(vm.status !in setOf("Setup","Installing","Checking"))vm.checkRuntime()}
    LaunchedEffect(selectedSlot){vm.resetExtraModifiers()}
    val transcriptStore=remember(context.applicationContext){my.aksara.nativeapp.core.storage.SessionStore(context.applicationContext)}
    val transcriptScope=rememberCoroutineScope()
    var transcriptBusy by remember {mutableStateOf(false)}
    var transcriptNotice by remember {mutableStateOf("")}
    var savedOutput by remember {mutableStateOf<my.aksara.nativeapp.core.storage.TerminalOutputCheckpoint?>(null)}
    var outputSlot by remember {mutableStateOf(CortexSlot.MAIN)}
    var exportPath by rememberSaveable { mutableStateOf("") }
    var storageFolder by rememberSaveable { mutableStateOf("") }
    var browserRequest by remember { mutableStateOf<String?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm.activeCount, lifecycle) {
        while (vm.activeCount > 0) {
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                if (browserRequest==null) {
                    browserRequest=withContext(Dispatchers.IO) { runCatching { CortexPreviewRuntime.takeBrowserRequest(context) }.getOrNull() }
                }
                // The native command bridge consumes only bounded, allowlisted guest requests.
                // Run on the resumed UI context because share sheets and ACTION_VIEW are UI intents.
                runCatching { CortexNativeCommandBridge.process(context) }
                    .onFailure { android.util.Log.w("AksaraNativeBridge", "Native request rejected", it) }
            }
            delay(500)
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importDocument) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { vm.exportDocument(exportPath,it) } }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val modalFocus by aksaraModalFocusProgress(dialog.isNotEmpty() || browserRequest!=null)
    val focusVisible=dialog.isNotEmpty() || browserRequest!=null || modalFocus>.001f
    LaunchedEffect(focusVisible){onDialogVisibilityChange(focusVisible)}
    LaunchedEffect(dialog,browserRequest) {
        val open = dialog.isNotEmpty() || browserRequest != null
        if (open) { vm.dismissTerminalKeyboard(); focus.clearFocus(force=true); keyboard?.hide() }
    }
    DisposableEffect(Unit) { onDispose { onDialogVisibilityChange(false) } }
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed()) { if(browserRequest!=null) browserRequest=null else if (dialog.isNotEmpty()) closeDialog() else onBack() }
    fun command(value: String) {
        if(vm.ssh.taskLocked)return
        if(vm.ssh.selected!=null){
            vm.ssh.report("Switch to Local to use this Ubuntu command.")
        }else{
            vm.selectSlot(CortexSlot.MAIN)
            vm.mainDraft=value
        }
        dialog=""
    }
    val rootBackdrop=LocalWorkspaceWallpaperBackdrop.current
    val backdrop = rootBackdrop ?: remember { HazeState() }
    val flatTheme=aksaraFlatTheme()
    val rootScene=LocalWorkspaceSceneBackdrop.current
    val localScene=remember { HazeState() }
    val scene = if(flatTheme) rootScene ?: localScene else backdrop
    val margins = aksaraDeviceMargins()
    val stateColor by animateColorAsState(AksaraSemanticColour.status(vm.status), animationSpec=tween(160),label="Cortex status")
    val imeDensity=androidx.compose.ui.platform.LocalDensity.current
    val imeInsets=WindowInsets.ime
    val imeOpen by remember(imeInsets,imeDensity){derivedStateOf{imeInsets.getBottom(imeDensity)>0}}
    CompositionLocalProvider(LocalBackdrop provides backdrop, LocalGlassOutlineAccent provides null,LocalFluidityEnabled provides true,LocalFluidityIme provides imeOpen) {
    ProvideTextStyle(AksaraTypography.style(size=13f,line=18f,color=pale).copy(fontFamily=FluidityTypography.body)) {
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize()) {
    if(rootBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(backdrop),ocean=true)
    Column(Modifier.fillMaxSize().then(if(flatTheme && focusVisible) Modifier.hazeSource(scene,zIndex=1f) else Modifier).aksaraModalForeground(focusVisible && !flatTheme).imePadding().safeDrawingPadding().padding(horizontal=margins.horizontal)
        .padding(top=margins.top,bottom=margins.bottom),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        WorkspaceHeaderRow {
            WorkspaceHeaderIcon("menu","Dashboard",{vm.dismissTerminalKeyboard();focus.clearFocus();keyboard?.hide();navigation?.today()})
            WorkspaceHeaderIcon("search","Tutorial Library",{dialog="Tutorial Library"})
            AksaraWorkspaceSwitch(true,Modifier.weight(1f))
            WorkspaceHeaderIcon("grid","Cortex HUB",{dialog="Cortex HUB"})
            WorkspaceHeaderIcon("settings","Settings",{dialog="Settings"})
        }
        WorkspaceIslandSlot(true)
        // Clean Workspace: the terminal and agent output sit directly on the shared wallpaper (same treatment and
        // dimming as Main Chat), with Main Chat's horizontal content inset. No panel, border, tint or shadow.
        Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize().padding(horizontal=13.dp,vertical=4.dp)) {
            if((project==null && !mainSelected && vm.raw(selectedSlot)) || hasProjectTerminal) {
                Row(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(project==null && !mainSelected && vm.raw(selectedSlot)) {
                        Text(uiLabel("Native UI","UI Native"),color=uiAccent(),fontSize=11.sp,modifier=Modifier.clickable{vm.showNative(selectedSlot)}.padding(6.dp))
                        if(vm.rawActive(selectedSlot)) Text(uiLabel("Stop","Henti"),color=uiAccent(),fontSize=11.sp,modifier=Modifier.clickable{vm.stopRaw(selectedSlot)}.padding(6.dp))
                        else Text(uiLabel("Relaunch","Lancarkan Semula"),color=uiAccent(),fontSize=11.sp,modifier=Modifier.clickable{vm.launchAgent(selectedSlot)}.padding(6.dp))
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
                    Text(label,color=uiAccent(),fontSize=11.sp,maxLines=2)
                }
                val terminalTheme=AksaraThemeState.theme
                if(taskSlot!=null&&!taskInFront&&vm.taskViewAvailable())CortexTaskReturn(vm.nativeAgents.isBusy(taskSlot),vm::showTaskView)
                // One workspace: the task (approval, run, review) has the whole surface while it is in front. The shell
                // session, its jobs and output live in the session, not in this view, and return unchanged.
                if(taskInFront&&taskSlot!=null)CortexNativeAgentPanel(taskSlot,vm,Modifier.weight(1f).fillMaxWidth(),onArtifacts={folder->storageFolder=folder;dialog="Storage"},onMessageMenu={selectedMessage=it;dialog="Message Actions"},onTerminal=vm::showTerminalView)
                else AndroidView(factory={ ctx -> TerminalView(ctx,null).apply {
                    CortexTerminalStyle.apply(this,terminalTheme)
                    isFocusable=true; isFocusableInTouchMode=true
                    vm.attach(this)
                } }, update={ CortexTerminalStyle.applyShadow(it,terminalTheme); vm.attach(it) }, onRelease={ vm.detach(it) }, modifier=Modifier.weight(1f).fillMaxWidth())
            } else {
                Column(Modifier.weight(1f).padding(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(vm.status in setOf("Setup","Installing")||vm.install?.failed==true) {
                        CortexInitialization(vm.status,vm.install,vm.installIssue,Modifier.weight(1f),onAgree={vm.submit("agree")},onRetry={vm.retryInstall()},onCancel={vm.cancelInstall()})
                    } else {
                        Text("Cortex Engine · " + vm.status,color=uiAccent(),fontFamily=FluidityTypography.heading,fontSize=14.sp)
                        Text(vm.detail,color=uiTextColor(pale),fontSize=13.sp,modifier=Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()))
                        if(vm.status=="Error") TextButton(onClick={vm.checkRuntime()}) { Text(uiLabel("Try Again","Cuba Lagi"),color=uiAccent()) }
                    }
                }
            }
        }
        }
        if((project==null||projectTerminalVisible) && extraKeys && !nativeSelected && !taskInFront && vm.session?.isRunning==true) {
            listOf(listOf("Esc","Tab","Ctrl","Alt","Home","↑","End"),listOf("Ins","Del","PgUp","←","↓","→","PgDn","Keyboard")).forEach { keys ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    keys.forEach { key ->
                        val active=(key=="Ctrl" && vm.extraCtrl)||(key=="Alt" && vm.extraAlt)
                        AksaraGlassSurface(Modifier.weight(1f).height(31.dp).aksaraBouncyClick { vm.extraKey(key) },radius=9.dp,border=if(active)uiAccent() else Color.Transparent) {
                            Box(Modifier.fillMaxSize().semantics { contentDescription=if(key=="Keyboard") "Show terminal keyboard" else key },contentAlignment=Alignment.Center){
                                val artwork=when(key){
                                    "↑"->"up";"↓"->"down";"←"->"arrow-left";"→"->"arrow-right";"Keyboard"->"keyboard";else->null
                                }
                                if(artwork!=null) AksaraIcon(artwork,Modifier.size(16.dp),if(active)uiAccent() else pale)
                                else AksaraText(key,size=11.5f,line=14f,weight=600,color=if(active)uiAccent() else pale,maxLines=1,softWrap=false)
                            }
                        }
                    }
                }
            }
        }
        if(!sshAuthentication&&!projectTerminalVisible)vm.composerNotice?.let{hold->
            Text(when(hold){
                CortexPreviewViewModel.ComposerHold.TASK_RUNNING->uiLabel("A task is still running. Your instruction was kept, not sent to the shell; send it when the task finishes.","Tugasan masih berjalan. Arahan anda disimpan, tidak dihantar ke shell; hantar selepas tugasan selesai.")
                CortexPreviewViewModel.ComposerHold.AGENT_NOT_READY->uiLabel("The engineering agent is not ready. Your instruction was kept, not sent to the shell.","Agen kejuruteraan belum sedia. Arahan anda disimpan, tidak dihantar ke shell.")
                CortexPreviewViewModel.ComposerHold.DIRECTORY_UNAVAILABLE->vm.directoryIssue?.let{CortexWorkingDirectory.explain(it,uiLabel("en","ms")=="en")}.orEmpty()
                CortexPreviewViewModel.ComposerHold.SHELL_OR_TASK->if(vm.interpreting)uiLabel("This could be a command or a task. Asking your AI provider; you can choose now.","Ini mungkin command atau tugasan. Sedang bertanya AI provider anda; anda boleh pilih sekarang.") else uiLabel("This could be a command or a task. Nothing has run yet.","Ini mungkin command atau tugasan. Tiada apa-apa dijalankan lagi.")
                CortexPreviewViewModel.ComposerHold.TOO_LONG->uiLabel("This instruction is longer than an agent accepts. Shorten it or put the details in a file.","Arahan ini lebih panjang daripada had agent. Pendekkan atau letakkan butiran dalam fail.")
            },color=uiAccent(),fontSize=11.sp)
            if(hold==CortexPreviewViewModel.ComposerHold.SHELL_OR_TASK)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                val value=input
                AksaraButton(uiLabel("Run in Terminal","Jalankan di Terminal"),{vm.confirmCommand(value)},Modifier.weight(1f),height=36.dp)
                AksaraButton(uiLabel("Send to Agent","Hantar kepada Agent"),{if(vm.routeComposer(value,asTask=true))setInput("")},Modifier.weight(1f),height=36.dp)
            }
        }
        if(sshAuthentication)Text(uiLabel("Authenticate directly in the terminal. Then verify your connection in Cortex HUB.","Sahkan log masuk terus dalam terminal. Kemudian semak sambungan di Cortex HUB."),color=uiAccent(),fontSize=11.sp)
        else if(!projectTerminalVisible&&(project!=null||vm.session!=null||vm.status=="Ready")) CortexCommandBar(
            value=input,
            enabled=if(project!=null)vm.ssh.canReview(selectedSlot,input,vm.automaticEngineering,vm::sshReady) else (!vm.busy && (mainSelected || if(nativeSelected) vm.canRequestEngineering(input) else vm.session?.isRunning==true)),
            placeholder=if(project!=null) project.name else if(mainSelected) uiLabel("Command, or describe a task…","Arahan, atau terangkan tugasan…") else if(nativeSelected&&vm.automaticEngineering) "Describe Your Task…" else if(nativeSelected) if(selectedSlot==CortexSlot.OPENCODE) "Describe Your Coding Task…" else "Describe Your Task…" else "Agent Command…",
            syntaxHighlight=project==null&&mainSelected,
            adaptive=project!=null||nativeSelected,
            suggestion=if(project==null&&mainSelected&&input.isNotBlank())mainHistory.lastOrNull{it.startsWith(input)&&it.length>input.length}.orEmpty() else "",
            onValueChange={vm.dropInterpretation();setInput(it)},
            onPaste={clipboardItems=vm.clipboard().map { item -> item.filter { it == '\n' || it == '\t' || !Character.isISOControl(it) } }.filter(String::isNotBlank);dialog="Smart Clipboard"},
            onEnter={val value=input;if(project!=null){vm.ssh.review(selectedSlot,value,vm.automaticEngineering,vm::sshReady)}else if(nativeSelected){if(vm.requestEngineering(value))setInput("")}else if(project==null&&mainSelected&&vm.routeComposer(value)){setInput("")}else if(project==null&&mainSelected&&vm.composerHeld){}else{if(mainSelected&&vm.session?.isRunning==true&&value.matches(Regex("(?:ls|cd|pwd|git status|git log|df|free|uname|python3 --version|node --version|pnpm --version|aksara-doctor)(?:[ \\t][a-zA-Z0-9._/ -]*)?"))){mainHistory.remove(value);mainHistory.add(value);if(mainHistory.size>50)mainHistory.removeAt(0)};setInput("");vm.showTerminalView();vm.submit(value)}},
            onInterrupt={if(project!=null)vm.ssh.cancel() else vm.interrupt()},
            canInterrupt=if(project!=null)vm.ssh.running else if(nativeSelected) vm.nativeAgents.isBusy(selectedSlot) else if(taskInFront)vm.nativeAgents.isBusy(taskSlot!!) else vm.session?.isRunning==true,
            // Composer text is submitted as a whole line; terminal modifiers never carry over into it.
            onFocused=vm::resetExtraModifiers
        )
    }
    }
    AksaraModalFocusLayer(scene,modalFocus,Modifier.fillMaxSize())
    CompositionLocalProvider(LocalBackdrop provides scene,LocalFluidityBackProgress provides backProgress) {
    browserRequest?.let { url ->
        CortexModal("Open Cortex Browser",onClose={browserRequest=null}) {
            Text(url,color=uiTextColor(pale),maxLines=6,fontSize=12.sp)
            CortexModalAction("Open Cortex Browser","external") {
                browserRequest=null
                runCatching { context.startActivity(Intent(context,CortexBrowserActivity::class.java).putExtra(CortexBrowserActivity.EXTRA_URL,url)) }
            }
        }
    }
    if(dialog=="MCP Plugins" && browserRequest==null){
        my.aksara.nativeapp.feature.chat.McpPluginsDialog(onClose={closeDialog()})
    }
    else if(dialog=="Message Actions" && browserRequest==null) selectedMessage?.let{message->
        val actions=buildList {
            add(my.aksara.nativeapp.feature.chat.MessageContextAction("Copy","copy"){
                val clipboard=context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Cortex",message.text))
            })
            if(message.fromUser&&selectedSlot==message.slot&&!vm.nativeAgents.isBusy(message.slot))add(my.aksara.nativeapp.feature.chat.MessageContextAction("Reuse","repeat"){setInput(message.text)})
            if(message.cacheIndex!=null&&message.expectedTurn!=null&&!vm.nativeAgents.isBusy(message.slot)&&!vm.nativeAgents.queueRunning(message.slot))
                add(my.aksara.nativeapp.feature.chat.MessageContextAction("Delete local copy","trash"){
                    vm.nativeAgents.deleteLocalMessage(message.slot,message.cacheIndex,message.expectedTurn,message.fromUser)
                })
            add(my.aksara.nativeapp.feature.chat.MessageContextAction("Details","inspector"){selectedMessage=message;dialog="Message Details"})
        }
        my.aksara.nativeapp.feature.chat.MessageContextDialog(actions,onClose={selectedMessage=null;closeDialog()},
            onSelect={action->selectedMessage=null;closeDialog();action.run()})
    }
    else if(dialog=="Message Details" && browserRequest==null) CortexModal("Details",onClose={selectedMessage=null;closeDialog()}){
        selectedMessage?.let{message->
            Text(if(message.fromUser)"Sent" else "Received",color=uiTextColor(pale))
            Text(message.slot.label,color=uiTextColor(pale))
            message.status?.let{Text(it,color=uiTextColor(pale))}
            message.expectedTurn?.completedAtMs?.let{Text(java.time.Instant.ofEpochMilli(it).toString(),color=uiTextColor(pale))}
            Text(uiLabel("Delete local copy affects only the encrypted display cache, not the engine session.","Padam salinan tempatan hanya menjejaskan cache paparan disulitkan, bukan sesi engine."),color=uiTextColor(pale),fontSize=11.sp)
        }
    }
    else if(dialog.isNotEmpty() && browserRequest==null) CortexModal(
        title=dialog.substringAfter("Settings:").let {
            when(dialog) {
                "Settings:Runtime" -> "System Monitor"
                "Tutorial Library" -> "Tutorial Library"
                "Cortex HUB" -> "Cortex HUB"
                else -> it
            }
        },
        onClose={closeDialog()},
        runtimeEmpty=vm.status=="Setup"&&dialog.substringAfter("Settings:") in setOf("Ubuntu","OpenCode","Hermes","Packages","GitHub","SSH","Doctor")
    ) {
            when(dialog.removePrefix("Settings:")) {
                "Cortex HUB" -> AksaraSettingsCluster {
                    // Every Hub entry needs the installed Ubuntu workstation; until then the Hub shows setup only.
                    if(vm.status!="Ready")CortexRuntimeRequired(vm.status){openRuntimeSetup()}
                    else {
                    val githubStatus=CortexHubGitHubStatus(vm.status)
                    CortexSshHubRow(vm.ssh){dialogOrigin="Cortex HUB";dialog="SSH"}
                    AksaraSettingsRow("GitHub","github",{dialogOrigin="Cortex HUB";dialog="GitHub"},value=githubStatus,iconColor=AksaraUnifiedGlass.primary,navigationInk=true)

                    AksaraSettingsRow("Packages","package",{dialogOrigin="Cortex HUB";dialog="Packages"},iconColor=AksaraUnifiedGlass.primary)
                    AksaraSettingsRow("Doctor","diagnostics",{dialogOrigin="Cortex HUB";dialog="Doctor"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                    AksaraSettingsRow("Storage","storage",{dialogOrigin="Cortex HUB";dialog="Storage"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                    }
                }
                "SSH" -> if(vm.status!="Ready")CortexRuntimeRequired(vm.status){openRuntimeSetup()} else CortexSshManagerPanel(vm,onTerminal={target,operation->
                    if(vm.openSshTerminal(target,operation)){dialog="";dialogOrigin=""}
                    else vm.ssh.report("No terminal slot available for this SSH operation.")
                })
                "Project Files" -> project?.let { target->
                    Text(target.label,color=uiAccent(),fontSize=12.sp)
                    val inspector=if(mainSelected)CortexSlot.OPENCODE else selectedSlot
                    CortexProjectFiles(inspector,vm,target)
                }
                "Tutorial Library" -> CortexTutorialLibrary()
                "Settings" -> {
                    AksaraSettingsCluster {
                        my.aksara.nativeapp.feature.chat.AksaraAccountEntry { dialog="Settings:Account" }
                        AksaraSettingsRow("Keyboard","keyboard",{dialog="Settings:Keyboard"},iconColor=AksaraUnifiedGlass.primary)
                    }
                    AksaraSettingsCluster {
                        AksaraSettingsRow("Ubuntu","ubuntu",{dialog="Settings:Ubuntu"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                        AksaraSettingsRow("OpenCode","opencode",{dialog="Settings:OpenCode"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                        AksaraSettingsRow("Hermes","hermes-agent",{dialog="Settings:Hermes"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                    }
                    AksaraSettingsCluster {
                        AksaraSettingsRow("System Monitor","system-monitor",{dialog="Settings:Runtime"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                    }
                    AksaraSettingsCluster {
                        AksaraSettingsRow("Report a Problem","report-issue",{dialog="Settings:Report a Problem"},iconColor=AksaraUnifiedGlass.primary)
                        AksaraSettingsRow(uiLabel("Privacy","Privasi"),"privacy",{dialog="Settings:Privacy"},iconColor=AksaraUnifiedGlass.primary,navigationInk=true)
                        AksaraSettingsRow(uiLabel("About","Tentang"),"info",{dialog="Settings:About Cortex"},iconColor=AksaraUnifiedGlass.primary)
                    }
                }
                "Account" -> LocalAccountSettings()
                "Keyboard" -> AksaraSettingsCluster {
                    AksaraSettingsRow("Terminal Extra Keys","keyboard",{
                        extraKeys=!extraKeys
                        inputPreferences.edit().putBoolean("extra_keys",extraKeys).apply()
                        if(!extraKeys)vm.resetExtraModifiers()
                    },if(extraKeys)"On" else "Off",iconColor=AksaraUnifiedGlass.primary)
                }
                "Ubuntu","OpenCode","Hermes" -> {
                    val slot=when(dialog.substringAfter("Settings:")){"Ubuntu"->CortexSlot.MAIN;"OpenCode"->CortexSlot.OPENCODE;else->CortexSlot.HERMES}
                    if(vm.status!="Ready")CortexRuntimeRequired(vm.status){openRuntimeSetup()} else {
                    CortexProfiles(slot,canChange={!vm.busy && !vm.rawActive(slot)&&!vm.nativeAgents.isBusy(slot)&&!vm.nativeAgents.queueRunning(slot)&&vm.nativeAgents.state(slot).pending==null},onActivated={vm.nativeAgents.profileChanged(slot,it)},evidence=vm.nativeAgents.providerEvidence(slot))
                    CortexModalAction("Open "+slot.label,slot.icon){vm.selectSlot(slot);dialog=""}
                    if(slot!=CortexSlot.MAIN) CortexModalAction("Test Connection","network"){
                        vm.selectSlot(slot);dialog="";vm.requestNative(slot,"test","")
                    }
                    }
                    // Ubuntu's own lifecycle: reachable whenever an installation exists, also when it fails to start.
                    if(slot==CortexSlot.MAIN && vm.status !in setOf("Setup","Installing","Checking") && !vm.busy)
                        CortexModalAction(uiLabel("Uninstall Ubuntu","Nyahpasang Ubuntu"),"trash"){dialog="Uninstall Ubuntu"}
                }
                "Privacy" -> my.aksara.nativeapp.feature.chat.AksaraPrivacyDataControl(onErase=onEraseLocal,enabled=privacyEnabled)
                "Report a Problem" -> AksaraReportIssuePage()
                "About Cortex" -> {
                    AksaraGlassSurface(modifier=Modifier.fillMaxWidth(),radius=16.dp,border=Color.Transparent){
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Box(Modifier.size(52.dp),contentAlignment=Alignment.Center){
                                Image(
                                    painter=painterResource(R.drawable.humanistic_ubuntu),
                                    contentDescription="Ubuntu mark",
                                    contentScale=androidx.compose.ui.layout.ContentScale.Fit,
                                    modifier=Modifier.size(42.dp)
                                )
                            }
                            AksaraText("AKSARA CORTEX",size=19f,weight=750,family=AksaraTypography.heading,color=AksaraUnifiedGlass.primary)
                            AksaraText("UNIFIED EXECUTION ENGINE",size=9f,weight=650,tracking=1.1f,color=AksaraColors.muted)
                            AksaraText("A native Linux environment for autonomous agents, software development and system execution on Android.",size=11.5f,line=17f,color=AksaraUnifiedGlass.secondary,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            Spacer(Modifier.height(2.dp))
                            AksaraText("Part of the Aksara ecosystem",size=10.5f,weight=550,color=AksaraUnifiedGlass.primary)
                        }
                    }
                }
                "Smart Clipboard" -> {
                    my.aksara.nativeapp.feature.chat.SmartClipboardContent(clipboardItems,selectedSlot.label,
                        onPaste={item->setInput(item);closeDialog()},
                        onClear={CortexClipboardHistory.clear(context);clipboardItems=emptyList()})
                }
                "Runtime" -> {
                    CortexMonitor(vm.activeCount,MAX_CORTEX_SESSIONS,vm.status,vm.readySince,vm.developerOverlayReady,rememberCortexMetrics(vm.readySince))
                    if(!transcriptBusy && vm.session?.emulator!=null) CortexModalAction("Save Output","save") {
                        val output=vm.session?.emulator?.screen?.transcriptText
                        if(output!=null) {
                            val snapshot=my.aksara.nativeapp.core.storage.TerminalOutputCheckpoint.capture(selectedSlot.name,output)
                            transcriptBusy=true
                            transcriptScope.launch {
                                try {transcriptStore.saveTerminalOutput(snapshot);transcriptNotice="Output saved"}
                                catch(e:CancellationException){throw e}
                                catch(_:Exception){transcriptNotice="Save failed"}
                                finally{transcriptBusy=false}
                            }
                        }
                    }
                    if(!transcriptBusy) CortexModalAction("Saved Output","archive") {
                        outputSlot=selectedSlot;savedOutput=null;transcriptNotice="";dialog="Saved Output"
                    }
                    if(transcriptNotice.isNotBlank()) Text(transcriptNotice,color=uiTextColor(muted),fontSize=11.sp)
                }
                "Saved Output" -> {
                    LaunchedEffect(outputSlot) {
                        transcriptBusy=true
                        try {savedOutput=transcriptStore.loadTerminalOutput(outputSlot.name)}
                        catch(e:CancellationException){throw e}
                        catch(_:Exception){transcriptNotice="Read failed"}
                        finally{transcriptBusy=false}
                    }
                    Text(outputSlot.label,color=uiAccent(),fontSize=12.sp)
                    val output=savedOutput
                    if(transcriptBusy)Text(uiLabel("Loading…","Memuatkan…"),color=uiTextColor(muted),fontSize=11.sp)
                    else if(output==null)Text(transcriptNotice.ifBlank{"No saved output"},color=uiTextColor(muted),fontSize=11.sp)
                    else {
                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(output.savedAt)),color=uiTextColor(muted),fontSize=10.sp)
                        if(output.truncated)Text(uiLabel("Latest 65,536 characters","65,536 aksara terakhir"),color=uiTextColor(muted),fontSize=10.sp)
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(output.text,color=uiTextColor(pale),fontFamily=FontFamily(androidx.compose.ui.text.font.Font(R.font.jetbrains_mono_semibold)),fontSize=12.sp)
                        }
                        CortexModalAction("Delete Saved Output","trash") {
                            transcriptBusy=true
                            transcriptScope.launch {
                                try {transcriptStore.deleteTerminalOutput(outputSlot.name);savedOutput=null;transcriptNotice=""}
                                catch(e:CancellationException){throw e}
                                catch(_:Exception){transcriptNotice="Delete failed"}
                                finally{transcriptBusy=false}
                            }
                        }
                        if(transcriptNotice.isNotBlank())Text(transcriptNotice,color=uiTextColor(muted),fontSize=11.sp)
                    }
                }
                "Doctor" -> CortexDoctorPanel(vm.status,command={command(it)},recheck={openRuntimeSetup()},
                    onInventory={dialog="Dependency Inventory"},onJournal={dialog="Runtime Event Journal"})
                // Explicit, separate confirmation, opened from Ubuntu settings; nothing is removed from a list row itself.
                "Uninstall Ubuntu" -> {
                    Text(uiLabel("This stops every Terminal and agent and permanently deletes Ubuntu, including its home directory and workspaces. Shared storage shortcuts are removed as links; the files they point to are not deleted.","Ini menghentikan semua Terminal dan agent serta memadam Ubuntu secara kekal, termasuk direktori home dan ruang kerjanya. Pintasan storan kongsi dipadam sebagai pautan; fail yang ditunjuk tidak dipadam."),color=uiTextColor(pale),fontSize=12.sp)
                    CortexModalAction(uiLabel("Uninstall permanently","Nyahpasang secara kekal"),"trash"){dialog="";vm.uninstallUbuntu()}
                    CortexModalAction(uiLabel("Keep Ubuntu","Kekalkan Ubuntu"),"close"){dialog="Settings:Ubuntu"}
                }
                "Dependency Inventory" -> CortexDependencyInventory()
                "Runtime Event Journal" -> AksaraRuntimeJournal()
                "Storage" -> {
                    val storage = CortexStorageStatus()
                    val granted = storage?.granted == true
                    CortexStatusLine(uiLabel("Storage Access","Akses Storan"),storage?.let{if(it.granted) "Granted" else "Not Granted"} ?: "Checking")
                    val used = storage?.let{if(it.total>0) (1f-it.free.toFloat()/it.total).coerceIn(0f,1f) else null}
                    CortexMeter("Storage Usage",used)
                    CortexStatusLine("Available Storage",storage?.let{android.text.format.Formatter.formatFileSize(context,it.free)} ?: "Checking")
                    if(storage!=null && !granted) CortexModalAction(uiLabel("Allow Access","Benarkan Akses"),"shield") {
                        runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+context.packageName))) }
                            .recoverCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    }
                    CortexModalAction(uiLabel("Clean Installer Cache","Bersihkan Cache Pemasang"),"trash"){vm.cleanInstallerCache()}
                    if(vm.maintenanceNotice.isNotBlank())Text(vm.maintenanceNotice,color=uiTextColor(muted),fontSize=11.sp)
                    CortexStorageBrowser(
                        vm=vm,folder=storageFolder,
                        onFolder={storageFolder=it},
                        onImport={dialog="";importer.launch(arrayOf("*/*"))},
                        onExport={entry->
                            exportPath=entry.relative
                            dialog=""
                            exporter.launch(entry.name)
                        }
                    )
                }
                "GitHub" -> CortexGitHubPanel(vm.status,command={command(it)},onRuntimeSetup={openRuntimeSetup()})
                "Packages" -> CortexPackagesPanel(vm.status,command={command(it)},onRuntimeSetup={openRuntimeSetup()})
                else -> Unit
            }
    }
    }
    }
    }
    }
}

@Composable
private fun CortexStorageBrowser(
    vm:CortexPreviewViewModel,
    folder: String,
    onFolder: (String) -> Unit,
    onImport: () -> Unit,
    onExport: (CortexPreviewRuntime.StorageEntry) -> Unit,
    onAttach: ((CortexPreviewRuntime.StorageEntry)->Unit)?=null
) {
    val context = LocalContext.current
    var listing by remember(folder) { mutableStateOf<CortexPreviewRuntime.StorageListing?>(null) }
    var error by remember(folder) { mutableStateOf<String?>(null) }
    var loading by remember(folder) { mutableStateOf(true) }
    var selected by remember(folder) { mutableStateOf<CortexPreviewRuntime.StorageEntry?>(null) }
    var preview by remember(folder){mutableStateOf<CortexPreviewRuntime.StorageEntry?>(null)}
    var previewPosition by remember(folder){mutableStateOf<Pair<Int,Int>?>(null)}
    preview?.let{entry->CortexArtifactPreview(entry.relative,vm,onClose={preview=null;previewPosition=null},onExport={preview=null;previewPosition=null;onExport(entry)},initialPosition=previewPosition,onRelated={related,position->previewPosition=position;preview=related})}
    var query by remember(folder) { mutableStateOf("") }
    val resume = CortexResumeTick()
    LaunchedEffect(folder,resume) {
        loading=true
        error=null
        selected=null
        try {
            listing=CortexPreviewRuntime.listStorage(context,folder)
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { listing=null; error=e.message.orEmpty().ifBlank { "Storage unavailable." } }
        finally { loading=false }
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={onFolder("")}) { Text(uiLabel("Home","Utama"),color=uiAccent()) }
            Text(if(folder.isEmpty()) "/home" else "/$folder",color=uiTextColor(pale),fontFamily=FluidityTypography.mono,fontSize=11.sp,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
            if(folder.isNotEmpty()) TextButton(onClick={onFolder(folder.substringBeforeLast('/', ""))}) { Text(uiLabel("Up","Ke Atas"),color=uiAccent()) }
        }
        CortexSearchField(query,{query=it})
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=onImport) { Text("Import",color=uiAccent()) }
            TextButton(onClick={selected?.let(onExport)},enabled=!loading&&selected?.let{it.bytes<=256L*1024*1024}==true) { Text(uiLabel("Export","Eksport"),color=if(selected!=null)uiAccent() else muted) }
            TextButton(onClick={runCatching { context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)) }}) { Text(uiLabel("Download","Muat Turun"),color=uiAccent()) }
        }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
            error!=null -> Text(when(error){CortexPreviewRuntime.NOT_INSTALLED->uiLabel("Ubuntu is not installed.","Ubuntu belum dipasang.");"Storage unavailable."->uiLabel("Storage unavailable.","Storage tidak tersedia.");else->error.orEmpty()},color=uiTextColor(pale),fontSize=13.sp)
            listing?.entries.isNullOrEmpty() -> Text(uiLabel("Empty folder.","Folder kosong."),color=uiTextColor(pale),fontSize=13.sp)
            else -> {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    items(listing?.entries.orEmpty().filter { it.name.contains(query,ignoreCase=true) },key={it.relative}) { entry ->
                        val active = selected?.relative == entry.relative
                        AksaraGlassSurface(Modifier.fillMaxWidth().aksaraGlobalSelectionRow(active) { if(entry.directory) onFolder(entry.relative) else selected=entry },radius=13.dp,role=LiquidGlassRole.Row,border=Color.Transparent) {
                        Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.name,color=uiTextColor(pale),fontSize=13.sp,maxLines=2)
                                Text(if(entry.directory) "Folder" else (entry.name.substringAfterLast('.', "File").uppercase(java.util.Locale.ROOT) + " · " + android.text.format.Formatter.formatFileSize(context,entry.bytes)),color=uiAccent(),fontSize=11.sp)
                                if(entry.modified>0) Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(entry.modified)),color=uiTextColor(muted),fontSize=10.sp)
                            }
                        }
                        }
                    }
                }
                if(listing?.truncated==true) Text(uiLabel("First 500 entries. Open subfolders to see other files.","500 entri pertama. Buka subfolder untuk melihat fail lain."),color=uiAccent(),fontSize=11.sp)
            }
        }
        val file = selected
        if(file!=null && !loading) {
            Text("Selected: " + file.name,color=uiTextColor(pale),fontSize=12.sp,maxLines=2)
            if(file.bytes > 256L*1024*1024) Text(uiLabel("Export limit 256 MiB.","Had eksport 256 MiB."),color=uiAccent(),fontSize=12.sp)
            TextButton(onClick={previewPosition=null;preview=file}){Text(uiLabel("Open / Preview","Buka / Pratonton"),color=uiAccent())}
            if(onAttach!=null)TextButton(enabled=file.bytes<=256L*1024*1024,onClick={onAttach(file)}){Text(uiLabel("Attach to Chat","Lampirkan ke Chat"),color=uiAccent())}
        }
    }
}

@Composable
private fun CortexAgentSlotPreview(slot:CortexSlot,status:String,message:String,modifier:Modifier=Modifier,onLaunch:()->Unit) {
    Box(modifier,contentAlignment=Alignment.Center) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            AksaraIcon(slot.icon,Modifier.size(42.dp),gold,navigationInk=true)
            Text(slot.label,color=uiAccent(),fontSize=18.sp,fontFamily=FluidityTypography.heading)
            Text(status,color=uiTextColor(muted),fontSize=12.sp)
            Text(message,color=uiTextColor(muted),fontSize=11.sp,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            CortexModalAction("Launch "+slot.label,slot.icon,onLaunch)
        }
    }
}

/** One glass command dock; Enter remains valid with an empty command (interactive shells).
 * Long-press Enter sends the existing PTY interrupt without a permanent header button. */
@OptIn(ExperimentalFoundationApi::class)
/** Back to the running or finished task while the shell is in front. */
@Composable
private fun CortexTaskReturn(running:Boolean,onOpen:()->Unit) {
    AksaraButton(if(running)uiLabel("Task running · Show","Tugasan berjalan · Papar") else uiLabel("Show last task","Papar tugasan terakhir"),
        onOpen,Modifier.fillMaxWidth(),height=33.dp,radius=999.dp,size=11f)
}

@Composable
private fun CortexCommandBar(
    value:String,enabled:Boolean,placeholder:String,onValueChange:(String)->Unit,
    onPaste:()->Unit,onEnter:()->Unit,onInterrupt:()->Unit,canInterrupt:Boolean,
    syntaxHighlight:Boolean=false,suggestion:String="",adaptive:Boolean=false,onFocused:()->Unit={}
) {
    var focused by remember { mutableStateOf(false) }
    val edge by animateColorAsState(if(focused && enabled) uiAccent().copy(alpha=.88f) else Color.Transparent,
        animationSpec=tween(140),label="Command focus")
    // Main Chat's composer typography (16/24 Inter at the shared optical weight, adaptive contrast shadow).
    val style=AksaraTypography.style(16f,24f,color=uiTextColor(pale)).copy(fontFamily=FluidityTypography.body)
    if(adaptive) {
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=48.dp,max=164.dp),radius=24.dp,blur=1.dp,
            role=LiquidGlassRole.Floating,border=edge) {
            AdaptiveComposerLayout(draft=value,style=style,animate=aksaraAnimationsEnabled(),
                attachment={
                    Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))
                        .semantics{contentDescription="Paste command"}.aksaraBouncyClick(enabled=enabled,onClick=onPaste),
                        contentAlignment=Alignment.Center) {
                        AksaraIcon("cortex-paste",Modifier.size(21.dp),if(enabled)uiIconAccent() else muted.copy(alpha=.45f))
                    }
                },
                editor={
                    BasicTextField(value=value,onValueChange=onValueChange,enabled=enabled,
                        modifier=Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=2.dp)
                            .onFocusChanged{focused=it.isFocused;if(it.isFocused)onFocused()}.semantics{contentDescription="Agent message"},
                        textStyle=style,singleLine=false,minLines=1,maxLines=Int.MAX_VALUE,cursorBrush=SolidColor(uiTextColor(pale)),
                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Default),
                        decorationBox={inner->Box(contentAlignment=Alignment.CenterStart){
                            if(value.isEmpty())AksaraComposerPlaceholder(placeholder)
                            inner()
                        }})
                },
                actions={
                    Box(Modifier.size(40.dp).semantics{contentDescription=if(canInterrupt)"Enter; long press to interrupt session" else "Enter"}
                        .aksaraMotionCombinedClick(enabled=enabled||canInterrupt,onClickLabel="Enter",
                            onLongClickLabel=if(canInterrupt)"Interrupt session" else null,
                            onLongClick=if(canInterrupt)onInterrupt else null,onClick={if(enabled)onEnter()}),
                        contentAlignment=Alignment.Center){AksaraSendGlyph(enabled||canInterrupt)}
                })
        }
        return
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().height(48.dp),radius=24.dp,blur=1.dp,
        role=LiquidGlassRole.Floating,border=edge) {
        Row(Modifier.fillMaxSize().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(20.dp))
                .semantics { contentDescription="Paste command" }.clickable(enabled=enabled,onClick=onPaste),
                contentAlignment=Alignment.Center) {
                AksaraIcon("cortex-paste",Modifier.size(21.dp),if(enabled)uiIconAccent() else muted.copy(alpha=.45f))
            }
            BasicTextField(value=value,onValueChange=onValueChange,
                modifier=Modifier.weight(1f).fillMaxHeight().onFocusChanged { focused=it.isFocused;if(it.isFocused)onFocused() },
                enabled=enabled,singleLine=true,
                visualTransformation=if(syntaxHighlight) androidx.compose.ui.text.input.VisualTransformation{ source ->
                    val annotated=androidx.compose.ui.text.AnnotatedString.Builder(source)
                    Regex("""'[^']*'|"[^"]*"|(?<!\S)--?[\w-]+|\b\d+\b|[|;&<>]""").findAll(source.text).forEach{m->
                        annotated.addStyle(androidx.compose.ui.text.SpanStyle(color=if(m.value.startsWith("-"))gold else green),m.range.first,m.range.last+1)
                    }
                    androidx.compose.ui.text.input.TransformedText(annotated.toAnnotatedString(),androidx.compose.ui.text.input.OffsetMapping.Identity)
                } else androidx.compose.ui.text.input.VisualTransformation.None,
                textStyle=style,
                cursorBrush=SolidColor(uiAccent()),
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),
                keyboardActions=KeyboardActions(onSend={if(enabled) onEnter()}),
                decorationBox={inner ->
                    Box(Modifier.fillMaxSize().padding(horizontal=7.dp),contentAlignment=Alignment.CenterStart) {
                        if(value.isEmpty()) AksaraComposerPlaceholder(placeholder)
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.weight(1f)){inner()}
                            if(suggestion.isNotEmpty()&&focused) Text(suggestion.removePrefix(value),style=style.copy(color=uiTextColor(muted)),maxLines=1,overflow=TextOverflow.Ellipsis,
                                modifier=Modifier.widthIn(max=100.dp).clickable{onValueChange(suggestion)}.semantics{contentDescription="Complete command from history"})
                        }
                    }
                })
            Box(Modifier.size(40.dp)
                .semantics { contentDescription=if(canInterrupt) "Enter; long press to interrupt session" else "Enter" }
                .aksaraMotionCombinedClick(enabled=enabled || canInterrupt,onClickLabel="Enter",
                    onLongClickLabel=if(canInterrupt) "Interrupt session" else null,
                    onLongClick=if(canInterrupt) onInterrupt else null,
                    onClick={if(enabled) onEnter()}),contentAlignment=Alignment.Center) {
                AksaraSendGlyph(enabled || canInterrupt)
            }
        }
    }
}

@Composable
private fun CortexAction(label:String, icon:String?, modifier:Modifier=Modifier, enabled:Boolean=true, highlight:Boolean=false, onClick:()->Unit) {
    AksaraGlassSurface(modifier.aksaraBouncyClick(enabled=enabled,onClick=onClick),radius=24.dp,blur=1.dp,role=LiquidGlassRole.Floating,
        border=Color.Transparent) {
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            if(icon!=null) AksaraIcon(icon,Modifier.size(16.dp),if(enabled) gold else muted)
            if(label.isNotEmpty()) Text(label,color=if(enabled && label in setOf("GitHub","Packages","Doctor","Storage")) uiTextColor(pale) else if(enabled) uiAccent() else muted,fontSize=if(icon==null) 19.sp else 10.sp,maxLines=1,fontFamily=FluidityTypography.body,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)))
        }
    }
}

@Composable
private fun CortexTriNode(slot:CortexSlot,health:String,animate:Boolean) {
    val color=AksaraSemanticColour.status(health)
    val phase=remember { mutableFloatStateOf(0f) }
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val motion=aksaraAnimationsEnabled() && CortexAnimationAllowed()
    val pulsing=health in setOf("Active","Installing","Checking","Setup","Error","Degraded","Interrupted","Failed")
    LaunchedEffect(health,animate,motion,lifecycle) {
        phase.floatValue=0f
        if(pulsing&&animate&&motion) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(true) {
                phase.floatValue=(phase.floatValue+.25f)%(2f*Math.PI.toFloat())
                delay(32)
            }
        }
    }
    Box(Modifier.size(16.dp).semantics { contentDescription=slot.label+": "+health },contentAlignment=Alignment.Center) {
        if(pulsing&&animate&&motion) Canvas(Modifier.matchParentSize()) {
            val intensity=.12f+.16f*(.5f+.5f*sin(phase.floatValue))
            drawCircle(color.copy(alpha=intensity),radius=size.minDimension*.5f)
        }
        Canvas(Modifier.size(13.dp)) {
            drawCircle(color.copy(alpha=.16f),radius=size.minDimension*.45f)
            drawCircle(color,radius=size.minDimension*.42f,style=Stroke(1.dp.toPx()))
            drawCircle(color,radius=size.minDimension*.18f)
        }
    }
}

@Composable
private fun CortexModal(title:String,onClose:()->Unit,runtimeEmpty:Boolean=false,content:@Composable ColumnScope.()->Unit) {
    val preferred = if(runtimeEmpty) androidx.compose.ui.unit.Dp.Unspecified else when(title) {
        "Settings","System Monitor","About Cortex" -> androidx.compose.ui.unit.Dp.Unspecified
        "SSH" -> androidx.compose.ui.unit.Dp.Unspecified
        "Tutorial Library" -> 620.dp
        "Cortex HUB" -> 310.dp
        "Account","Keyboard","Ubuntu","OpenCode","Hermes","Report a Problem","Smart Clipboard","Diagnostic","Monitor Runtime","Dependency Inventory","Runtime Event Journal" -> 530.dp
        "Privacy" -> 530.dp
        "Storage" -> 515.dp
        "Packages","Doctor" -> 530.dp
        "Runtime","GitHub","Saved Output" -> 445.dp
        else -> 260.dp
    }
    AksaraGlassModal(onClose=onClose,preferredHeight=preferred,border=Color.Transparent,bottomAligned=title=="SSH"&&LocalFluidityIme.current,imeAware=title=="SSH",refinedWallpaperOptics=title in setOf("Settings","Cortex HUB","Tutorial Library","Smart Clipboard","About Cortex"),sound=true) {
        val compact=runtimeEmpty || title in setOf("Settings","System Monitor","About Cortex") || title=="SSH"
        Column((if(compact)Modifier.fillMaxWidth() else Modifier.fillMaxSize()).padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(AksaraSpacing.modalContentGap)) {
            AksaraDialogHeader(if(title=="Doctor")"Cortex Doctor" else if(title=="Runtime")"Cortex Runtime" else if(title=="About Cortex")uiLabel("About","Tentang") else title,onClose,size=19f)
            // Tutorial Library owns a bounded LazyColumn; Smart Clipboard keeps its own scroll behavior.
            val bodyModifier=if(runtimeEmpty) Modifier.fillMaxWidth() else when(title) {
                "System Monitor","Settings","About Cortex" -> Modifier.fillMaxWidth()
                "Cortex HUB" -> Modifier.weight(1f,fill=false)
                "Tutorial Library" -> Modifier.weight(1f).fillMaxWidth()
                "SSH" -> Modifier.weight(1f,fill=false).fillMaxWidth()
                "Smart Clipboard" -> Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())
                else -> Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())
            }
            Column(bodyModifier,verticalArrangement=Arrangement.spacedBy(if(title=="System Monitor") 4.dp else 7.dp),content=content)
        }
    }
}

@Composable
private fun CortexModalAction(label:String,icon:String,onClick:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick),radius=13.dp,blur=4.dp,brush=GlassGradient,border=Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            AksaraIcon(icon,Modifier.size(17.dp),AksaraUnifiedGlass.primary,navigationInk=icon in setOf("opencode","hermes-agent"),directAsset=icon in setOf("opencode","hermes-agent"))
            Text(label,color=uiTextColor(pale),fontSize=12.sp,fontFamily=FluidityTypography.body,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)),modifier=Modifier.weight(1f))
        }
    }
}


internal data class CortexTutorialStep(val title:String,val explanation:String,val command:String="",val expected:String="")
internal data class CortexTutorial(val category:String,val title:String,val level:String,val introduction:String,val steps:List<CortexTutorialStep>)
private val cortexTutorials=listOf(
    CortexTutorial("Git & GitHub","Connect GitHub","Beginner → Advanced","Sambungkan Ubuntu kepada GitHub menggunakan SSH. Jangan kongsi private key atau access token.",listOf(
        CortexTutorialStep("1 · Install Git","Semak Git dahulu. Jika tiada, gunakan package manager Cortex yang disokong.","git --version","Versi Git dipaparkan. Jika tiada, buka Packages dan semak Git."),
        CortexTutorialStep("2 · Set identity","Nama dan e-mel ini akan dipaparkan pada commit.","git config --global user.name \"Your Name\"\ngit config --global user.email \"you@example.com\"","Semak dengan git config --global --list."),
        CortexTutorialStep("3 · Create SSH key","Bina key pair. Tetapkan passphrase jika boleh.","ssh-keygen -t ed25519 -C \"you@example.com\"","Private key kekal dalam id_ed25519; public key berakhir dengan .pub."),
        CortexTutorialStep("4 · Add public key","Salin public key sahaja dan tambah di GitHub → Settings → SSH and GPG keys.","cat ~/.ssh/id_ed25519.pub","Jangan upload private key."),
        CortexTutorialStep("5 · Verify connection","Uji authentication selepas public key ditambah.","ssh -T git@github.com","GitHub mengesahkan akaun. Mesej shell access disabled adalah normal."),
        CortexTutorialStep("6 · Clone repository","Gantikan USER dan REPOSITORY dengan nama sebenar.","git clone git@github.com:USER/REPOSITORY.git","Folder repository dimuat turun."),
        CortexTutorialStep("7 · First push","Commit perubahan dan push ke branch yang betul.","git add . && git commit -m \"Initial commit\" && git push -u origin main","Commit muncul pada GitHub jika push berjaya."),
        CortexTutorialStep("8 · Advanced: inspect remote","Semak URL remote dan branch sebelum operasi yang mengubah repo.","git remote -v && git branch --show-current","Pastikan remote dan branch betul.")
    )),
    CortexTutorial("Linux Fundamentals","Linux Fundamentals","Beginner → Intermediate","Kenali filesystem, direktori, permission dan package management.",listOf(
        CortexTutorialStep("Navigate folders","Lihat lokasi dan kandungan folder.","pwd && ls -lah","Path dan hidden files dipaparkan."),
        CortexTutorialStep("Create and move","Cipta folder projek dan masuk ke dalamnya.","mkdir -p ~/projects/demo && cd ~/projects/demo","Folder demo tersedia."),
        CortexTutorialStep("Inspect permissions","Lihat permission dan owner fail.","ls -l","Permission dipaparkan dalam bentuk rwx."),
        CortexTutorialStep("Preview package changes","Simulasikan pemasangan sebelum membuat perubahan pakej.","apt-get -s install git","Cadangan operasi dipaparkan; tiada perubahan pakej.")
    )),
    CortexTutorial("Python Development","Build with Python","Beginner → Advanced","Sediakan virtual environment supaya dependency projek tidak bercampur dengan sistem.",listOf(
        CortexTutorialStep("Check Python","Semak Python 3 dan pip.","python3 --version && python3 -m pip --version","Versi dipaparkan."),
        CortexTutorialStep("Create environment","Bina projek dan virtual environment.","mkdir -p ~/projects/python-demo && cd ~/projects/python-demo && python3 -m venv .venv","Folder .venv menyimpan dependency."),
        CortexTutorialStep("Activate","Aktifkan environment sebelum install package.","source .venv/bin/activate","Prompt shell biasanya menunjukkan (.venv)."),
        CortexTutorialStep("Install and freeze","Pasang dependency dan simpan versi.","python -m pip install requests && python -m pip freeze > requirements.txt","requirements.txt boleh digunakan semula.")
    )),
    CortexTutorial("Node.js Development","Build with Node.js","Beginner → Advanced","Bina projek JavaScript dengan package manifest dan dependency tempatan.",listOf(
        CortexTutorialStep("Check runtime","Semak Node.js dan npm.","node --version && npm --version","Versi dipaparkan."),
        CortexTutorialStep("Initialize project","Cipta folder dan package.json.","mkdir -p ~/projects/node-demo && cd ~/projects/node-demo && npm init -y","package.json menjadi manifest projek."),
        CortexTutorialStep("Install dependency","Pasang dependency tempatan.","npm install express","Dependency direkodkan dalam package.json."),
        CortexTutorialStep("Inspect scripts","Lihat scripts yang tersedia.","npm run","npm memaparkan scripts projek.")
    )),
    CortexTutorial("Android Development","Android Project Basics","Beginner → Advanced","Fahami struktur projek Android, Gradle dan pemeriksaan build.",listOf(
        CortexTutorialStep("Inspect project","Kenal pasti root project dan fail Gradle.","find . -maxdepth 2 -name 'settings.gradle*' -o -name 'build.gradle*'","Struktur Gradle dipaparkan."),
        CortexTutorialStep("Check Java","Semak JDK.","java -version","Versi Java dipaparkan."),
        CortexTutorialStep("List tasks","Semak task sebelum build.","./gradlew tasks","Senarai task projek dipaparkan."),
        CortexTutorialStep("Run tests","Jalankan unit tests.","./gradlew test","Build melaporkan test lulus atau gagal.")
    )),
    CortexTutorial("OpenCode","OpenCode Workflow","Beginner → Advanced","Rancang perubahan, semak diff dan kekalkan kawalan repository.",listOf(
        CortexTutorialStep("Open repository","Pastikan terminal berada di root repo.","pwd && git status --short","Lokasi dan working tree dapat dikenal pasti."),
        CortexTutorialStep("Launch OpenCode","Buka OpenCode dalam terminal semasa.","opencode","OpenCode bermula dalam direktori semasa."),
        CortexTutorialStep("Plan before edit","Minta pelan, fail terlibat, risiko dan ujian.","git status --short","Simpan baseline working tree."),
        CortexTutorialStep("Review changes","Audit diff dan whitespace.","git diff --check && git diff --stat","Skop perubahan dapat diaudit.")
    )),
    CortexTutorial("Hermes Agent","Hermes Agent Workflow","Beginner → Advanced","Mulakan Hermes dengan objektif jelas dan semak hasil sebelum menerimanya.",listOf(
        CortexTutorialStep("Check installation","Semak launcher Aksara.","aksara-agents status","Status launcher dipaparkan."),
        CortexTutorialStep("Run diagnostics","Semak integrasi sebelum tugasan.","aksara-agents doctor","Laporan readiness dipaparkan."),
        CortexTutorialStep("Define task","Nyatakan hasil, skop fail, larangan dan kriteria selesai.","git status --short","Working tree awal boleh dibandingkan."),
        CortexTutorialStep("Verify result","Semak diff dan ujian.","git diff --check && git status --short","Perubahan dapat diaudit.")
    )),
    CortexTutorial("AI & API Integration","Connect an AI API","Beginner → Advanced","Simpan API key dalam environment atau secret store. Jangan letak credential dalam source code atau log.",listOf(
        CortexTutorialStep("Prepare environment","Masukkan key melalui input shell yang tidak menulis nilai ke history.","read -rs AI_API_KEY; export AI_API_KEY","Input tidak dipaparkan. Jangan salin nilai sebenar ke clipboard."),
        CortexTutorialStep("Verify presence","Semak variable tanpa mencetak kandungannya.","test -n \"\$AI_API_KEY\" && echo 'API key configured'","Hanya status konfigurasi dipaparkan."),
        CortexTutorialStep("Provider request","Gunakan endpoint dan model rasmi provider.","","Rujuk dokumentasi provider untuk URL, headers dan schema."),
        CortexTutorialStep("Rotate exposed keys","Jika key terdedah, revoke dan cipta key baharu.","unset AI_API_KEY","Variable dibuang daripada shell semasa.")
    )),
    CortexTutorial("Server & Networking","Server & Networking Basics","Intermediate → Advanced","Periksa sambungan dan servis secara berperingkat.",listOf(
        CortexTutorialStep("Inspect interfaces","Lihat interface dan alamat IP.","ip addr","Interface aktif dipaparkan."),
        CortexTutorialStep("Check DNS","Semak resolusi domain.","getent hosts github.com","Alamat hasil resolusi dipaparkan."),
        CortexTutorialStep("Inspect ports","Semak servis yang sedang listen.","ss -tulpn","Port dan proses berkaitan dipaparkan."),
        CortexTutorialStep("Check services","Periksa proses tanpa mengandaikan systemd tersedia.","ps -eo pid,ppid,comm","Senarai proses yang boleh dilihat dipaparkan.")
    ))
)

@Composable
private fun CortexTutorialLibrary() {
    val context=LocalContext.current
    val english=uiLabel("en","ms")=="en"
    val tutorials=remember(context,english){(if(english)cortexTutorials.map{it.englishCopy()} else cortexTutorials.map{it.malayCopy()})+CortexAdvancedTutorials.load(context,english)}
    var query by remember { mutableStateOf("") }
    var selected by remember(english) { mutableStateOf<CortexTutorial?>(null) }
    var copied by remember { mutableStateOf("") }
    val matches=remember(query,tutorials){tutorials.filter{query.isBlank() || it.title.contains(query,true) || it.category.contains(query,true) || it.level.contains(query,true) || it.introduction.contains(query,true) || it.steps.any{step->step.command.contains(query,true)}}}
    if(selected==null) {
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            CortexSearchField(query,{query=it})
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                items(matches,key={it.category+":"+it.title}) { tutorial ->
                    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick { selected=tutorial },radius=14.dp,blur=3.dp,brush=GlassGradient,border=Color.Transparent) {
                        Column(Modifier.fillMaxWidth().padding(horizontal=13.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Text(tutorial.category,color=uiAccent(),fontSize=9.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
                            Text(tutorial.title,color=uiTextColor(pale),fontSize=13.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
                            Text(tutorial.introduction,color=uiTextColor(muted),fontSize=10.sp,lineHeight=15.sp,maxLines=3,overflow=TextOverflow.Ellipsis)

                        }
                    }
                }
                if(matches.isEmpty()) item { Text(uiLabel("No matching tutorials.","Tiada tutorial sepadan."),color=uiTextColor(pale),fontSize=11.sp,modifier=Modifier.padding(12.dp)) }
            }
        }
    } else {
        val tutorial=selected!!
        Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            Text(tutorial.title,color=uiTextColor(pale),fontSize=16.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
            Text(tutorial.introduction,color=uiTextColor(muted),fontSize=11.sp,lineHeight=17.sp)
            LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                items(tutorial.steps) { step ->
                    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,blur=3.dp,brush=GlassGradient,border=Color.Transparent) {
                        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(step.title,color=uiTextColor(pale),fontSize=12.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
                            Text(step.explanation,color=uiTextColor(muted),fontSize=10.sp,lineHeight=15.sp)
                            if(step.command.isNotBlank()) {
                                Text(step.command,color=uiTextColor(pale),fontFamily=FluidityTypography.mono,fontSize=10.sp,lineHeight=15.sp)
                                TextButton(onClick={CortexClipboardHistory.copy(context,step.title,step.command,persist=true);copied=step.title}) {
                                    Text(if(copied==step.title)uiLabel("Copied","Disalin") else uiLabel("Copy command","Salin arahan"),color=uiAccent())
                                }
                            }
                            if(step.expected.isNotBlank()) Text(uiLabel("Expected: ","Jangkaan: ") + step.expected,color=uiTextColor(muted),fontSize=9.sp,lineHeight=14.sp)
                        }
                    }
                }
            }
        }
    }
}

private data class CortexMetrics(val cpu:Float?,val memory:Float?,val storage:Float?,val availableRam:Long?,val availableStorage:Long?,val thermal:String,val governor:Boolean,val uptime:Long,val sampledAt:Long,val lowMemory:Boolean=false)
internal fun cortexAppCpuFraction(cpuDelta:Long,elapsed:Long,cores:Int):Float? =
    if(cpuDelta<0 || elapsed<500L || cores<1)null else (cpuDelta.toDouble()/(elapsed.toDouble()*cores)).coerceIn(0.0,1.0).toFloat()

/** One lifecycle-scoped measurement shared by compact header metrics and Runtime & Performance. */
@Composable private fun rememberCortexMetrics(readySince:Long):CortexMetrics? {
    val context=LocalContext.current.applicationContext
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var metrics by remember { mutableStateOf<CortexMetrics?>(null) }
    LaunchedEffect(lifecycle,readySince) {
        try {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var previousCpu=android.os.Process.getElapsedCpuTime()
                var previousTime=android.os.SystemClock.elapsedRealtime()
                metrics=null
                while(true) {
                    delay(1000)
                    val now=android.os.SystemClock.elapsedRealtime()
                    val cpu=android.os.Process.getElapsedCpuTime()
                    val cpuLoad=cortexAppCpuFraction(cpu-previousCpu,now-previousTime,Runtime.getRuntime().availableProcessors())
                    previousCpu=cpu;previousTime=now
                    metrics=withContext(Dispatchers.IO) {
                        val memory=runCatching {
                            val manager=requireNotNull(context.getSystemService(android.app.ActivityManager::class.java))
                            android.app.ActivityManager.MemoryInfo().also{manager.getMemoryInfo(it)}
                        }.getOrNull()
                        val disk=runCatching{android.os.StatFs(context.filesDir.absolutePath)}.getOrNull()
                        CortexMetrics(cpuLoad,
                            memory?.takeIf{it.totalMem>0}?.let{(1f-it.availMem.toFloat()/it.totalMem).coerceIn(0f,1f)},
                            disk?.takeIf{it.totalBytes>0}?.let{(1f-it.availableBytes.toFloat()/it.totalBytes).coerceIn(0f,1f)},
                            memory?.availMem,disk?.availableBytes,
                            runCatching{CortexThermalLabel(context)}.getOrDefault("Unknown"),
                            NativeResourceGovernor.allowExtraWork(context),if(readySince>0)(now-readySince).coerceAtLeast(0L) else 0L,
                            System.currentTimeMillis(),memory?.lowMemory==true)
                    }
                    delay(2000)
                }
            }
        } finally { metrics=null }
    }
    return metrics
}
@Composable
private fun CortexMonitor(active:Int,total:Int,status:String,readySince:Long,overlayReady:Boolean?,metrics:CortexMetrics?) {
    val context=LocalContext.current
    val appPss by produceState<Long?>(initialValue=null){
        value=withContext(Dispatchers.IO){
            android.os.Debug.MemoryInfo().also{android.os.Debug.getMemoryInfo(it)}.totalPss.toLong()
                .takeIf{it>0}?.times(1024L)
        }
    }
    val m=metrics
    if(m==null) Text(uiLabel("Waiting for runtime readings…","Menunggu bacaan runtime…"),color=uiTextColor(muted),fontSize=12.sp)
    else {
        CortexMeter("Aksara App CPU",m.cpu)
        CortexMeter("Device RAM",m.memory)
        CortexMeter("Storage Usage",m.storage)
        CortexStatusLine("Available RAM",m.availableRam?.let{android.text.format.Formatter.formatFileSize(context,it)} ?: "—")
        CortexStatusLine("Free Storage",m.availableStorage?.let{android.text.format.Formatter.formatFileSize(context,it)} ?: "—")
        CortexStatusLine("Sampled",java.text.DateFormat.getTimeInstance().format(java.util.Date(m.sampledAt)))
        CortexStatusLine("Thermal Status",m.thermal)
        CortexStatusLine("Resource Governor",if(m.governor) "Normal" else "Restricted",if(m.governor) AksaraSemanticColour.success else AksaraSemanticColour.warning)
        CortexStatusLine("Runtime Uptime",if(readySince>0) android.text.format.DateUtils.formatElapsedTime(m.uptime/1000) else "—")
    }
    CortexStatusLine(uiLabel("App PSS snapshot","Bacaan PSS aplikasi"),
        appPss?.let{android.text.format.Formatter.formatFileSize(context,it)}?:uiLabel("Unavailable","Tidak tersedia"))
    HorizontalDivider(color=glassEdge)
    CortexStatusLine("Active Sessions",active.toString(),gold)
    CortexStatusLine("Native ELF Loader",if(status=="Ready") "Verified" else status,AksaraSemanticColour.status(status))
    CortexStatusLine("Developer Overlay",when(overlayReady){true->"Verified";false->"Degraded";null->"Not Checked"},if(overlayReady==false) AksaraSemanticColour.warning else pale)
}

@Composable
private fun CortexMeter(label:String,value:Float?) {
    Row(Modifier.fillMaxWidth()) {
        AksaraText(label,Modifier.weight(1f),size=12f,color=uiTextColor(pale))
        AksaraText(value?.let { "${(it*100).toInt()}%" } ?: "N/A",size=12f,color=uiAccent())
    }
    if(value!=null) LinearProgressIndicator(progress={value},modifier=Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f),drawStopIndicator={})
}


@Composable
private fun CortexStatusLine(label:String,value:String,color:Color=pale) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        AksaraText(label,Modifier.weight(1f),size=12f,color=uiTextColor(muted))
        AksaraText(value,size=12f,color=uiTextColor(color),maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun CortexSearchField(value:String,onChange:(String)->Unit) {
    AksaraGlobalSearchField(
        value=value,
        onValueChange=onChange,
        modifier=Modifier.fillMaxWidth(),
        contentDescription=uiLabel("Search Cortex","Carian Cortex"),
        maxLength=120
    )
}

private fun CortexThermalLabel(context:Context):String = when(context.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus) {
    0 -> "Normal"; 1 -> "Light"; 2 -> "Moderate"; 3 -> "Severe"; 4 -> "Critical"; 5 -> "Emergency"; 6 -> "Shutdown"; else -> "Unknown"
}

@Composable
private fun CortexAnimationAllowed():Boolean {
    val context=LocalContext.current
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var allowed by remember { mutableStateOf(false) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            NativeResourceGovernor.observeExtraWork(context).collect { allowed=it }
        }
    }
    return allowed
}

@Composable
private fun CortexOrbit(status:String,accent:Color,modifier:Modifier=Modifier,animate:Boolean=true) {
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val allowed=CortexAnimationAllowed() && aksaraAnimationsEnabled()
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(lifecycle,status,animate,allowed) {
        if(animate && allowed && status in setOf("Ready","Checking","Installing")) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(true) { phase=(phase+8f)%360f; delay(40) }
        }
    }
    Box(modifier.semantics { contentDescription="Cortex Orbit · $status" },contentAlignment=Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r=size.minDimension*.45f
            drawCircle(accent.copy(alpha=.12f),r,style=Stroke(1.dp.toPx()))
            for (tilt in listOf(45f,-45f)) {
                rotate(tilt+phase,center) {
                    val top=Offset(center.x-r,center.y-r*.48f)
                    val oval=Size(r*2,r*.96f)
                    drawOval(accent.copy(alpha=.10f),top,oval,style=Stroke(4.dp.toPx()))
                    drawOval(accent.copy(alpha=.8f),top,oval,style=Stroke(1.dp.toPx()))
                    drawCircle(accent,2.2.dp.toPx(),Offset(center.x+r,center.y))
                }
            }
        }
        AksaraIcon("system-monitor",Modifier.fillMaxSize(.46f),uiIconAccent())
    }
}

@Composable
private fun CortexInitialization(status:String,install:CortexInstallTracker.View?,issue:String,modifier:Modifier=Modifier,onAgree:()->Unit,onRetry:()->Unit,onCancel:()->Unit) {
    val context=LocalContext.current
    val english=uiLabel("en","ms")=="en"
    val notice=remember(context,english){CortexPreviewRuntime.installationNotice(context,english)}
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Text("Cortex",color=uiTextColor(pale),fontFamily=FluidityTypography.heading,fontSize=18.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(600)))
        Text("Ubuntu 26.04 ARM64 · Native ELF Loader",color=uiTextColor(muted),fontSize=12.sp)
        if(install==null) {
            if(issue.isNotBlank())Text(issue,color=uiTextColor(muted),fontSize=12.sp)
            if(notice.isNotBlank())Text(notice,color=uiTextColor(muted),fontSize=12.sp)
            CortexModalAction(uiLabel("Install Ubuntu","Pasang Ubuntu"),"download",onAgree)
            return@Column
        }
        HorizontalDivider(color=glassEdge)
        val labels=mapOf(
            CortexInstallStage.DOWNLOAD to uiLabel("Downloading Ubuntu","Memuat turun Ubuntu"),
            CortexInstallStage.EXTRACT to uiLabel("Extracting filesystem","Mengekstrak sistem fail"),
            CortexInstallStage.CONFIGURE to uiLabel("Configuring environment","Mengkonfigurasi persekitaran"),
            CortexInstallStage.VERIFY to uiLabel("Verifying runtime","Mengesahkan runtime"),
            CortexInstallStage.PREPARE to uiLabel("Preparing workspace","Menyediakan ruang kerja"))
        install.stages.forEach{stage->
            val value=when(stage.status){
                CortexInstallTracker.Status.PENDING->"Pending"
                CortexInstallTracker.Status.RUNNING->"Running"
                CortexInstallTracker.Status.COMPLETED->"Completed"
                CortexInstallTracker.Status.FAILED->"Failed"
                CortexInstallTracker.Status.BUNDLED->"Completed"
            }
            val shown=uiStatusLabel(value)+if(stage.status==CortexInstallTracker.Status.BUNDLED)" · "+uiLabel("bundled","disertakan") else ""
            CortexStatusLine(labels.getValue(stage.stage),shown,if(stage.status==CortexInstallTracker.Status.FAILED)AksaraSemanticColour.error else if(stage.status==CortexInstallTracker.Status.RUNNING)uiAccent() else muted)
        }
        if(!install.failed&&!install.finished){
            // Measured progress only: the current stage's own fraction, otherwise an indeterminate indicator.
            val fraction=install.fraction
            if(fraction!=null)LinearProgressIndicator(progress={fraction},modifier=Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
            else LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
            val facts=listOfNotNull(
                install.bytesDone?.let{done->install.bytesTotal?.let{total->cortexBytes(done)+" / "+cortexBytes(total)}?:cortexBytes(done)},
                install.bytesPerSecond?.let{cortexBytes(it)+"/s"},
                cortexElapsedLabel(install.elapsedMs)+" "+uiLabel("elapsed","berlalu"),
                install.etaMs?.let{"≈ "+cortexElapsedLabel(it)+" "+uiLabel("left in this stage (estimate)","lagi bagi peringkat ini (anggaran)")})
            Text(facts.joinToString(" · "),color=uiTextColor(muted),fontSize=12.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)))
            if(status=="Installing")CortexModalAction(uiLabel("Cancel installation","Batalkan pemasangan"),"close",onCancel)
        }
        if(install.failed){
            if(issue.isNotBlank())Text(issue,color=AksaraSemanticColour.error,fontSize=12.sp)
            if(status=="Error")CortexModalAction(uiLabel("Retry","Cuba semula"),"refresh",onRetry)
        }
    }
}

private fun cortexBytes(bytes:Long):String=when{
    bytes>=1L shl 30->String.format(java.util.Locale.US,"%.2f GiB",bytes/1073741824.0)
    bytes>=1L shl 20->String.format(java.util.Locale.US,"%.1f MiB",bytes/1048576.0)
    else->String.format(java.util.Locale.US,"%d KiB",bytes/1024)
}

@Composable
private fun CortexRuntimeRequired(runtime:String,onRuntimeSetup:()->Unit){
    val label=when(runtime){
        "Setup"->uiLabel("Install Ubuntu","Pasang Ubuntu")
        "Error"->uiLabel("Repair Runtime","Baiki Runtime")
        "Stopped"->uiLabel("Start Runtime","Mulakan Runtime")
        "Installing"->uiLabel("View Installation","Lihat Pemasangan")
        else->uiLabel("View Runtime","Lihat Runtime")
    }
    CortexModalAction(label,if(runtime=="Setup")"download" else "refresh",onRuntimeSetup)
}

private data class CortexPackageGroup(val name:String,val packages:List<String>,val command:String)
private val cortexPackageGroups=listOf(
    CortexPackageGroup("Git & Essential",listOf("git","gh","openssh-client","curl","wget","nano"),"git gh openssh-client curl wget nano"),
    CortexPackageGroup("Language Runtime",listOf("python3","python3-venv","python3-pip","nodejs","npm"),"python3 python3-venv python3-pip nodejs npm"),
    CortexPackageGroup("Native Toolchain",listOf("gcc","g++","dpkg-dev","cmake","make","rustc","cargo"),"gcc g++ dpkg-dev cmake make rustc cargo"),
    CortexPackageGroup("Media & Utilities",listOf("ffmpeg","vim","tmux","htop","dnsutils"),"ffmpeg vim tmux htop dnsutils")
)

@Composable
private fun CortexPackagesPanel(runtime:String,command:(String)->Unit,onRuntimeSetup:()->Unit) {
    val context=LocalContext.current
    var versions by remember { mutableStateOf<Map<String,String>?>(null) }
    var selected by remember { mutableStateOf<CortexPackageGroup?>(null) }
    var query by remember { mutableStateOf("") }
    var issue by remember { mutableStateOf(false) }
    val resume = CortexResumeTick()
    LaunchedEffect(runtime,resume) {
        versions=null
        issue=false
        if(runtime=="Ready") {
            try {
                val result=CortexPanelProbe.packages(context)
                versions=CortexPanelProbe.packageAliases(result.lines.mapNotNull { line ->
                    val columns=line.split('\t')
                    if(columns.size==3 && columns[1].trim()=="ii") columns[0] to columns[2] else null
                }.toMap())
                issue=result.exit !in setOf(0,1)
            } catch(e:CancellationException){throw e} catch(_:Exception){issue=true}
        }
    }
    if(runtime!="Ready"){CortexRuntimeRequired(runtime,onRuntimeSetup);return}
    val inventory=versions
    Text(uiLabel("Developer Environment","Persekitaran Pembangun"),color=uiAccent(),fontSize=13.sp,fontFamily=FluidityTypography.heading)
    if(issue) Text(uiLabel("Inventory unavailable. Reopen the dialog to retry.","Inventory tidak tersedia. Buka semula dialog untuk cuba lagi."),color=uiAccent(),fontSize=11.sp)
    if(inventory==null&&!issue) LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
    if(selected==null) {
        for(group in cortexPackageGroups) {
            val count=inventory?.let{m->group.packages.count{it in m}}
            AksaraGlassSurface(Modifier.fillMaxWidth().clickable {selected=group;query=""},radius=13.dp,blur=4.dp,brush=GlassGradient,border=glassEdge) {
                Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraIcon(when(group.name){"Git & Essentials"->"repo-branch";"Language Runtime"->"code";"Native Toolchain"->"toolchain";else->"utilities"},Modifier.size(17.dp),gold)
                    Column(Modifier.weight(1f)) {
                        Text(group.name,color=uiTextColor(pale),fontSize=13.sp,fontWeight=FontWeight(AksaraVisualPolicy.opticalWeight(500)))
                    }
                    Text(packageCountLabel(count,group.packages.size),color=if(count==group.packages.size) green else gold,fontSize=11.sp)
                }
            }
        }
        if(inventory==null || cortexPackageGroups.any{g->g.packages.any{inventory?.containsKey(it)!=true}}) CortexModalAction("Install All Developer Tools","package"){command(CortexPreviewRuntime.packageCommand)}
    } else {
        val group=selected!!
        TextButton(onClick={selected=null}){Text(uiLabel("Back to Packages","Kembali ke Pakej"),color=uiAccent())}
        Text(group.name,color=uiAccent(),fontSize=14.sp,fontFamily=FluidityTypography.heading)
        CortexSearchField(query,{query=it})
        group.packages.filter{it.contains(query,true)}.forEach{pkg->
            CortexStatusLine(pkg,inventory?.get(pkg) ?: if(inventory==null) "Checking" else "Missing")
        }
        val missing=group.packages.filter{inventory?.containsKey(it)!=true}
        if(inventory!=null && missing.isNotEmpty()) CortexModalAction("Install Missing Packages","package"){command("sudo apt-get update && sudo apt-get install --no-remove -y "+missing.joinToString(" "))}
    }
}

/** Local credential presence is not proof of a successful GitHub network connection. */
@Composable
private fun CortexHubGitHubStatus(runtime:String):String {
    val context=LocalContext.current
    val resume=CortexResumeTick()
    var status by remember(runtime,resume){mutableStateOf(if(runtime=="Ready")"Checking" else "Not connected")}
    LaunchedEffect(runtime,resume){
        if(runtime=="Ready")try{
            val local=CortexPanelProbe.github(context,false)
            status=when{
                local.lines.any{it=="auth\tConfigured"} -> "Configured"
                local.lines.any{it=="auth\tNot Configured"} -> "Not connected"
                else -> "Unknown"
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){status="Unknown"}
    }
    return uiStatusLabel(status)
}

@Composable
private fun CortexGitHubPanel(runtime:String,command:(String)->Unit,onRuntimeSetup:()->Unit) {
    val context=LocalContext.current
    var local by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var account by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var verify by remember { mutableIntStateOf(0) }
    val resume = CortexResumeTick()
    LaunchedEffect(runtime,resume) {
        local=emptyMap()
        account=null
        if(runtime=="Ready") try {
            local=CortexPanelProbe.github(context,false).lines.mapNotNull{line->line.split('\t',limit=2).takeIf{it.size==2}?.let{it[0] to it[1]}}.toMap()
        } catch(e:CancellationException){throw e} catch(_:Exception){local=mapOf("auth" to "Unknown")}
    }
    LaunchedEffect(verify,runtime) {
        if(verify>0&&runtime=="Ready") {
            busy=true
            try {account=CortexPanelProbe.github(context,true).lines.firstOrNull{it.startsWith("account\t")}?.substringAfter('\t') ?: "Verification Failed"}
            catch(e:CancellationException){throw e}catch(_:Exception){account="Verification Failed"}finally{busy=false}
        }
    }
    if(runtime!="Ready"){CortexRuntimeRequired(runtime,onRuntimeSetup);return}
    Text(uiLabel("Connection Status","Status Sambungan"),color=uiAccent(),fontSize=13.sp,fontFamily=FluidityTypography.heading)
    for((key,label) in listOf("git" to "Git Runtime","gh" to "GitHub CLI","auth" to "Authentication","helper" to "Credential Helper","ssh" to "SSH Client")) {
        val value=local[key] ?: "Checking"
        CortexStatusLine(label,value)
    }
    account?.let{CortexStatusLine("GitHub Account",it,if(it=="Verification Failed") AksaraSemanticColour.error else pale)}
    if(local["gh"]=="Missing") CortexModalAction("Install GitHub CLI","package"){command("sudo apt-get update && sudo apt-get install --no-remove -y gh git")}
    if(local["gh"]=="Detected"&&local["auth"]=="Not Configured") CortexModalAction("Connect GitHub","key"){command("PATH=/usr/local/bin:/usr/bin:/bin gh auth login --hostname github.com --web --git-protocol https")}
    if(local["auth"]=="Configured"&&local["helper"]!="Configured") CortexModalAction("Setup Git Credentials","settings"){command(CortexPreviewRuntime.credentialCommand)}
    if(local["git"]=="Detected") {
        CortexModalAction("Open Projects Folder","cortex-folder") {
            command("mkdir -p \"\$HOME/projects\" && cd \"\$HOME/projects\" && printf 'Projects: %s\\n' \"\$PWD\"")
        }
        CortexModalAction("Trust Current Repository","shield"){command(CortexPreviewRuntime.trustCommand)}
    }
    if(local["auth"]=="Configured") {
        TextButton(enabled=!busy,onClick={verify++}){Text(if(busy)"Verifying…" else "Verify Connection",color=uiAccent())}
        CortexModalAction("Logout GitHub","arrow-right"){command("gh auth logout --hostname github.com")}
    }
}

/** The last health report of this process: reopening Doctor shows it instead of starting another run. */
private object CortexDoctorMemory {
    @Volatile var report:CortexDoctorHealth.Report?=null
}

@Composable
private fun cortexHealthColour(status:CortexDoctorHealth.Status?)=when(status) {
    CortexDoctorHealth.Status.PASSED -> AksaraSemanticColour.success
    CortexDoctorHealth.Status.FAILED -> AksaraSemanticColour.error
    CortexDoctorHealth.Status.LIMITED -> AksaraSemanticColour.warning
    else -> AksaraUnifiedGlass.secondary
}

/**
 * Cortex Doctor: runtime health only. One action runs every check of the four categories (Runtime, Development,
 * Package Management, Network); each category shows one status and opens its evidence in place. Nothing runs until
 * the person asks, and nothing is repaired automatically: the repairs below are separate, consented utilities.
 */
@Composable
private fun CortexDoctorPanel(runtime:String,command:(String)->Unit,recheck:()->Unit,onInventory:()->Unit,onJournal:()->Unit) {
    val context=LocalContext.current
    if(runtime!="Ready"){CortexRuntimeRequired(runtime,recheck);return}
    var report by remember { mutableStateOf(CortexDoctorMemory.report) }
    var request by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf<CortexDoctorHealth.Report?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        if(request<=0) return@LaunchedEffect
        var seen=emptyList<String>()
        // Every outcome replaces the previous report: an earlier pass can never stand in for this run.
        fun record(parsed:CortexDoctorHealth.Report){report=parsed;CortexDoctorMemory.report=parsed}
        running=true;live=null
        try {
            val result=CortexPanelProbe.health(context){lines->seen=lines;live=CortexDoctorHealth.parse(lines,0,running=true)}
            val parsed=CortexDoctorHealth.parse(result.lines,result.exit,stopped=result.stopped)
            record(parsed)
            // Completion sound only for a run that finished with every category's evidence and no failure.
            AksaraFeedback.play(context,if(parsed.complete&&parsed.categories.none{it.status==CortexDoctorHealth.Status.FAILED}) AksaraSound.COMPLETE else AksaraSound.ERROR)
        } catch(e:CancellationException){
            // Cancel stops the run and its child processes (CortexPanelProbe); it is reported as Cancelled, not failed.
            record(CortexDoctorHealth.parse(seen,-1,cancelled=true))
            throw e
        } catch(e:Exception){
            record(CortexDoctorHealth.parse(seen,-1,stopped="Doctor could not run: "+(e.message?.take(200)?:e.javaClass.simpleName)))
            AksaraFeedback.play(context,AksaraSound.ERROR)
        } finally{running=false;live=null}
    }
    val shown=if(running) live else report
    AksaraSettingsCluster {
        if(running) LinearProgressIndicator(modifier=Modifier.fillMaxWidth().height(2.dp),color=AksaraUnifiedGlass.primary,trackColor=AksaraUnifiedGlass.muted.copy(alpha=.18f))
        CortexDoctorHealth.CATEGORIES.forEach { name ->
            val category=shown?.categories?.firstOrNull{it.name==name}
            val evidence=category?.evidence.orEmpty()
            val status=when {
                running && category?.finished!=true && category?.status!=CortexDoctorHealth.Status.FAILED -> "Running"
                else -> category?.status?.label ?: CortexDoctorHealth.Status.NOT_TESTED.label
            }
            val open=expanded==name
            Column(Modifier.fillMaxWidth().then(if(aksaraMotionAllowed()) Modifier.animateContentSize(spring(dampingRatio=.9f,stiffness=650f)) else Modifier)) {
                Row(Modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick(enabled=evidence.isNotEmpty()){expanded=if(open) null else name}.padding(vertical=5.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    AksaraText(name,Modifier.weight(1f),size=13f,weight=500)
                    AksaraText(status,size=11.5f,weight=600,color=if(status=="Running") AksaraUnifiedGlass.secondary else cortexHealthColour(category?.status))
                }
                if(!open && category!=null && category.reason.isNotBlank() && category.status!=CortexDoctorHealth.Status.PASSED)
                    AksaraText(category.reason,Modifier.padding(bottom=6.dp),size=11f,line=15f,weight=450,color=AksaraUnifiedGlass.secondary,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if(open) androidx.compose.foundation.text.selection.SelectionContainer {
                    Column(Modifier.fillMaxWidth().padding(bottom=8.dp),verticalArrangement=Arrangement.spacedBy(7.dp)) {
                        evidence.forEach { item ->
                            Column(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    AksaraText(item.label,Modifier.weight(1f),size=12f,weight=500,color=AksaraUnifiedGlass.primary)
                                    AksaraText(item.status.label,size=11f,weight=550,color=cortexHealthColour(item.status))
                                }
                                if(item.detail.isNotBlank()) AksaraText(item.detail,size=11f,line=15f,color=AksaraUnifiedGlass.secondary)
                            }
                        }
                    }
                }
            }
        }
        if(!running) report?.problem?.let { AksaraText(if(report?.cancelled==true) "Cancelled. Categories the run did not finish are Not Tested." else "$it. Categories the run did not finish are Not Tested.",
            Modifier.padding(bottom=6.dp),size=11f,line=15f,color=if(report?.cancelled==true) AksaraUnifiedGlass.secondary else AksaraSemanticColour.warning) }
    }
    AksaraSettingsCluster {
        CortexDoctorControl("Run Diagnostics",if(running) "Cancel" else "Run") { if(running) request=0 else request++ }
        CortexDoctorControl("Dependency Inventory","View",onInventory)
        CortexDoctorControl("Runtime Event Journal","View",onJournal)
        // Repairs are separate utilities that only run after their own explicit consent prompt in the terminal.
        CortexDoctorControl("Repair APT","Run"){command("aksara-doctor --repair-apt")}
        if(CortexPreviewRuntime.hasWorkstation(context))
            CortexDoctorControl("Repair Workstation","Run"){command("aksara-doctor --repair-workstation")}
    }
}

@Composable
private fun CortexDoctorControl(title:String,action:String,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=43.dp).aksaraBouncyClick(onClick=onClick).padding(vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        AksaraText(title,Modifier.weight(1f),size=13f,weight=500)
        AksaraText(action,size=12f,weight=600,color=AksaraUnifiedGlass.primary)
    }
}

/** The agents' required programs, each run once (`aksara-doctor --dependencies`). */
@Composable
private fun CortexDependencyInventory() {
    val context=LocalContext.current
    var request by remember { mutableIntStateOf(1) }
    var running by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<CortexDoctorHealth.Evidence>>(emptyList()) }
    var exit by remember { mutableStateOf<Int?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(request) {
        running=true;exit=null;problem=null
        try {
            val result=CortexPanelProbe.dependencies(context){lines=CortexDoctorHealth.inventory(it)}
            lines=CortexDoctorHealth.inventory(result.lines);exit=result.exit
            problem=result.stopped ?: if(result.exit!=0&&lines.none{it.status!=CortexDoctorHealth.Status.PASSED})
                "The inventory exited with code ${result.exit}"+(result.lines.firstOrNull{!it.startsWith("[")}?.let{": "+it.take(200)}?:"") else null
        } catch(e:CancellationException){throw e}
        catch(e:Exception){exit=70;problem="The inventory could not run: "+(e.message?.take(200)?:e.javaClass.simpleName)}
        finally{running=false}
    }
    AksaraSettingsCluster {
        if(running) LinearProgressIndicator(modifier=Modifier.fillMaxWidth().height(2.dp),color=AksaraUnifiedGlass.primary,trackColor=AksaraUnifiedGlass.muted.copy(alpha=.18f))
        val passed=lines.count{it.status==CortexDoctorHealth.Status.PASSED}
        Row(Modifier.fillMaxWidth().heightIn(min=43.dp).padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
            AksaraText("Verified",Modifier.weight(1f),size=13f,weight=500)
            AksaraText(if(running&&lines.isEmpty()) "Running" else "$passed / ${lines.size}",size=11f,weight=550,
                color=if(exit==0&&problem==null&&lines.isNotEmpty()&&passed==lines.size) AksaraSemanticColour.success else if(exit!=null&&exit!=0) AksaraSemanticColour.error else AksaraUnifiedGlass.secondary)
        }
        problem?.let { AksaraText("$it. The list may be incomplete.",Modifier.padding(bottom=6.dp),size=10.5f,line=14.5f,color=AksaraSemanticColour.warning) }
        androidx.compose.foundation.text.selection.SelectionContainer {
            Column(Modifier.fillMaxWidth().padding(bottom=6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                lines.forEach { item ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        AksaraText(item.label,Modifier.weight(1f),size=11.5f,weight=500,color=AksaraUnifiedGlass.primary)
                        AksaraText(item.status.label,size=10.5f,color=cortexHealthColour(item.status))
                    }
                    if(item.detail.isNotBlank()) AksaraText(item.detail,size=10.5f,color=AksaraUnifiedGlass.secondary)
                }
            }
        }
    }
    if(!running) CortexDoctorControl("Dependency Inventory","Run Again"){request++}
}


/** Refresh local inventory on foreground return, including Android permission screens. */
@Composable
private fun CortexResumeTick():Int {
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer=androidx.lifecycle.LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_RESUME) tick++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return tick
}

private data class CortexStorageSnapshot(val granted:Boolean,val total:Long,val free:Long)

@Composable
private fun CortexStorageStatus():CortexStorageSnapshot? {
    val context=LocalContext.current
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf<CortexStorageSnapshot?>(null) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while(true) {
                status=withContext(Dispatchers.IO) {
                    runCatching {
                        val stat=android.os.StatFs(context.filesDir.absolutePath)
                        CortexStorageSnapshot(android.os.Environment.isExternalStorageManager(),stat.totalBytes,stat.availableBytes)
                    }.getOrNull()
                }
                delay(3000)
            }
        }
    }
    return status
}

/** Reuse Cortex's existing Storage browser and validated export path, not a second file manager. */
@Composable
internal fun CortexSharedWorkspace(onClose:()->Unit,onAttach:(Uri)->Unit) {
    val context=LocalContext.current
    val vm=remember { CortexSessionOwner.model(context.applicationContext as Application) }
    val scope=rememberCoroutineScope()
    var folder by rememberSaveable { mutableStateOf("") }
    var exportPath by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var staging by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var artifactView by remember { mutableStateOf(false) }
    val artifacts by produceState<List<Pair<String,my.aksara.nativeapp.feature.chat.AutonomousArtifacts.Artifact>>>(emptyList(),artifactView,revision) {
        if(artifactView)value=withContext(Dispatchers.IO){
            val root=File(context.filesDir,"autonomous-artifacts")
            if(java.nio.file.Files.isSymbolicLink(root.toPath())) emptyList()
            else root.listFiles().orEmpty().sortedByDescending{it.lastModified()}.take(100).mapNotNull{entry->
                my.aksara.nativeapp.feature.chat.AutonomousArtifacts.lookup(context,entry.name)?.let{entry.name to it}
            }
        }
    }
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->uri?.let(vm::importDocument);revision++}
    val exporter=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->uri?.let{vm.exportDocument(exportPath,it)}}
    AksaraGlassModal(onClose=onClose,preferredHeight=650.dp) {
        Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader("Shared Workspace",onClose)
            if(error.isNotBlank())Text(error,color=uiTextColor(pale),fontSize=12.sp)
            if(staging)LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f))
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                TextButton(onClick={artifactView=false}) { Text(uiLabel("Linux Files","Fail Linux"),color=if(!artifactView)uiAccent() else muted) }
                TextButton(onClick={artifactView=true}) { Text(uiLabel("Chat Artifacts","Artifak Chat"),color=if(artifactView)uiAccent() else muted) }
            }
            if(artifactView) {
                if(artifacts.isEmpty())Text(uiLabel("No artifacts","Tiada artifak"),color=uiTextColor(muted),fontSize=12.sp)
                LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    items(artifacts,key={it.first}){(id,artifact)->
                        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,role=LiquidGlassRole.Row,border=Color.Transparent){
                            Column(Modifier.fillMaxWidth().padding(10.dp)){
                                Text(artifact.file.name,color=uiTextColor(pale),fontSize=12.sp)
                                Text(android.text.format.Formatter.formatFileSize(context,artifact.file.length()),color=uiTextColor(muted),fontSize=10.sp)
                                Row {
                                    TextButton(enabled=!staging&&artifact.file.length()<=256L*1024*1024,onClick={
                                        scope.launch {
                                            staging=true
                                            try {
                                                val verified=requireNotNull(my.aksara.nativeapp.feature.chat.AutonomousArtifacts.lookup(context,id))
                                                val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".autonomous.files",verified.file)
                                                onAttach(uri)
                                            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"Unable to attach"}
                                            finally{staging=false}
                                        }
                                    }){Text(uiLabel("Attach to Chat","Lampirkan ke Chat"),color=uiAccent())}
                                    TextButton(enabled=!staging&&artifact.file.length()<=256L*1024*1024,onClick={
                                        scope.launch {
                                            staging=true
                                            try {
                                                val verified=requireNotNull(my.aksara.nativeapp.feature.chat.AutonomousArtifacts.lookup(context,id))
                                                val uri=androidx.core.content.FileProvider.getUriForFile(context,context.packageName+".autonomous.files",verified.file)
                                                error=CortexPreviewRuntime.importFile(context,uri)
                                                folder="aksara-imports";artifactView=false;revision++
                                            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:"Unable to import"}
                                            finally{staging=false}
                                        }
                                    }){Text("Import to Linux",color=uiAccent())}
                                }
                            }
                        }
                    }
                }
            } else key(revision){
                CortexStorageBrowser(vm,folder,{folder=it},{importer.launch(arrayOf("*/*"))},{entry->
                    exportPath=entry.relative;exporter.launch(entry.name)
                },onAttach={entry->
                    if(!staging)scope.launch {
                        staging=true
                        try { onAttach(CortexArtifacts.shareUri(context,entry.relative)) }
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){error=e.message?:"Unable to attach file"}
                        finally{staging=false}
                    }
                })
            }
        }
    }
}
