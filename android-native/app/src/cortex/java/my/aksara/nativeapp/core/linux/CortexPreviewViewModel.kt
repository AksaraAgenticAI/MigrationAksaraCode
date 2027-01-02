package my.aksara.nativeapp.core.linux

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import my.aksara.nativeapp.core.design.*
import androidx.compose.ui.graphics.Color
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
import java.io.File

/** Terminal and OpenCode: the most sessions the workspace can hold. */
internal const val MAX_CORTEX_SESSIONS = 2

internal enum class CortexSlot(val label:String,val icon:String,val purpose:String) {
    MAIN("Main Session","terminal","Ubuntu · Git · Developer Toolkit"),
    OPENCODE("OpenCode","opencode","Agentic coding · Debugging · Project development")
}

internal object CortexSessionOwner {
    private val store = ViewModelStore()
    // Read-only Explorer can observe the existing workspace without creating a VM, PTY or installer.
    private var existing:CortexPreviewViewModel?=null
    fun model(app: Application): CortexPreviewViewModel =
        ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(app))[CortexPreviewViewModel::class.java].also{existing=it}
    internal fun peek():CortexPreviewViewModel?=existing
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
    var detail by mutableStateOf("Checking Cortex ARM64…")
        private set
    // Fixed identities: each slot owns its own lazily launched PTY.
    private val sessions = mutableStateMapOf<CortexSlot,TerminalSession>()
    // Keep command drafts in memory only across workspace switches, never in saved-instance state.
    internal var mainDraft by mutableStateOf("")
    internal var openDraft by mutableStateOf("")
    internal var automaticDraft by mutableStateOf("")
    internal var automaticEngineering by mutableStateOf(false)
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
        if(operation in setOf("provider","setup","update","repair","install"))nativeAgents.invalidateVerification(slot)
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
    private fun agentId(slot:CortexSlot)=if(slot==CortexSlot.OPENCODE) "opencode" else error("No agent in "+slot.name)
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
            updateRuntimeLease()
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
    private var mainInterrupted = CortexSlot.MAIN.name in interruptedSlots
    private var journalSlots: Set<String> = interruptedSlots

    private fun publishSessions() {
        val activeSlots = (sessions.filterValues { it.isRunning }.keys + nativeAgents.activeSlots()).map { it.name }.toSet()
        activeCount = activeSlots.size
        if (activeSlots != journalSlots) {
            journalSlots = activeSlots
            sessionJournal.edit().putStringSet("active_slots",activeSlots).apply()
        }
        updateRuntimeLease()
    }

    private var launchingTerminal = false
    private var runtimeEpoch = 0L
    private fun updateRuntimeLease() {
        val active = (sessions.filterValues { it.isRunning }.keys + nativeAgents.activeSlots()).size
        val operations = listOf(busy, launchingTerminal, backup.work != CortexBackup.Work.NONE, nativeAgents.hasQueueWork()).count { it }
        AksaraRuntimeService.update(getApplication<Application>(), active, operations)
    }

    private fun stopSession() {
        // A running check, installation or removal is cancelled; it stays busy until its worker has actually stopped,
        // so nothing can start over it in the meantime. Its own cleanup clears the flag.
        runtimeEpoch++
        runtimeJob?.cancel()
        backup.stop()
        releaseSessions()
        status = "Stopped"
        readySince = 0L
        detail = "Cortex is stopped. Nothing is running."
    }

    /** Ends every session, agent and connection, and forgets what only a running session gives meaning. */
    private fun releaseSessions() {
        composer.dropInterpretation()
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
        agentLaunchJob?.cancel()
        agentRefreshJob?.cancel()
        agentRefreshJob=null
        refreshPending=false
        agentLaunchJob=null
        val closing = sessions.values.toList()
        sessions.clear()
        closing.forEach { it.finishIfRunning() }
        terminal = null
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
    /** The Main Session shell the composer types into; null while anything else is in front. */
    internal fun composerTerminal():TerminalSession? = session?.takeIf{selectedSlot==CortexSlot.MAIN&&ssh.selected==null&&it.isRunning}
    internal val composer=CortexComposer(this,app,viewModelScope)
    internal val backup=CortexBackup(app,viewModelScope,::updateRuntimeLease)
    private fun automaticRoute(prompt:String):CortexSlot?{
        val slot=CortexSlot.OPENCODE
        if(status!="Ready"||busy||agentLaunchJob?.isActive==true||raw(slot)||rawActive(slot)||nativeAgents.activeSlots().isNotEmpty()||
            nativeAgents.queueRunning(slot)||nativeAgents.state(slot).pending!=null)return null
        return slot.takeIf(::readyForNativeRun)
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
    internal fun launchAgent(slot:CortexSlot,operation:String="run",project:CortexProject?=null) {
        if(project!=null&&(operation !in setOf("shell","agent","sftp","connect")||nativeAgents.queueRunning(slot)||status!="Ready"))return
        if((project==null&&operation !in setOf("run","provider")) || slot==CortexSlot.MAIN || busy || launchingTerminal || nativeAgents.isBusy(slot) || agentLaunchJob?.isActive==true || sessions[slot]?.isRunning==true) return
        val environment=ssh.selected
        val app=getApplication<Application>()
        val info = android.app.ActivityManager.MemoryInfo()
        app.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(info)
        val thermal = app.getSystemService(android.os.PowerManager::class.java).currentThermalStatus
        val resourceWarning = if(info.lowMemory || thermal >= android.os.PowerManager.THERMAL_STATUS_SEVERE)
            "Android reports low memory or high temperature; performance may drop." else null
        launchingTerminal = true
        updateRuntimeLease()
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
                        }else CortexPreviewRuntime.agentArgv(app,"-c","exec bash /usr/local/bin/aksara-agents "+operation+" "+agentId(slot)))
                }
                if(project!=null&&(selectedSlot!=slot||ssh.selected!=environment||nativeAgents.isBusy(slot)||nativeAgents.queueRunning(slot)))return@launch
                sessions.remove(slot)?.finishIfRunning()
                val next=TerminalSession(prepared.first,prepared.second,prepared.third,CortexPreviewRuntime.agentEnv(app),3000,this@CortexPreviewViewModel)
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
            finally { launchingTerminal=false; updateRuntimeLease() }
        }
    }
    internal fun agentMessage(slot:CortexSlot):String=agentErrors[slot] ?: agentExit[slot]?.let{"Session ended (exit $it). Launch again if needed."} ?: "Provider configuration is done in the agent CLI. Installed status is not proof of inference."

    fun checkRuntime() {
        if (busy || launchingTerminal || sessions[CortexSlot.MAIN]?.isRunning==true) return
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
            updateRuntimeLease()
            val current=session ?: return
            if((selectedSlot!=CortexSlot.MAIN && text.isNotEmpty()) || text.contains('\n') || text.contains('\t')) {
                // Keep the paste event and Enter distinct for interactive agent TUIs. Several lines for the shell go
                // the same way: a bracketed paste reaches Readline as one edit (no PS2 prompt per line) and Enter
                // runs it exactly as typed; heredocs and indentation are untouched, and a tab stays a tab instead of
                // asking Bash to complete the word before it. Where the program has not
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
        if (busy || launchingTerminal) return
        val app = getApplication<Application>()
        busy = true
        status = "Installing"
        installIssue = ""
        // Foreground lease: the installation continues while the app is in the background.
        updateRuntimeLease()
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
                    if(status == "Installing") startSession(developerReady)
                }
                if(status == "Stopped") return@launch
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
        if (busy || launchingTerminal) return
        busy = true
        status = "Checking"
        runtimeJob = viewModelScope.launch {
            try {
                releaseSessions()
                // What was selected or known lived in the Ubuntu being removed.
                selectedSlot = CortexSlot.MAIN
                automaticEngineering = false
                lastTaskSlot = null
                terminalInFront = true
                readySince = 0L
                withContext(Dispatchers.IO) { CortexPreviewRuntime.uninstall(getApplication()) }
                ssh.forget()
                installedAgents.putAll(CortexSlot.entries.filter { it != CortexSlot.MAIN }.associateWith { "Not Installed" })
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
        if (sessions[CortexSlot.MAIN]?.isRunning==true) return
        sessions.remove(CortexSlot.MAIN)?.finishIfRunning()
        val epoch=runtimeEpoch
        val profile=withContext(Dispatchers.IO){CortexProfileVault.selected(app,CortexSlot.MAIN)}
        if(epoch!=runtimeEpoch)return
        val shellEnv=CortexPreviewRuntime.agentEnv(app).associate{it.substringBefore("=") to it.substringAfter("=","")}.toMutableMap()
        // Provider credentials never enter the interactive shell environment;
        // only scoped agent processes receive them (CortexNativeAgentEngine).
        // Strip defensively in case the base environment ever gains one.
        listOf("OPENROUTER_API_KEY","OPENAI_API_KEY","ANTHROPIC_API_KEY","GOOGLE_GENERATIVE_AI_API_KEY","MISTRAL_API_KEY","AKSARA_NATIVE_PROVIDER_ENV").forEach(shellEnv::remove)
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
        detail = if(CortexPreviewRuntime.hasWorkstation(app)) "Full Workstation · Ubuntu and OpenCode are available; set up a provider if needed." else if (developerReady) "Ubuntu is ready. OpenCode installs missing tools automatically." else "Ubuntu passed; the glibc development overlay is incomplete. Close the session and run Doctor again."
        CortexPreviewRuntime.workstationWarning?.let { warning ->
            detail = "Ubuntu ready · Full Workstation Degraded. " + warning
        }
        if (mainInterrupted) {
            // Said once, for the first session of this process.
            mainInterrupted = false
            detail += " The previous session was interrupted; commands were not repeated."
        }
    }

    private val terminalPalette=CortexTerminalPalette.Owner()
    private val artifactTerminals=mutableSetOf<TerminalSession>()
    private var paletteAppearance:CortexTerminalPalette.Appearance?=null
    private fun applyTerminalPalette(appearance:CortexTerminalPalette.Appearance){
        if(paletteAppearance==appearance)return
        val defaults=com.termux.terminal.TerminalColors.COLOR_SCHEME.mDefaultColors
        val live=(sessions.values+artifactTerminals).mapNotNull{it.emulator?.mColors?.mCurrentColors}
        terminalPalette.apply(defaults,live,appearance)
        paletteAppearance=appearance
        refreshTerminalBackground()
        terminal?.invalidate()
    }

    /** Artifact preview PTYs use the same palette owner; registration happens
     * before their first native view attach, and disposal drops the session. */
    internal fun attachArtifactTerminal(view:TerminalView,session:TerminalSession,appearance:CortexTerminalPalette.Appearance){
        artifactTerminals.add(session)
        applyTerminalPalette(appearance)
        if(view.currentSession!==session)view.attachSession(session)
        refreshArtifactTerminal(view,session)
    }

    internal fun detachArtifactTerminal(session:TerminalSession){artifactTerminals.remove(session)}

    internal fun refreshArtifactTerminal(view:TerminalView,session:TerminalSession){
        val defaults=com.termux.terminal.TerminalColors.COLOR_SCHEME.mDefaultColors
        val current=session.emulator?.mColors?.mCurrentColors
        view.setBackgroundColor(terminalPalette.viewBackground(defaults,current))
        view.invalidate()
    }

    private fun refreshTerminalBackground(){
        val view=terminal?:return
        val current=view.currentSession?.emulator?.mColors?.mCurrentColors
        val defaults=com.termux.terminal.TerminalColors.COLOR_SCHEME.mDefaultColors
        view.setBackgroundColor(terminalPalette.viewBackground(defaults,current))
    }

    internal fun attach(view: TerminalView,appearance:CortexTerminalPalette.Appearance) {
        // Apply host defaults before attaching: even a lazily created emulator
        // starts with the correct scheme and OSC resets return to it.
        applyTerminalPalette(appearance)
        if(terminal === view && view.currentSession === session)return
        // A different view or session: a latch engaged for the previous one never applies here.
        modifiers.release()
        terminal = view
        view.setTerminalViewClient(this)
        session?.let { if (view.currentSession !== it) view.attachSession(it) }
        refreshTerminalBackground()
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
        composer.dropInterpretation()
        // Interrupt acts on what is in front: Ctrl+C in the shell, or the task (also stoppable from the Island).
        val task=lastTaskSlot?.takeIf{selectedSlot==CortexSlot.MAIN&&!terminalInFront&&nativeAgents.isBusy(it)}
        if(task!=null)nativeAgents.cancel(task)
        else if(selectedSlot!=CortexSlot.MAIN&&!raw(selectedSlot))nativeAgents.cancel(selectedSlot) else session?.takeIf { it.isRunning }?.write("\u0003")
    }
    fun clipboard(): List<String> = CortexClipboardHistory.read(getApplication<Application>())
    /** How the last import or export ended, for the Storage list; [storageRevision] moves when its files changed. */
    var storageNotice by mutableStateOf("")
        private set
    var storageRevision by mutableIntStateOf(0)
        private set
    fun importDocument(uri: Uri) {
        storageNotice = "Importing…"
        viewModelScope.launch {
            storageNotice = try { CortexPreviewRuntime.importFile(getApplication(), uri) }
                catch (e: CancellationException) { throw e } catch (e: Exception) { "Import failed: " + e.message.orEmpty().take(150) }
            storageRevision++
        }
    }
    fun exportDocument(relative: String, uri: Uri) {
        storageNotice = "Exporting…"
        viewModelScope.launch { storageNotice = try { CortexPreviewRuntime.exportFile(getApplication(), relative, uri); "Export completed." }
            catch (e: CancellationException) { throw e } catch (e: Exception) { "Export failed: " + e.message.orEmpty().take(150) } }
    }
    override fun onCleared() { stopSession(); AksaraRuntimeService.stopTerminal=null; super.onCleared() }
    // PTY output is never dropped: only coalesce the screen invalidation to the next display frame.
    private var pendingTerminalFrame: TerminalView? = null
    override fun onTextChanged(changedSession: TerminalSession) {
        if(session !== changedSession) return
        val view=terminal ?: return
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
    override fun onColorsChanged(session: TerminalSession) {
        session.emulator?.mColors?.mCurrentColors?.let { colors ->
            terminalPalette.observe(com.termux.terminal.TerminalColors.COLOR_SCHEME.mDefaultColors,colors)
        }
        if(this.session===session && terminal?.currentSession===session){refreshTerminalBackground();terminal?.invalidate()}
    }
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
    override fun onEmulatorSet() { refreshTerminalBackground(); terminal?.onScreenUpdated(); publishSessions() }
    override fun logError(tag: String, message: String) { android.util.Log.e(tag,message) }
    override fun logWarn(tag: String, message: String) { android.util.Log.w(tag,message) }
    override fun logInfo(tag: String, message: String) { android.util.Log.i(tag,message) }
    override fun logDebug(tag: String, message: String) { android.util.Log.d(tag,message) }
    override fun logVerbose(tag: String, message: String) { android.util.Log.v(tag,message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { android.util.Log.e(tag,message,e) }
    override fun logStackTrace(tag: String, e: Exception) { android.util.Log.e(tag,"Terminal",e) }
    init {
        for (slot in CortexSlot.entries) {
            if (slot != CortexSlot.MAIN && slot.name in interruptedSlots) {
                agentErrors[slot] = "The previous Android process stopped. Launch it again yourself; no task is repeated automatically."
            }
        }
        if (interruptedSlots.isNotEmpty()) {
            sessionJournal.edit().remove("active_slots").apply()
            journalSlots = emptySet()
        }
        AksaraRuntimeService.stopTerminal = { stopSession() }
        checkRuntime()
        // Another network has other name servers; programs already running read the file again at their next lookup.
        viewModelScope.launch(Dispatchers.IO) {
            CortexGuestNetwork.servers(app).collect {
                if (CortexPreviewRuntime.installed(app)) CortexGuestNetwork.refresh(app, org.cortex.terminal.runtime.Environment.getCortexRoot(app))
            }
        }
    }

}
