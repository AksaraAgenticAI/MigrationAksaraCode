package my.aksara.nativeapp.core.linux

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.view.InputDevice
import android.view.KeyCharacterMap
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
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
import my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity
import my.aksara.nativeapp.feature.chat.AksaraDialogHeader
import my.aksara.nativeapp.feature.chat.AksaraGlassModal
import my.aksara.nativeapp.feature.chat.AksaraModalStyle
import my.aksara.nativeapp.feature.chat.AksaraSettingsCluster
import my.aksara.nativeapp.feature.chat.AksaraSettingsRow
import my.aksara.nativeapp.feature.chat.LocalAccountSettings
import my.aksara.nativeapp.feature.chat.AksaraRuntimeJournal
import my.aksara.nativeapp.feature.chat.AksaraSelfDiagnostic
import my.aksara.nativeapp.feature.chat.NativeResourceGovernor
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
import java.io.File

private val red = Color(0xFF9B233C)
private val gold = AksaraUnifiedGlass.accent
private val pale = AksaraUnifiedGlass.primary
private val muted = AksaraUnifiedGlass.secondary
private val green = AksaraUnifiedGlass.ready
private val glassEdge = AksaraUnifiedGlass.edge
private val glassTint = Brush.verticalGradient(listOf(Color(0x850B1420), Color(0x750A121C)))
private val terminalTint = Brush.verticalGradient(listOf(Color(0xBD0B1420), Color(0xB30A121C)))
// Dialog surface uses shared AksaraGlassModal / DialogGradient from Main Chat.
private val shape = RoundedCornerShape(16.dp)
private const val MAX_CORTEX_SESSIONS = 3
internal enum class CortexSlot(val label:String,val icon:String,val purpose:String) {
    MAIN("Main Session","terminal","Ubuntu · Git · Developer Toolkit"),
    OPENCODE("OpenCode","code","Agentic coding · Debugging · Project development"),
    HERMES("Hermes Agent","brain","Autonomous tasks · Tools · Workflow");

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
    var progress by mutableIntStateOf(0)
        private set
    var initializationStage by mutableIntStateOf(0)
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
    internal val mainHistory=mutableStateListOf<String>()
    internal var selectedSlot by mutableStateOf(CortexSlot.MAIN)
        private set
    val session: TerminalSession? get() = sessions[selectedSlot]
    var activeCount by mutableIntStateOf(0)
        private set
    private val installedAgents=mutableStateMapOf<CortexSlot,String>()
    private val agentExit=mutableStateMapOf<CortexSlot,Int>()
    private val agentErrors=mutableStateMapOf<CortexSlot,String>()
    internal val nativeAgents=CortexNativeAgentController(app,viewModelScope){ publishSessions() }
    private val rawSlots=mutableStateMapOf<CortexSlot,Boolean>()
    private val rawOperations=mutableMapOf<CortexSlot,String>()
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
    internal fun requestNative(slot:CortexSlot,operation:String,prompt:String=""):Boolean {
        if(slot==CortexSlot.MAIN||status!="Ready"||busy||rawActive(slot)||agentLaunchJob?.isActive==true)return false
        if(operation=="run"&&!readyForNativeRun(slot))return false
        return nativeAgents.request(slot,operation,prompt)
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
            val found=withContext(Dispatchers.IO){CortexSlot.entries.filter{it!=CortexSlot.MAIN}.associateWith{CortexAgentRuntime.health(app,agentId(it))}}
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
    private var ctrl by mutableStateOf(false)
    private var alt by mutableStateOf(false)
    val extraCtrl get()=ctrl
    val extraAlt get()=alt
    fun resetExtraModifiers(){ctrl=false;alt=false}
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
        if(label=="Ctrl"){ctrl=!ctrl;return}
        if(label=="Alt"){alt=!alt;return}
        val view=terminal?:return
        val code=when(label){
            "Esc"->KeyEvent.KEYCODE_ESCAPE;"Tab"->KeyEvent.KEYCODE_TAB
            "Home"->KeyEvent.KEYCODE_MOVE_HOME;"End"->KeyEvent.KEYCODE_MOVE_END
            "PgUp"->KeyEvent.KEYCODE_PAGE_UP;"PgDn"->KeyEvent.KEYCODE_PAGE_DOWN
            "↑"->KeyEvent.KEYCODE_DPAD_UP;"↓"->KeyEvent.KEYCODE_DPAD_DOWN
            "←"->KeyEvent.KEYCODE_DPAD_LEFT;"→"->KeyEvent.KEYCODE_DPAD_RIGHT
            "Ins"->KeyEvent.KEYCODE_INSERT;"Del"->KeyEvent.KEYCODE_FORWARD_DEL
            else->return
        }
        val now=android.os.SystemClock.uptimeMillis()
        val meta=(if(ctrl)KeyEvent.META_CTRL_ON else 0) or (if(alt)KeyEvent.META_ALT_ON else 0)
        fun event(action:Int)=KeyEvent(now,now,action,code,0,meta,
            KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD,InputDevice.SOURCE_KEYBOARD)
        view.requestFocus()
        view.dispatchKeyEvent(event(KeyEvent.ACTION_DOWN))
        view.dispatchKeyEvent(event(KeyEvent.ACTION_UP))
        resetExtraModifiers()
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
        nativeAgents.cancelAll()
        runtimeJob?.cancel()
        agentLaunchJob?.cancel()
        agentRefreshJob?.cancel()
        agentRefreshJob=null
        refreshPending=false
        agentLaunchJob=null
        runtimeJob = null
        busy = false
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
        selectedSlot = slot
        if(slot!=CortexSlot.MAIN) refreshAgents()
        sessions[slot]?.let { next ->
            terminal?.let { if(it.currentSession !== next) it.attachSession(next) }
        }
        publishSessions()
    }

    internal fun resumeHermesApproval(){
        val slot=CortexSlot.HERMES
        val session=nativeAgents.state(slot).session
        if(!Regex("[A-Za-z0-9_.:-]{1,160}").matches(session)||nativeAgents.isBusy(slot)||nativeAgents.queueRunning(slot))return
        rawSlots[slot]=true
        launchAgent(slot,"resume-approval",session)
    }
    internal fun launchAgent(slot:CortexSlot,operation:String="run",resumeId:String="") {
        if(operation !in setOf("run","provider","execution-policy","resume-approval") || (operation in setOf("execution-policy","resume-approval")&&slot!=CortexSlot.HERMES) || (operation=="resume-approval"&&!Regex("[A-Za-z0-9_.:-]{1,160}").matches(resumeId)) || slot==CortexSlot.MAIN || busy || nativeAgents.isBusy(slot) || agentLaunchJob?.isActive==true || sessions[slot]?.isRunning==true) return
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
                    check(CortexPreviewRuntime.installed(app)) { "Pasang Ubuntu melalui Main Session dahulu." }
                    CortexPreviewRuntime.prepareAgentScripts(app)
                    Triple(CortexPreviewRuntime.runner(app).absolutePath,CortexPreviewRuntime.agentPath(app,CortexPreviewRuntime.home(app).absolutePath),
                        CortexPreviewRuntime.agentArgv(app,"-c","exec bash /usr/local/bin/aksara-agents "+operation+" "+agentId(slot)+if(operation=="resume-approval")" "+resumeId else ""))
                }
                sessions.remove(slot)?.finishIfRunning()
                val next=TerminalSession(prepared.first,prepared.second,prepared.third,CortexPreviewRuntime.agentEnv(app,slot==CortexSlot.HERMES),3000,this@CortexPreviewViewModel)
                agentExit.remove(slot)
                if(resourceWarning==null) agentErrors.remove(slot) else agentErrors[slot]=resourceWarning
                rawOperations[slot]=operation
                sessions[slot]=next
                if(selectedSlot==slot) terminal?.let{if(it.currentSession!==next)it.attachSession(next)}
                publishSessions()
            } catch(e:CancellationException){throw e}
            catch(e:Exception){agentErrors[slot]="Agent launch gagal: "+e.message.orEmpty().take(200);agentExit[slot]=-1}
        }
    }
    internal fun agentMessage(slot:CortexSlot):String=agentErrors[slot] ?: agentExit[slot]?.let{"Sesi tamat (exit $it). Launch semula jika perlu."} ?: "Konfigurasi provider dibuat dalam CLI agent. Status Installed bukan bukti inference."

    fun checkRuntime() {
        if (busy || sessions[CortexSlot.MAIN]?.isRunning==true) return
        sessions.remove(CortexSlot.MAIN)?.finishIfRunning()
        busy = true
        status = "Checking"
        runtimeJob = viewModelScope.launch {
            try {
                val installed = withContext(Dispatchers.IO) {
                    check(CortexPreviewRuntime.available(getApplication())) { "Cortex payload / ABI tidak tersedia." }
                    CortexPreviewRuntime.installed(getApplication())
                }
                if (installed) {
                    val developerReady = withContext(Dispatchers.IO) { CortexPreviewRuntime.verifyShell(getApplication()) }
                    startSession(developerReady)
                } else {
                    status = "Setup"
                    initializationStage = 0
                    progress = 0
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
            if(selectedSlot!=CortexSlot.MAIN && text.isNotEmpty()) {
                // Keep the paste event and Enter distinct for interactive agent TUIs.
                current.emulator?.paste(text) ?: current.write(text)
                current.write("\r")
            } else current.write(text + "\r")
        } else if (status=="Setup" && text.trim().equals("setuju", true)) {
            busy = true
            status = "Installing"
            my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("cortex.agent.ubuntu","installing")
            initializationStage = 1
            progress = 0
            detail = "Cortex Initialization · Installing"
            runtimeJob = viewModelScope.launch {
                try {
                    val developerReady = withContext(Dispatchers.IO) {
                        CortexPreviewRuntime.install(getApplication(), stage = { stage ->
                            viewModelScope.launch { if (status == "Installing") initializationStage = stage }
                        }) { percent ->
                            viewModelScope.launch { if (status == "Installing") progress = percent.coerceIn(0,100) }
                        }
                    }
                    startSession(developerReady)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { status = "Error"; detail = e.message.orEmpty().take(750) }
                finally { busy = false }
            }
        } else checkRuntime()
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
        initializationStage = 4
        developerOverlayReady = developerReady
        readySince = android.os.SystemClock.elapsedRealtime()
        refreshAgents()
        publishSessions()
        detail = if(CortexPreviewRuntime.hasWorkstation(app)) "Full Workstation · Ubuntu, OpenCode dan Hermes built-in; setup provider jika diperlukan." else if (developerReady) "Ubuntu siap digunakan. OpenCode dan Hermes memasang tool yang belum ada secara automatik." else "Ubuntu lulus; glibc development overlay belum lengkap. Tutup sesi dan cuba Doctor semula."
        CortexPreviewRuntime.workstationWarning?.let { warning ->
            detail = "Ubuntu sedia · Full Workstation Degraded. " + warning
        }
        if (CortexSlot.MAIN.name in interruptedSlots) detail += " Sesi terdahulu terhenti; command tidak diulang."
    }

    fun attach(view: TerminalView) {
        if(terminal === view && view.currentSession === session) return
        terminal = view
        view.setTerminalViewClient(this)
        session?.let { if (view.currentSession !== it) view.attachSession(it) }
        publishSessions()
    }
    fun detach(view: TerminalView) { if (terminal === view) terminal = null; if(pendingTerminalFrame === view) pendingTerminalFrame=null }
    fun dismissTerminalKeyboard() {
        terminal?.let { view ->
            (getApplication<Application>().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken,0)
            view.clearFocus()
        }
    }
    fun interrupt() { if(selectedSlot!=CortexSlot.MAIN&&!raw(selectedSlot))nativeAgents.cancel(selectedSlot) else session?.takeIf { it.isRunning }?.write("\u0003") }
    fun clipboard(): String {
        val app=getApplication<Application>()
        val manager=app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val current=manager.primaryClip?.let { clip ->
            (0 until clip.itemCount).mapNotNull { index ->
                clip.getItemAt(index).coerceToText(app)?.toString()?.takeIf { it.isNotBlank() }
            }
        }.orEmpty()
        val history=runCatching {
            val raw=app.getSharedPreferences("cortex_input",Context.MODE_PRIVATE).getString("clipboard_history","[]") ?: "[]"
            val json=org.json.JSONArray(raw)
            (0 until json.length()).mapNotNull { json.optString(it).takeIf(String::isNotBlank) }
        }.getOrDefault(emptyList())
        return (current + history).distinct().take(20).joinToString("\n\n").take(32000)
    }
    fun importDocument(uri: Uri) {
        viewModelScope.launch { detail = try { CortexPreviewRuntime.importFile(getApplication(), uri) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { "Import gagal: " + e.message.orEmpty().take(150) } }
    }
    fun exportDocument(relative: String, uri: Uri) {
        viewModelScope.launch { detail = try { CortexPreviewRuntime.exportFile(getApplication(), relative, uri); "Export selesai." }
            catch (e: CancellationException) { throw e } catch (e: Exception) { "Export gagal: " + e.message.orEmpty().take(150) } }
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
            detail = "Sesi tamat (exit " + runCatching { finishedSession.exitStatus }.getOrDefault(-1) + "). Tekan Enter untuk memulakan semula."
            if(session===finishedSession) terminal?.onScreenUpdated()
        }
        sessions.entries.firstOrNull{it.key!=CortexSlot.MAIN && it.value===finishedSession}?.let{ entry->
            val code=runCatching{finishedSession.exitStatus}.getOrDefault(-1)
            agentExit[entry.key]=code
            val finishedOperation=rawOperations.remove(entry.key)
            if(finishedOperation=="provider"&&code==0)rawSlots[entry.key]=false
            if(session===finishedSession) terminal?.onScreenUpdated()
            refreshAgents()
        }
        publishSessions()
    }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        (getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Aksara Cortex", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) {
        if (session != null && session === this.session && session.isRunning) {
            // Reject control sequences from clipboard; preserve tabs, Unicode and newlines.
            val text = clipboard().replace("\r\n","\n").replace('\r','\n')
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
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession) = false
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = ctrl
    override fun readAltKey() = alt
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() { terminal?.onScreenUpdated(); publishSessions() }
    override fun logError(tag: String, message: String) { android.util.Log.e(tag,message) }
    override fun logWarn(tag: String, message: String) { android.util.Log.w(tag,message) }
    override fun logInfo(tag: String, message: String) { android.util.Log.i(tag,message) }
    override fun logDebug(tag: String, message: String) { android.util.Log.d(tag,message) }
    override fun logVerbose(tag: String, message: String) { android.util.Log.v(tag,message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) { android.util.Log.e(tag,message,e) }
    override fun logStackTrace(tag: String, e: Exception) { android.util.Log.e(tag,"Terminal",e) }
}

@Composable
fun CortexPreviewScreen(onBack: () -> Unit, onDialogVisibilityChange: (Boolean) -> Unit) {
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
    val selectedSlot=vm.selectedSlot
    val mainSelected=selectedSlot==CortexSlot.MAIN
    val nativeSelected=!mainSelected && !vm.raw(selectedSlot)
    val nativeState=vm.nativeAgents.state(selectedSlot)
    val input=when(selectedSlot){CortexSlot.MAIN->vm.mainDraft;CortexSlot.OPENCODE->vm.openDraft;CortexSlot.HERMES->vm.hermesDraft}
    fun setInput(value:String){when(selectedSlot){CortexSlot.MAIN->vm.mainDraft=value;CortexSlot.OPENCODE->vm.openDraft=value;CortexSlot.HERMES->vm.hermesDraft=value}}
    var dialog by remember { mutableStateOf("") }
    var dialogOrigin by remember { mutableStateOf("") }
    val inputPreferences=remember(context){context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE)}
    var extraKeys by remember { mutableStateOf(inputPreferences.getBoolean("extra_keys",false)) }
    var clipboardPreview by remember { mutableStateOf("") }
    fun closeDialog(){
        clipboardPreview=""
        dialog=when {
            dialog in setOf("Runtime Event Journal","Self-Diagnostic") ->
                if(dialogOrigin=="Cortex Hub") "Doctor" else "Settings:Doctor"
            dialogOrigin=="Cortex Hub" && dialog in setOf("GitHub","Packages","Doctor","Storage") -> {
                dialogOrigin=""
                "Cortex Hub"
            }
            dialog.startsWith("Settings:") -> "Settings"
            else -> {
                dialogOrigin=""
                ""
            }
        }
    }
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
    val runtimeMetrics=rememberCortexMetrics(vm.readySince)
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
    LaunchedEffect(dialog,browserRequest) {
        val open = dialog.isNotEmpty() || browserRequest != null
        if (open) { vm.dismissTerminalKeyboard(); focus.clearFocus(force=true); keyboard?.hide() }
        onDialogVisibilityChange(open)
    }
    DisposableEffect(Unit) { onDispose { onDialogVisibilityChange(false) } }
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed()) { if(browserRequest!=null) browserRequest=null else if (dialog.isNotEmpty()) closeDialog() else onBack() }
    fun command(value: String) { vm.selectSlot(CortexSlot.MAIN); vm.mainDraft = value; dialog="" }
    val rootBackdrop=LocalWorkspaceWallpaperBackdrop.current
    val backdrop = rootBackdrop ?: remember { HazeState() }
    val scene = LocalWorkspaceSceneBackdrop.current ?: remember { HazeState() }
    val margins = aksaraDeviceMargins()
    val stateColor by animateColorAsState(when(vm.status) {
        "Ready" -> green; "Error" -> Color(0xFFE07A88); "Stopped" -> muted; else -> gold
    }, animationSpec=tween(160),label="Cortex status")
    val imeDensity=androidx.compose.ui.platform.LocalDensity.current
    val imeInsets=WindowInsets.ime
    val imeOpen by remember(imeInsets,imeDensity){derivedStateOf{imeInsets.getBottom(imeDensity)>0}}
    CompositionLocalProvider(LocalBackdrop provides backdrop, LocalGlassOutlineAccent provides null,LocalFluidityEnabled provides true,LocalFluidityIme provides imeOpen) {
    ProvideTextStyle(AksaraTypography.style(size=13f,line=18f,color=pale).copy(fontFamily=FluidityTypography.body)) {
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().then(if(dialog.isNotEmpty() || browserRequest!=null) Modifier.hazeSource(scene,zIndex=1f) else Modifier)) {
    if(rootBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(backdrop),ocean=true)
    Column(Modifier.fillMaxSize().imePadding().safeDrawingPadding().padding(horizontal=margins.horizontal)
        .padding(top=margins.top,bottom=margins.bottom),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth().height(58.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
            WorkspaceHeaderIcon("menu","Dashboard",{vm.dismissTerminalKeyboard();focus.clearFocus();keyboard?.hide();navigation?.today()})
            WorkspaceHeaderIcon("search","Command Library",{dialog="Command Library"})
            AksaraWorkspaceSwitch(true,Modifier.weight(1f))
            WorkspaceHeaderIcon("grid","Cortex Hub",{dialog="Cortex Hub"})
            WorkspaceHeaderIcon("settings","Settings",{dialog="Settings"})
        }
        WorkspaceLiveActivity(true)
        AksaraGlassSurface(Modifier.weight(1f).fillMaxWidth(),radius=24.dp,blur=0.dp,role=LiquidGlassRole.Content,border=Color.Transparent,surfaceTint=Color.Transparent) {
        Column(Modifier.fillMaxSize().padding(8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                CortexEngineSelector(selectedSlot,onSelect=vm::selectSlot)
                Spacer(Modifier.weight(1f))
                if(!mainSelected && vm.raw(selectedSlot)) {
                    Text("Native UI",color=uiAccent(),fontSize=11.sp,modifier=Modifier.clickable{vm.showNative(selectedSlot)}.padding(6.dp))
                    if(vm.rawActive(selectedSlot)) Text("Stop",color=uiAccent(),fontSize=11.sp,modifier=Modifier.clickable{vm.stopRaw(selectedSlot)}.padding(6.dp))
                    else Text("Relaunch",color=uiAccent(),fontSize=11.sp,modifier=Modifier.clickable{vm.launchAgent(selectedSlot)}.padding(6.dp))
                }
                if(mainSelected) CortexCompactMetrics(runtimeMetrics){dialog="Runtime"}
            }
            HorizontalDivider(color=glassEdge.copy(alpha=.45f))
            if (nativeSelected) {
                CortexNativeAgentPanel(selectedSlot,vm,Modifier.weight(1f).fillMaxWidth(),onArtifacts={storageFolder="aksara-agent-workspace/"+nativeState.workspace;dialog="Storage"})
            } else if (!mainSelected && vm.session==null) {
                CortexAgentSlotPreview(selectedSlot,vm.slotStatus(selectedSlot),vm.agentMessage(selectedSlot),Modifier.weight(1f).fillMaxWidth()){vm.launchAgent(selectedSlot)}
            } else if (vm.session != null) {
                AndroidView(factory={ ctx -> TerminalView(ctx,null).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 10f, ctx.resources.displayMetrics).toInt().coerceAtLeast(1))
                    setTypeface(ctx.resources.getFont(my.aksara.nativeapp.R.font.jetbrains_mono_regular))
                    isFocusable=true; isFocusableInTouchMode=true
                    vm.attach(this)
                } }, update={ vm.attach(it) }, onRelease={ vm.detach(it) }, modifier=Modifier.weight(1f).fillMaxWidth())
            } else {
                Column(Modifier.weight(1f).padding(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(vm.status in setOf("Setup","Installing")) {
                        CortexInitialization(vm.status,vm.initializationStage,vm.progress,Modifier.weight(1f))
                    } else {
                        Text("Cortex Engine · " + vm.status,color=uiAccent(),fontFamily=FluidityTypography.heading,fontSize=14.sp)
                        Text(vm.detail,color=uiTextColor(pale),fontSize=13.sp,modifier=Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()))
                        if(vm.status=="Error") TextButton(onClick={vm.checkRuntime()}) { Text("Try Again",color=uiAccent()) }
                    }
                }
            }
        }
        }
        if(extraKeys && !nativeSelected && vm.session?.isRunning==true) {
            listOf(listOf("Esc","Tab","Ctrl","Alt","Home","↑","End"),listOf("Ins","Del","PgUp","←","↓","→","PgDn","Keyboard")).forEach { keys ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                    keys.forEach { key ->
                        val active=(key=="Ctrl" && vm.extraCtrl)||(key=="Alt" && vm.extraAlt)
                        AksaraGlassSurface(Modifier.weight(1f).height(31.dp).aksaraBouncyClick { vm.extraKey(key) },radius=9.dp,border=if(active)uiAccent() else Color.Transparent) {
                            Box(Modifier.fillMaxSize().semantics { contentDescription=if(key=="Keyboard") "Show terminal keyboard" else key },contentAlignment=Alignment.Center){
                                Text(if(key=="Keyboard") "⌨" else key,color=if(active)uiAccent() else pale,fontSize=10.sp,maxLines=1)
                            }
                        }
                    }
                }
            }
        }
        CortexCommandBar(
            value=input,
            enabled=(!vm.busy && (mainSelected || if(nativeSelected) vm.status=="Ready" && !vm.rawActive(selectedSlot) && !vm.nativeAgents.isBusy(selectedSlot) && !vm.nativeAgents.queueRunning(selectedSlot) && nativeState.pending==null && vm.readyForNativeRun(selectedSlot) else vm.session?.isRunning==true)),
            placeholder=if(mainSelected) "Type a Command…" else if(nativeSelected) if(selectedSlot==CortexSlot.OPENCODE) "Describe Your Coding Task…" else "Give Hermes an Objective…" else "Agent Command…",
            syntaxHighlight=mainSelected,
            adaptive=nativeSelected,
            suggestion=if(mainSelected&&input.isNotBlank())mainHistory.lastOrNull{it.startsWith(input)&&it.length>input.length}.orEmpty() else "",
            onValueChange={setInput(it)},
            onPaste={clipboardPreview=vm.clipboard().filter { it == '\n' || it == '\t' || !Character.isISOControl(it) };dialog="Smart Clipboard"},
            onEnter={val value=input;if(nativeSelected){if(vm.requestNative(selectedSlot,"run",value))setInput("")}else{if(mainSelected&&vm.session?.isRunning==true&&value.matches(Regex("(?:ls|cd|pwd|git status|git log|df|free|uname|python3 --version|node --version|pnpm --version|aksara-doctor)(?:[ \\t][a-zA-Z0-9._/ -]*)?"))){mainHistory.remove(value);mainHistory.add(value);if(mainHistory.size>50)mainHistory.removeAt(0)};setInput("");vm.submit(value)}},
            onInterrupt={vm.interrupt()},
            canInterrupt=if(nativeSelected) vm.nativeAgents.isBusy(selectedSlot) else vm.session?.isRunning==true
        )
    }
    }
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
    if(dialog.isNotEmpty() && browserRequest==null) CortexModal(
        title=dialog.substringAfter("Settings:").let {
            when(dialog) {
                "Settings:Runtime" -> "System Monitor"
                "Command Library" -> "Command Library"
                "Cortex Hub" -> "Cortex Hub"
                else -> it
            }
        },
        onClose={closeDialog()}
    ) {
            when(dialog.removePrefix("Settings:")) {
                "Cortex Hub" -> AksaraSettingsCluster {
                    AksaraSettingsRow("GitHub","repo-branch",{dialogOrigin="Cortex Hub";dialog="GitHub"},iconColor=AksaraUnifiedGlass.primary)
                    AksaraSettingsRow("Browser","globe",{
                        vm.selectSlot(CortexSlot.MAIN)
                        vm.submit("aksara-browser")
                        dialog=""
                    },iconColor=Color.White)
                    AksaraSettingsRow("Packages","package",{dialogOrigin="Cortex Hub";dialog="Packages"},iconColor=AksaraUnifiedGlass.primary)
                    AksaraSettingsRow("Doctor","activity",{dialogOrigin="Cortex Hub";dialog="Doctor"},iconColor=AksaraUnifiedGlass.primary)
                    AksaraSettingsRow("Storage","cortex-folder",{dialogOrigin="Cortex Hub";dialog="Storage"},iconColor=AksaraUnifiedGlass.primary)
                }
                "Command Library" -> CortexCommandLibrary()
                "Settings" -> {
                    AksaraSettingsCluster {
                        AksaraSettingsRow("Account","user",{dialog="Settings:Account"},iconColor=AksaraUnifiedGlass.primary)
                        AksaraSettingsRow("Keyboard","keyboard",{dialog="Settings:Keyboard"},iconColor=AksaraUnifiedGlass.primary)
                    }
                    AksaraSettingsCluster {
                        AksaraSettingsRow("Ubuntu","terminal",{dialog="Settings:Ubuntu"},iconColor=AksaraUnifiedGlass.primary)
                        AksaraSettingsRow("OpenCode","code",{dialog="Settings:OpenCode"},iconColor=AksaraUnifiedGlass.primary)
                        AksaraSettingsRow("Hermes","brain",{dialog="Settings:Hermes"},iconColor=AksaraUnifiedGlass.primary)
                    }
                    AksaraSettingsCluster {
                        AksaraSettingsRow("System Monitor","gauge",{dialog="Settings:Runtime"},iconColor=AksaraUnifiedGlass.primary)
                    }
                    AksaraSettingsCluster { AksaraSettingsRow("About Cortex","info",{dialog="Settings:About Cortex"},iconColor=AksaraUnifiedGlass.primary) }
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
                    CortexProfiles(slot,canChange={!vm.busy && !vm.rawActive(slot)&&!vm.nativeAgents.isBusy(slot)&&!vm.nativeAgents.queueRunning(slot)&&vm.nativeAgents.state(slot).pending==null},onActivated={vm.nativeAgents.profileChanged(slot,it)},evidence=vm.nativeAgents.providerEvidence(slot))
                    CortexModalAction("Open "+slot.label,slot.icon){vm.selectSlot(slot);dialog=""}
                    if(slot!=CortexSlot.MAIN) CortexModalAction("Test Connection","network"){
                        vm.selectSlot(slot);dialog="";vm.requestNative(slot,"test","")
                    }
                }
                "About Cortex" -> {
                    AksaraGlassSurface(modifier=Modifier.fillMaxWidth(),radius=16.dp,border=Color.Transparent){
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Box(Modifier.size(52.dp),contentAlignment=Alignment.Center){
                                Image(
                                    painter=painterResource(R.drawable.ubuntu_cortex_mark),
                                    contentDescription="Ubuntu mark",
                                    contentScale=androidx.compose.ui.layout.ContentScale.Fit,
                                    modifier=Modifier.size(42.dp)
                                )
                            }
                            AksaraText("AKSARA CORTEX",size=19f,weight=750,family=AksaraTypography.heading,color=AksaraColors.gold)
                            AksaraText("RUNTIME ENVIRONMENT",size=9f,weight=650,tracking=1.1f,color=AksaraColors.muted)
                            AksaraText("The Core Behind Execution.",size=14f,weight=650)
                            AksaraText("A runtime environment supporting Aksara's system operations and integrated components.",size=11.5f,line=17f,color=AksaraUnifiedGlass.secondary)
                            Spacer(Modifier.height(2.dp))
                            AksaraText("Part of the Aksara ecosystem",size=10.5f,weight=550,color=AksaraColors.gold)
                        }
                    }
                }
                "Smart Clipboard" -> {
                    if(clipboardPreview.isBlank()) Text("Clipboard empty",color=uiTextColor(muted),fontSize=12.sp)
                    else {
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(clipboardPreview.take(12000),color=uiTextColor(pale),fontFamily=FluidityTypography.mono,fontSize=12.sp)
                        }
                        CortexModalAction("Paste","clipboard"){setInput(clipboardPreview);closeDialog()}
                    }
                }
                "Runtime" -> {
                    CortexMonitor(vm.activeCount,MAX_CORTEX_SESSIONS,vm.status,vm.readySince,vm.developerOverlayReady,runtimeMetrics)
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
                    if(transcriptBusy)Text("Loading…",color=uiTextColor(muted),fontSize=11.sp)
                    else if(output==null)Text(transcriptNotice.ifBlank{"No saved output"},color=uiTextColor(muted),fontSize=11.sp)
                    else {
                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(output.savedAt)),color=uiTextColor(muted),fontSize=10.sp)
                        if(output.truncated)Text("Latest 65,536 characters",color=uiTextColor(muted),fontSize=10.sp)
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(output.text,color=uiTextColor(pale),fontFamily=FontFamily(androidx.compose.ui.text.font.Font(R.font.jetbrains_mono_regular)),fontSize=11.sp)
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
                "Doctor" -> {
                    CortexDoctorPanel(vm.status,command={command(it)},recheck={dialog=if(dialogOrigin=="Cortex Hub")"Cortex Hub" else "";dialogOrigin="";vm.selectSlot(CortexSlot.MAIN);vm.checkRuntime()})
                    CortexModalAction("Self-Diagnostic","activity"){dialog="Self-Diagnostic"}
                    CortexModalAction("Runtime Event Journal","journal"){dialog="Runtime Event Journal"}
                }
                "Self-Diagnostic" -> {
                    AksaraSelfDiagnostic(null)
                    CortexStatusLine("Ubuntu",vm.slotStatus(CortexSlot.MAIN))
                    CortexStatusLine("OpenCode",vm.slotStatus(CortexSlot.OPENCODE))
                    CortexStatusLine("Hermes",vm.slotStatus(CortexSlot.HERMES))
                }
                "Runtime Event Journal" -> AksaraRuntimeJournal()
                "Storage" -> {
                    val storage = CortexStorageStatus()
                    val granted = storage?.granted == true
                    CortexStatusLine("Shared Storage",storage?.let{if(it.granted) "Granted" else "Not Granted"} ?: "Checking",if(granted) green else gold)
                    val used = storage?.let{if(it.total>0) (1f-it.free.toFloat()/it.total).coerceIn(0f,1f) else null}
                    CortexMeter("Storage Usage",used)
                    CortexStatusLine("Available Storage",storage?.let{android.text.format.Formatter.formatFileSize(context,it.free)} ?: "Checking")
                    if(storage!=null && !granted) CortexModalAction("Storage Permission","shield") {
                        runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+context.packageName))) }
                            .recoverCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    }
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
                "GitHub" -> CortexGitHubPanel(vm.status,command={command(it)})
                "Packages" -> CortexPackagesPanel(vm.status,command={command(it)})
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
    preview?.let{entry->CortexArtifactPreview(entry.relative,vm,onClose={preview=null},onExport={preview=null;onExport(entry)})}
    var query by remember(folder) { mutableStateOf("") }
    val resume = CortexResumeTick()
    LaunchedEffect(folder,resume) {
        loading=true
        error=null
        selected=null
        try {
            listing=CortexPreviewRuntime.listStorage(context,folder)
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { listing=null; error=e.message.orEmpty().ifBlank { "Storage tidak tersedia." } }
        finally { loading=false }
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={onFolder("")}) { Text("Home",color=uiAccent()) }
            Text(if(folder.isEmpty()) "/home" else "/$folder",color=uiTextColor(pale),fontFamily=FluidityTypography.mono,fontSize=11.sp,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis)
            if(folder.isNotEmpty()) TextButton(onClick={onFolder(folder.substringBeforeLast('/', ""))}) { Text("Up",color=uiAccent()) }
        }
        CortexSearchField(query,{query=it})
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=onImport) { Text("Import",color=uiAccent()) }
            TextButton(onClick={selected?.let(onExport)},enabled=!loading&&selected?.let{it.bytes<=256L*1024*1024}==true) { Text("Export",color=if(selected!=null)uiAccent() else muted) }
            TextButton(onClick={runCatching { context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)) }}) { Text("Download",color=uiAccent()) }
        }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiAccent())
            error!=null -> Text(error.orEmpty(),color=uiTextColor(pale),fontSize=13.sp)
            listing?.entries.isNullOrEmpty() -> Text("Folder kosong.",color=uiTextColor(pale),fontSize=13.sp)
            else -> {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    items(listing?.entries.orEmpty().filter { it.name.contains(query,ignoreCase=true) },key={it.relative}) { entry ->
                        val active = selected?.relative == entry.relative
                        AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick { if(entry.directory) onFolder(entry.relative) else selected=entry },radius=13.dp,role=LiquidGlassRole.Row,border=if(active)uiAccent() else Color.Transparent) {
                        Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.name,color=uiTextColor(pale),fontSize=13.sp,maxLines=2)
                                Text(if(entry.directory) "Folder" else (entry.name.substringAfterLast('.', "File").uppercase(java.util.Locale.ROOT) + " · " + android.text.format.Formatter.formatFileSize(context,entry.bytes)),color=uiAccent(),fontSize=11.sp)
                                if(entry.modified>0) Text(java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(entry.modified)),color=uiTextColor(muted),fontSize=10.sp)
                            }
                            if(!entry.directory) Text(if(active) "✓" else "·",color=uiAccent())
                        }
                        }
                    }
                }
                if(listing?.truncated==true) Text("500 entri pertama. Buka subfolder untuk melihat fail lain.",color=uiAccent(),fontSize=11.sp)
            }
        }
        val file = selected
        if(file!=null && !loading) {
            Text("Selected: " + file.name,color=uiTextColor(pale),fontSize=12.sp,maxLines=2)
            if(file.bytes > 256L*1024*1024) Text("Had eksport 256 MiB.",color=uiAccent(),fontSize=12.sp)
            TextButton(onClick={preview=file}){Text("Open / Preview",color=uiAccent())}
            if(onAttach!=null)TextButton(enabled=file.bytes<=256L*1024*1024,onClick={onAttach(file)}){Text("Attach to Chat",color=uiAccent())}
        }
    }
}

@Composable
private fun CortexEngineLogo(slot:CortexSlot,modifier:Modifier=Modifier) {
    val resource=when(slot) {
        CortexSlot.MAIN -> R.drawable.ubuntu_circle_of_friends
        CortexSlot.OPENCODE -> R.drawable.opencode_official_mark
        CortexSlot.HERMES -> R.drawable.aksara_hermes_agent
    }
    Image(
        painter=painterResource(resource),
        contentDescription=null,
        modifier=modifier,
        contentScale=androidx.compose.ui.layout.ContentScale.Fit
    )
}

@Composable
private fun CortexEngineSelector(
    selectedSlot:CortexSlot,
    modifier:Modifier=Modifier,
    onSelect:(CortexSlot)->Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        AksaraGlassSurface(
            Modifier.height(40.dp).widthIn(min=112.dp,max=154.dp)
                .aksaraBouncyClick(onClick={expanded=true}),
            radius=999.dp,blur=1.dp,role=LiquidGlassRole.Floating,
            border=Color.Transparent,refractionScale=.35f
        ) {
            Row(
                Modifier.fillMaxSize().padding(horizontal=10.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)
            ) {
                CortexEngineLogo(selectedSlot,Modifier.size(20.dp))
                Text(
                    selectedSlot.navigationLabel,
                    color=uiTextColor(pale),
                    fontSize=12.sp,
                    fontFamily=FluidityTypography.heading,
                    fontWeight=FontWeight.SemiBold,
                    maxLines=1,
                    overflow=TextOverflow.Ellipsis
                )
            }
        }
        DropdownMenu(
            expanded=expanded,
            onDismissRequest={expanded=false},
            modifier=Modifier.width(184.dp),
            offset=androidx.compose.ui.unit.DpOffset(0.dp,6.dp),
            containerColor=Color.Transparent,
            tonalElevation=0.dp,
            shadowElevation=0.dp
        ) {
            AksaraGlassSurface(
                Modifier.fillMaxWidth(),
                radius=18.dp,blur=8.dp,role=LiquidGlassRole.Floating,
                border=Color.Transparent,refractionScale=.35f
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(6.dp),
                    verticalArrangement=Arrangement.spacedBy(3.dp)
                ) {
                    CortexSlot.entries.forEach { slot ->
                        val selected=slot==selectedSlot
                        Row(
                            Modifier.fillMaxWidth().height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if(selected) AksaraUnifiedGlass.primary.copy(alpha=.15f) else Color.Transparent)
                                .aksaraBouncyClick(onClick={expanded=false;onSelect(slot)})
                                .padding(horizontal=10.dp),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(9.dp)
                        ) {
                            CortexEngineLogo(slot,Modifier.size(20.dp))
                            Text(
                                slot.navigationLabel,
                                color=uiTextColor(pale),
                                fontSize=12.sp,
                                fontFamily=FluidityTypography.body,
                                fontWeight=if(selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines=1,
                                overflow=TextOverflow.Ellipsis
                            )
                        }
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
            AksaraIcon(slot.icon,Modifier.size(42.dp),gold)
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
@Composable
private fun CortexCommandBar(
    value:String,enabled:Boolean,placeholder:String,onValueChange:(String)->Unit,
    onPaste:()->Unit,onEnter:()->Unit,onInterrupt:()->Unit,canInterrupt:Boolean,
    syntaxHighlight:Boolean=false,suggestion:String="",adaptive:Boolean=false
) {
    var focused by remember { mutableStateOf(false) }
    val edge by animateColorAsState(if(focused && enabled) uiAccent().copy(alpha=.88f) else Color.Transparent,
        animationSpec=tween(140),label="Command focus")
    if(adaptive) {
        val style=AksaraTypography.style(12f,18f,color=uiTextColor(pale)).copy(fontFamily=FluidityTypography.body)
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min=54.dp,max=164.dp),radius=27.dp,blur=1.dp,
            role=LiquidGlassRole.Floating,border=edge) {
            AdaptiveComposerLayout(draft=value,style=style,animate=aksaraAnimationsEnabled(),
                attachment={
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(22.dp))
                        .semantics{contentDescription="Paste command"}.aksaraBouncyClick(enabled=enabled,onClick=onPaste),
                        contentAlignment=Alignment.Center) {
                        Icon(painterResource(R.drawable.aksara_cortex_paste),contentDescription=null,
                            tint=if(enabled)uiIconAccent() else muted.copy(alpha=.45f),modifier=Modifier.size(21.dp))
                    }
                },
                editor={
                    BasicTextField(value=value,onValueChange=onValueChange,enabled=enabled,
                        modifier=Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=2.dp)
                            .onFocusChanged{focused=it.isFocused}.semantics{contentDescription="Agent message"},
                        textStyle=style,singleLine=false,minLines=1,maxLines=Int.MAX_VALUE,cursorBrush=SolidColor(uiTextColor(pale)),
                        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Default),
                        decorationBox={inner->Box(contentAlignment=Alignment.CenterStart){
                            if(value.isEmpty())AksaraComposerPlaceholder(placeholder)
                            inner()
                        }})
                },
                actions={
                    Box(Modifier.size(44.dp).semantics{contentDescription=if(canInterrupt)"Enter; long press to interrupt session" else "Enter"}
                        .aksaraMotionCombinedClick(enabled=enabled||canInterrupt,onClickLabel="Enter",
                            onLongClickLabel=if(canInterrupt)"Interrupt session" else null,
                            onLongClick=if(canInterrupt)onInterrupt else null,onClick={if(enabled)onEnter()}),
                        contentAlignment=Alignment.Center){AksaraSendGlyph(enabled||canInterrupt)}
                })
        }
        return
    }
    AksaraGlassSurface(Modifier.fillMaxWidth().height(54.dp),radius=27.dp,blur=1.dp,
        role=LiquidGlassRole.Floating,border=edge) {
        Row(Modifier.fillMaxSize().padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(22.dp))
                .semantics { contentDescription="Paste command" }.clickable(enabled=enabled,onClick=onPaste),
                contentAlignment=Alignment.Center) {
                Icon(painterResource(R.drawable.aksara_cortex_paste),contentDescription=null,
                    tint=if(enabled) uiIconAccent() else muted.copy(alpha=.45f),modifier=Modifier.size(21.dp))
            }
            BasicTextField(value=value,onValueChange=onValueChange,
                modifier=Modifier.weight(1f).fillMaxHeight().onFocusChanged { focused=it.isFocused },
                enabled=enabled,singleLine=true,
                visualTransformation=if(syntaxHighlight) androidx.compose.ui.text.input.VisualTransformation{ source ->
                    val annotated=androidx.compose.ui.text.AnnotatedString.Builder(source)
                    Regex("""'[^']*'|"[^"]*"|(?<!\S)--?[\w-]+|\b\d+\b|[|;&<>]""").findAll(source.text).forEach{m->
                        annotated.addStyle(androidx.compose.ui.text.SpanStyle(color=if(m.value.startsWith("-"))gold else green),m.range.first,m.range.last+1)
                    }
                    androidx.compose.ui.text.input.TransformedText(annotated.toAnnotatedString(),androidx.compose.ui.text.input.OffsetMapping.Identity)
                } else androidx.compose.ui.text.input.VisualTransformation.None,
                textStyle=LocalTextStyle.current.copy(fontSize=12.sp,color=uiTextColor(pale),fontFamily=if(syntaxHighlight) FluidityTypography.mono else FluidityTypography.body),
                cursorBrush=SolidColor(uiAccent()),
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send),
                keyboardActions=KeyboardActions(onSend={if(enabled) onEnter()}),
                decorationBox={inner ->
                    Box(Modifier.fillMaxSize().padding(horizontal=11.dp),contentAlignment=Alignment.CenterStart) {
                        if(value.isEmpty()) AksaraComposerPlaceholder(placeholder)
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Box(Modifier.weight(1f)){inner()}
                            if(suggestion.isNotEmpty()&&focused) Text(suggestion.removePrefix(value),color=muted.copy(alpha=.8f),fontSize=12.sp,fontFamily=FluidityTypography.mono,maxLines=1,overflow=TextOverflow.Ellipsis,
                                modifier=Modifier.widthIn(max=100.dp).clickable{onValueChange(suggestion)}.semantics{contentDescription="Complete command from history"})
                        }
                    }
                })
            Box(Modifier.size(44.dp)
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
            if(label.isNotEmpty()) Text(label,color=if(enabled && label in setOf("GitHub","Packages","Doctor","Storage")) uiTextColor(pale) else if(enabled) uiAccent() else muted,fontSize=if(icon==null) 19.sp else 10.sp,maxLines=1,fontFamily=FluidityTypography.body,fontWeight=FontWeight.Medium)
        }
    }
}

@Composable
private fun CortexTriNode(slot:CortexSlot,health:String,animate:Boolean) {
    val color=when(health) {
        "Active","Online" -> green
        "Installing","Checking","Setup" -> Color(0xFFE7B84D)
        "Error","Degraded","Interrupted","Failed" -> Color(0xFFE07A88)
        "Installed","Verified","Ready","Standby","Setup Required" -> gold
        else -> muted
    }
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
private fun CortexModal(title:String,onClose:()->Unit,content:@Composable ColumnScope.()->Unit) {
    val preferred = when(title) {
        "Settings" -> 570.dp
        "Command Library" -> 620.dp
        "Cortex Hub" -> 360.dp
        "Account","Keyboard","Ubuntu","OpenCode","Hermes","About Cortex","Smart Clipboard","Diagnostic","Monitor Runtime","Self-Diagnostic","Runtime Event Journal" -> 530.dp
        "Storage" -> 515.dp
        "Packages","Doctor" -> 530.dp
        "Runtime","GitHub","Saved Output" -> 445.dp
        else -> 260.dp
    }
    AksaraGlassModal(onClose=onClose,preferredHeight=preferred,border=Color.Transparent) {
        Column(Modifier.fillMaxSize().padding(AksaraSpacing.dialogPadding),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader(if(title=="Doctor")"Cortex Doctor" else if(title=="Runtime")"Cortex Runtime" else title,onClose,size=19f)
            // Command Library owns a bounded LazyColumn; other detail pages retain the shared scroll behavior.
            val bodyModifier=when(title) {
                "Settings" -> Modifier.weight(1f,fill=false)
                "Command Library" -> Modifier.weight(1f).fillMaxWidth()
                else -> Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())
            }
            Column(bodyModifier,verticalArrangement=Arrangement.spacedBy(7.dp),content=content)
        }
    }
}

@Composable
private fun CortexModalAction(label:String,icon:String,onClick:()->Unit) {
    AksaraGlassSurface(Modifier.fillMaxWidth().aksaraBouncyClick(onClick=onClick),radius=13.dp,blur=4.dp,brush=GlassGradient,border=Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(11.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
            AksaraIcon(icon,Modifier.size(17.dp),AksaraUnifiedGlass.primary)
            Text(label,color=uiTextColor(pale),fontSize=12.sp,fontFamily=FluidityTypography.body,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f))
        }
    }
}


private data class CortexCommandEntry(val category:String,val title:String,val description:String,val command:String,val recommended:Boolean=false)

private val cortexCommandLibrary = listOf(
CortexCommandEntry("Aksara","Runtime Health","Semakan asas runtime dan komponen Aksara.","aksara-doctor",recommended=true),
    CortexCommandEntry("Aksara","Network Diagnostics","Semak DNS dan sambungan rangkaian.","aksara-doctor --network",recommended=true),
    CortexCommandEntry("Aksara","Dependency Inventory","Senarai dependency dan status pemasangan.","aksara-doctor --dependencies"),
    CortexCommandEntry("Aksara","Hermes Diagnostics","Semak komponen dan kesiapsiagaan Hermes.","aksara-doctor --hermes"),
    CortexCommandEntry("Aksara","Agent Status","Status launcher OpenCode dan Hermes.","aksara-agents status"),
    CortexCommandEntry("Aksara","Agent Doctor","Diagnostik integrasi agent.","aksara-agents doctor"),
    CortexCommandEntry("Aksara","Aksara Capabilities","Lihat capability yang tersedia dalam runtime.","aksara-capabilities"),
    CortexCommandEntry("Ubuntu","Current Folder","Papar lokasi direktori semasa.","pwd",recommended=true),
    CortexCommandEntry("Ubuntu","List Files","Papar fail termasuk hidden files.","ls -lah",recommended=true),
    CortexCommandEntry("Ubuntu","Disk Space","Semak ruang filesystem.","df -h",recommended=true),
    CortexCommandEntry("Ubuntu","Memory","Semak penggunaan dan baki RAM.","free -h",recommended=true),
    CortexCommandEntry("Ubuntu","System Info","Papar maklumat kernel dan architecture.","uname -a",recommended=true),
    CortexCommandEntry("Ubuntu","Process List","Papar proses yang sedang berjalan.","ps -ef"),
    CortexCommandEntry("Git","Working Tree","Semak perubahan dan branch semasa.","git status --short --branch",recommended=true),
    CortexCommandEntry("Git","Current Branch","Papar nama branch aktif.","git branch --show-current"),
    CortexCommandEntry("Git","Recent Commits","Lima commit terkini.","git log -5 --oneline --decorate",recommended=true),
    CortexCommandEntry("Git","Diff Summary","Ringkasan perubahan working tree.","git diff --stat"),
    CortexCommandEntry("Git","Authentication","Semak status login GitHub CLI tanpa memaparkan token.","gh auth status"),
    CortexCommandEntry("Git","Repository Info","Papar maklumat repository semasa.","gh repo view"),
    CortexCommandEntry("Git","Pull Request Status","Ringkasan PR untuk repository semasa.","gh pr status"),
    CortexCommandEntry("Git","List Pull Requests","Senarai PR terkini.","gh pr list --limit 10"),
    CortexCommandEntry("Git","List Issues","Senarai issue terkini.","gh issue list --limit 10"),
    CortexCommandEntry("Git","Workflow Runs","Senarai GitHub Actions runs.","gh run list --limit 10"),
    CortexCommandEntry("OpenCode","Launch OpenCode","Mulakan CLI OpenCode dalam terminal semasa.","aksara-agents run opencode",recommended=true),
    CortexCommandEntry("OpenCode","OpenCode Help","Papar bantuan CLI OpenCode.","opencode --help"),
    CortexCommandEntry("Hermes","Launch Hermes","Mulakan Hermes dalam terminal semasa.","aksara-agents run hermes",recommended=true),
    CortexCommandEntry("Hermes","Hermes Help","Papar bantuan CLI Hermes.","hermes --help"),
    CortexCommandEntry("Ubuntu","Installed Packages","Senarai pakej Debian yang dipasang.","dpkg-query -W"),
    CortexCommandEntry("Ubuntu","Python Version","Semak versi Python.","python3 --version"),
    CortexCommandEntry("Ubuntu","Node Version","Semak versi Node.js.","node --version"),
    CortexCommandEntry("Ubuntu","pnpm Version","Semak versi pnpm.","pnpm --version"),
    CortexCommandEntry("Aksara","Storage Diagnostics","Semak keadaan ruang kerja Aksara.","aksara-doctor --storage"),
    CortexCommandEntry("Aksara","Agent Inventory","Semak agent yang tersedia.","aksara-agents list"),
    CortexCommandEntry("Aksara","Capability Details","Papar senarai capability secara terperinci.","aksara-capabilities --help"),
    CortexCommandEntry("Ubuntu","Current User","Papar identiti pengguna aktif.","whoami"),
    CortexCommandEntry("Ubuntu","Hostname","Papar nama host persekitaran Linux.","hostname"),
    CortexCommandEntry("Ubuntu","User Groups","Papar UID, GID dan kumpulan pengguna.","id"),
    CortexCommandEntry("Ubuntu","System Uptime","Papar tempoh sistem berjalan.","uptime"),
    CortexCommandEntry("Ubuntu","Current Date","Papar tarikh dan masa ISO.","date -Is"),
    CortexCommandEntry("Ubuntu","Directory Size","Anggar saiz direktori semasa.","du -sh ."),
    CortexCommandEntry("Ubuntu","Recent Files","Cari fail dalam dua aras direktori.","find . -maxdepth 2 -type f"),
    CortexCommandEntry("Ubuntu","Network Interfaces","Papar interface rangkaian.","ip -brief address"),
    CortexCommandEntry("Ubuntu","Listening Ports","Papar port yang sedang listen.","ss -tuln"),
    CortexCommandEntry("Ubuntu","DNS Lookup","Semak resolusi DNS untuk github.com.","getent hosts github.com"),
    CortexCommandEntry("Ubuntu","Top Processes","Papar proses utama mengikut penggunaan sumber.","top -b -n 1 | head -20"),
    CortexCommandEntry("Ubuntu","Installed Tool Paths","Semak lokasi executable utama.","command -v git gh python3 node pnpm"),
    CortexCommandEntry("Git","Tracked Changes","Papar perubahan fail tracked.","git diff"),
    CortexCommandEntry("Git","Staged Changes","Papar perubahan yang telah di-stage.","git diff --cached"),
    CortexCommandEntry("Git","Remote Repositories","Papar remote repository.","git remote -v"),
    CortexCommandEntry("Git","Git Version","Semak versi Git.","git --version"),
    CortexCommandEntry("Git","View Pull Request","Papar PR semasa atau PR yang dipilih.","gh pr view"),
    CortexCommandEntry("Git","View Issue","Papar issue semasa atau issue yang dipilih.","gh issue view"),
    CortexCommandEntry("Git","Latest Workflow","Papar workflow run terkini.","gh run view"),
    CortexCommandEntry("OpenCode","OpenCode Version","Semak versi OpenCode.","opencode --version"),
    CortexCommandEntry("OpenCode","OpenCode Models","Papar model yang dikonfigurasi.","opencode models"),
    CortexCommandEntry("Hermes","Hermes Version","Semak versi Hermes.","hermes --version"),
    CortexCommandEntry("Ubuntu","Python Packages","Senarai pakej Python dipasang.","python3 -m pip list"),
    CortexCommandEntry("Ubuntu","Available Updates","Senarai pakej yang boleh dikemas kini.","apt list --upgradable"),
    CortexCommandEntry("Ubuntu","Java Version","Semak versi Java jika tersedia.","java -version"),
    CortexCommandEntry("Ubuntu","Curl Version","Semak versi curl.","curl --version"),
    CortexCommandEntry("Aksara","Runtime Summary","Arahan runtime summary untuk Aksara dalam Cortex.","printf 'Aksara runtime: %s\\n' \"\$(command -v aksara-doctor)\""),
    CortexCommandEntry("Aksara","Network Check","Arahan network check untuk Aksara dalam Cortex.","getent ahosts github.com"),
    CortexCommandEntry("Aksara","Dependency Check","Arahan dependency check untuk Aksara dalam Cortex.","dpkg-query -W | grep -Ei 'python|curl|git' | head -30"),
    CortexCommandEntry("Aksara","Storage Check","Arahan storage check untuk Aksara dalam Cortex.","find \"\$HOME\" -maxdepth 2 -type d -print 2>/dev/null"),
    CortexCommandEntry("Aksara","Hermes Check","Arahan hermes check untuk Aksara dalam Cortex.","command -v hermes && ls -l \"\$(command -v hermes)\""),
    CortexCommandEntry("Aksara","Agent Inventory","Arahan agent inventory untuk Aksara dalam Cortex.","aksara-agents list --help"),
    CortexCommandEntry("Aksara","Agent Status","Arahan agent status untuk Aksara dalam Cortex.","aksara-agents status --help"),
    CortexCommandEntry("Aksara","Agent Diagnostics","Arahan agent diagnostics untuk Aksara dalam Cortex.","aksara-agents doctor --help"),
    CortexCommandEntry("Aksara","Capabilities","Arahan capabilities untuk Aksara dalam Cortex.","command -v aksara-capabilities && aksara-capabilities --help"),
    CortexCommandEntry("Aksara","Capabilities Help","Arahan capabilities help untuk Aksara dalam Cortex.","type -a aksara-capabilities 2>/dev/null"),
    CortexCommandEntry("Aksara","Aksara Executables","Arahan aksara executables untuk Aksara dalam Cortex.","command -v aksara-doctor aksara-agents aksara-capabilities"),
    CortexCommandEntry("Aksara","Aksara Scripts","Arahan aksara scripts untuk Aksara dalam Cortex.","ls -lah /usr/local/bin/aksara*"),
    CortexCommandEntry("Aksara","Aksara Config Folders","Arahan aksara config folders untuk Aksara dalam Cortex.","find ~/.config -maxdepth 2 -iname '*aksara*' -type d 2>/dev/null"),
    CortexCommandEntry("Aksara","Agent Config Folders","Arahan agent config folders untuk Aksara dalam Cortex.","find ~/.config -maxdepth 3 \\( -iname '*opencode*' -o -iname '*hermes*' \\) -type d 2>/dev/null"),
    CortexCommandEntry("Aksara","Aksara Home","Arahan aksara home untuk Aksara dalam Cortex.","printf 'HOME=%s\\n' \"\$HOME\""),
    CortexCommandEntry("Aksara","Workspace Size","Arahan workspace size untuk Aksara dalam Cortex.","du -sh \"\$HOME\" 2>/dev/null"),
    CortexCommandEntry("Aksara","Aksara Browser","Minta Aksara membuka URL dalam browser native selepas pengesahan.","aksara-browser https://example.com"),
    CortexCommandEntry("Aksara","Agent Environment","Arahan agent environment untuk Aksara dalam Cortex.","env | grep -Ei '^(HERMES|OPENCODE)_'"),
    CortexCommandEntry("Aksara","Shell Identity","Arahan shell identity untuk Aksara dalam Cortex.","printf 'Shell: %s\\nUser: %s\\n' \"\$SHELL\" \"\$USER\""),
    CortexCommandEntry("Aksara","Aksara PATH","Arahan aksara path untuk Aksara dalam Cortex.","printf '%s\\n' \"\$PATH\" | tr ':' '\\n'"),
    CortexCommandEntry("Git","Git Status","Arahan git status untuk Git dalam Cortex.","git status"),
    CortexCommandEntry("Git","Branch List","Arahan branch list untuk Git dalam Cortex.","git branch --list"),
    CortexCommandEntry("Git","All Branches","Arahan all branches untuk Git dalam Cortex.","git branch --all"),
    CortexCommandEntry("Git","Recent Graph","Arahan recent graph untuk Git dalam Cortex.","git log --oneline --graph --decorate -12"),
    CortexCommandEntry("Git","Commit Authors","Arahan commit authors untuk Git dalam Cortex.","git shortlog -sn --all"),
    CortexCommandEntry("Git","Changed Files","Arahan changed files untuk Git dalam Cortex.","git diff --name-only"),
    CortexCommandEntry("Git","Staged Files","Arahan staged files untuk Git dalam Cortex.","git diff --cached --name-only"),
    CortexCommandEntry("Git","Untracked Files","Arahan untracked files untuk Git dalam Cortex.","git ls-files --others --exclude-standard"),
    CortexCommandEntry("Git","Diff Names Status","Arahan diff names status untuk Git dalam Cortex.","git diff --name-status"),
    CortexCommandEntry("Git","Last Commit","Arahan last commit untuk Git dalam Cortex.","git show --stat --oneline HEAD"),
    CortexCommandEntry("Git","Commit Date","Arahan commit date untuk Git dalam Cortex.","git log -1 --format='%h %ad %s' --date=iso"),
    CortexCommandEntry("Git","File History","Arahan file history untuk Git dalam Cortex.","git log -8 --oneline --follow -- README.md"),
    CortexCommandEntry("Git","Remote URLs","Arahan remote urls untuk Git dalam Cortex.","git remote get-url --all origin"),
    CortexCommandEntry("Git","Remote Branches","Arahan remote branches untuk Git dalam Cortex.","git branch -r"),
    CortexCommandEntry("Git","Tag List","Arahan tag list untuk Git dalam Cortex.","git tag --list --sort=-version:refname | head -20"),
    CortexCommandEntry("Git","Stash List","Arahan stash list untuk Git dalam Cortex.","git stash list"),
    CortexCommandEntry("Git","Git Config","Arahan git config untuk Git dalam Cortex.","git config --list --show-origin"),
    CortexCommandEntry("Git","Ignore Rules","Arahan ignore rules untuk Git dalam Cortex.","git check-ignore -v .gitignore"),
    CortexCommandEntry("Git","Tracked File Count","Arahan tracked file count untuk Git dalam Cortex.","git ls-files | wc -l"),
    CortexCommandEntry("Git","Repository Root","Arahan repository root untuk Git dalam Cortex.","git rev-parse --show-toplevel"),
    CortexCommandEntry("Git","Git Directory","Arahan git directory untuk Git dalam Cortex.","git rev-parse --git-dir"),
    CortexCommandEntry("Git","Ahead Behind","Arahan ahead behind untuk Git dalam Cortex.","git status -sb"),
    CortexCommandEntry("Git","Diff Summary Cached","Arahan diff summary cached untuk Git dalam Cortex.","git diff --cached --stat"),
    CortexCommandEntry("Git","Whitespace Check","Arahan whitespace check untuk Git dalam Cortex.","git diff --check"),
    CortexCommandEntry("Git","Blame README","Arahan blame readme untuk Git dalam Cortex.","git blame -L 1,20 -- README.md"),
    CortexCommandEntry("Git","Show HEAD Name","Arahan show head name untuk Git dalam Cortex.","git name-rev --name-only HEAD"),
    CortexCommandEntry("Git","Object Database Size","Arahan object database size untuk Git dalam Cortex.","git count-objects -vH"),
    CortexCommandEntry("Git","Git Build Info","Arahan git build info untuk Git dalam Cortex.","git version --build-options"),
    CortexCommandEntry("Git","GitHub CLI Version","Arahan github cli version untuk Git dalam Cortex.","gh --version"),
    CortexCommandEntry("Git","Git Remote Details","Arahan git remote details untuk Git dalam Cortex.","git remote show origin"),
    CortexCommandEntry("Ubuntu","OS Release","Arahan os release untuk Ubuntu dalam Cortex.","cat /etc/os-release"),
    CortexCommandEntry("Ubuntu","Kernel Release","Arahan kernel release untuk Ubuntu dalam Cortex.","uname -r"),
    CortexCommandEntry("Ubuntu","Architecture","Arahan architecture untuk Ubuntu dalam Cortex.","dpkg --print-architecture"),
    CortexCommandEntry("Ubuntu","CPU Details","Arahan cpu details untuk Ubuntu dalam Cortex.","lscpu"),
    CortexCommandEntry("Ubuntu","Memory Details","Arahan memory details untuk Ubuntu dalam Cortex.","cat /proc/meminfo | head -15"),
    CortexCommandEntry("Ubuntu","Disk Usage","Arahan disk usage untuk Ubuntu dalam Cortex.","df -hT"),
    CortexCommandEntry("Ubuntu","Home Directory Usage","Arahan home directory usage untuk Ubuntu dalam Cortex.","du -h -d 1 \"\$HOME\" 2>/dev/null"),
    CortexCommandEntry("Ubuntu","Directory Tree","Arahan directory tree untuk Ubuntu dalam Cortex.","find . -maxdepth 2 -type d -print"),
    CortexCommandEntry("Ubuntu","Large Files","Arahan large files untuk Ubuntu dalam Cortex.","find \"\$HOME\" -type f -size +50M -printf '%s %p\\n' 2>/dev/null | sort -nr | head -20"),
    CortexCommandEntry("Ubuntu","Recent Modified Files","Arahan recent modified files untuk Ubuntu dalam Cortex.","find . -type f -mmin -60 -print 2>/dev/null | head -50"),
    CortexCommandEntry("Ubuntu","File Types","Arahan file types untuk Ubuntu dalam Cortex.","find . -maxdepth 2 -type f -print0 | xargs -0 -r file | head -40"),
    CortexCommandEntry("Ubuntu","Symlink Inventory","Arahan symlink inventory untuk Ubuntu dalam Cortex.","find . -maxdepth 3 -type l -ls 2>/dev/null"),
    CortexCommandEntry("Ubuntu","Directory Permissions","Arahan directory permissions untuk Ubuntu dalam Cortex.","namei -l \"\$HOME\""),
    CortexCommandEntry("Ubuntu","Current Processes","Arahan current processes untuk Ubuntu dalam Cortex.","ps aux"),
    CortexCommandEntry("Ubuntu","Process Tree","Arahan process tree untuk Ubuntu dalam Cortex.","ps -ef --forest | head -60"),
    CortexCommandEntry("Ubuntu","Process Count","Arahan process count untuk Ubuntu dalam Cortex.","ps -e --no-headers | wc -l"),
    CortexCommandEntry("Ubuntu","Top CPU Processes","Arahan top cpu processes untuk Ubuntu dalam Cortex.","ps -eo pid,comm,%cpu,%mem --sort=-%cpu | head -15"),
    CortexCommandEntry("Ubuntu","Open File Limits","Arahan open file limits untuk Ubuntu dalam Cortex.","ulimit -a"),
    CortexCommandEntry("Ubuntu","Environment","Arahan environment untuk Ubuntu dalam Cortex.","printenv | sort"),
    CortexCommandEntry("Ubuntu","Mounted Filesystems","Arahan mounted filesystems untuk Ubuntu dalam Cortex.","mount | head -40"),
    CortexCommandEntry("Ubuntu","Block Devices","Arahan block devices untuk Ubuntu dalam Cortex.","lsblk"),
    CortexCommandEntry("Ubuntu","Network Addresses","Arahan network addresses untuk Ubuntu dalam Cortex.","ip address show"),
    CortexCommandEntry("Ubuntu","Network Routes","Arahan network routes untuk Ubuntu dalam Cortex.","ip route show"),
    CortexCommandEntry("Ubuntu","DNS Configuration","Arahan dns configuration untuk Ubuntu dalam Cortex.","cat /etc/resolv.conf"),
    CortexCommandEntry("Ubuntu","DNS Test","Arahan dns test untuk Ubuntu dalam Cortex.","getent ahosts ubuntu.com"),
    CortexCommandEntry("Ubuntu","HTTP Headers","Arahan http headers untuk Ubuntu dalam Cortex.","curl -I --max-time 10 https://ubuntu.com"),
    CortexCommandEntry("Ubuntu","Ping Test","Arahan ping test untuk Ubuntu dalam Cortex.","ping -c 3 -W 2 1.1.1.1"),
    CortexCommandEntry("Ubuntu","Socket Summary","Arahan socket summary untuk Ubuntu dalam Cortex.","ss -s"),
    CortexCommandEntry("Ubuntu","Listening TCP Ports","Arahan listening tcp ports untuk Ubuntu dalam Cortex.","ss -ltn"),
    CortexCommandEntry("Ubuntu","Listening UDP Ports","Arahan listening udp ports untuk Ubuntu dalam Cortex.","ss -lun"),
    CortexCommandEntry("Ubuntu","APT Package Search","Arahan apt package search untuk Ubuntu dalam Cortex.","apt-cache search git | head -30"),
    CortexCommandEntry("Ubuntu","APT Package Policy","Arahan apt package policy untuk Ubuntu dalam Cortex.","apt-cache policy git"),
    CortexCommandEntry("Ubuntu","APT Package List","Arahan apt package list untuk Ubuntu dalam Cortex.","apt list --installed 2>/dev/null | head -50"),
    CortexCommandEntry("Ubuntu","APT Update Preview","Arahan apt update preview untuk Ubuntu dalam Cortex.","apt-get -s update"),
    CortexCommandEntry("Ubuntu","APT Upgrade Preview","Arahan apt upgrade preview untuk Ubuntu dalam Cortex.","apt-get -s upgrade"),
    CortexCommandEntry("Ubuntu","Package Details","Arahan package details untuk Ubuntu dalam Cortex.","dpkg-query -s bash"),
    CortexCommandEntry("Ubuntu","Package File List","Arahan package file list untuk Ubuntu dalam Cortex.","dpkg-query -L bash | head -40"),
    CortexCommandEntry("Ubuntu","Package Ownership","Arahan package ownership untuk Ubuntu dalam Cortex.","dpkg-query -S /bin/bash"),
    CortexCommandEntry("Ubuntu","Python Runtime","Arahan python runtime untuk Ubuntu dalam Cortex.","python3 -VV"),
    CortexCommandEntry("Ubuntu","Python Module List","Arahan python module list untuk Ubuntu dalam Cortex.","python3 -m pip list --format=columns"),
    CortexCommandEntry("Ubuntu","Node Runtime","Arahan node runtime untuk Ubuntu dalam Cortex.","node -p 'process.versions'"),
    CortexCommandEntry("Ubuntu","Compiler Version","Arahan compiler version untuk Ubuntu dalam Cortex.","cc --version | head -2"),
    CortexCommandEntry("Ubuntu","Archive Tools","Arahan archive tools untuk Ubuntu dalam Cortex.","command -v tar gzip xz unzip zip"),
    CortexCommandEntry("Ubuntu","Find Executables","Arahan find executables untuk Ubuntu dalam Cortex.","type -a bash sh git python3 node"),
    CortexCommandEntry("Ubuntu","Locale Settings","Arahan locale settings untuk Ubuntu dalam Cortex.","locale"),
    CortexCommandEntry("Ubuntu","Date and Time","Arahan date and time untuk Ubuntu dalam Cortex.","date '+%Y-%m-%d %H:%M:%S %Z'"),
    CortexCommandEntry("Ubuntu","Uptime Details","Arahan uptime details untuk Ubuntu dalam Cortex.","uptime -p"),
    CortexCommandEntry("Ubuntu","Temporary Directory","Arahan temporary directory untuk Ubuntu dalam Cortex.","printf 'TMPDIR=%s\\n' \"\${TMPDIR:-/tmp}\"; df -h \"\${TMPDIR:-/tmp}\""),
    CortexCommandEntry("Ubuntu","Bash Options","Arahan bash options untuk Ubuntu dalam Cortex.","set -o"),
    CortexCommandEntry("OpenCode","OpenCode Help","Arahan opencode help untuk OpenCode dalam Cortex.","command -v opencode && opencode --help",recommended=true),
    CortexCommandEntry("OpenCode","OpenCode Version","Arahan opencode version untuk OpenCode dalam Cortex.","command -v opencode && opencode --version"),
    CortexCommandEntry("OpenCode","OpenCode Models","Arahan opencode models untuk OpenCode dalam Cortex.","opencode models --help"),
    CortexCommandEntry("OpenCode","OpenCode Auth Help","Arahan opencode auth help untuk OpenCode dalam Cortex.","opencode auth --help"),
    CortexCommandEntry("OpenCode","OpenCode Debug Help","Arahan opencode debug help untuk OpenCode dalam Cortex.","opencode debug --help"),
    CortexCommandEntry("OpenCode","OpenCode Stats Help","Arahan opencode stats help untuk OpenCode dalam Cortex.","opencode stats --help"),
    CortexCommandEntry("OpenCode","OpenCode Export Help","Arahan opencode export help untuk OpenCode dalam Cortex.","opencode export --help"),
    CortexCommandEntry("OpenCode","OpenCode Import Help","Arahan opencode import help untuk OpenCode dalam Cortex.","opencode import --help"),
    CortexCommandEntry("OpenCode","OpenCode Run Help","Arahan opencode run help untuk OpenCode dalam Cortex.","opencode run --help"),
    CortexCommandEntry("OpenCode","OpenCode Serve Help","Arahan opencode serve help untuk OpenCode dalam Cortex.","opencode serve --help"),
    CortexCommandEntry("OpenCode","OpenCode Agent Help","Arahan opencode agent help untuk OpenCode dalam Cortex.","opencode agent --help"),
    CortexCommandEntry("OpenCode","OpenCode MCP Help","Arahan opencode mcp help untuk OpenCode dalam Cortex.","opencode mcp --help"),
    CortexCommandEntry("OpenCode","OpenCode Session Help","Arahan opencode session help untuk OpenCode dalam Cortex.","opencode session --help"),
    CortexCommandEntry("OpenCode","OpenCode Upgrade Help","Arahan opencode upgrade help untuk OpenCode dalam Cortex.","opencode upgrade --help"),
    CortexCommandEntry("OpenCode","OpenCode Auth List Help","Arahan opencode auth list help untuk OpenCode dalam Cortex.","opencode auth list --help"),
    CortexCommandEntry("OpenCode","OpenCode Model Help","Arahan opencode model help untuk OpenCode dalam Cortex.","command -v opencode && opencode models --help"),
    CortexCommandEntry("OpenCode","OpenCode Log Help","Arahan opencode log help untuk OpenCode dalam Cortex.","opencode --print-logs --help"),
    CortexCommandEntry("OpenCode","OpenCode Continue Help","Arahan opencode continue help untuk OpenCode dalam Cortex.","opencode --continue --help"),
    CortexCommandEntry("OpenCode","OpenCode JSON Help","Arahan opencode json help untuk OpenCode dalam Cortex.","opencode --format json --help"),
    CortexCommandEntry("OpenCode","OpenCode Local Bind Help","Arahan opencode local bind help untuk OpenCode dalam Cortex.","opencode serve --hostname 127.0.0.1 --help"),
    CortexCommandEntry("Hermes","Hermes Help","Arahan hermes help untuk Hermes dalam Cortex.","command -v hermes && hermes --help"),
    CortexCommandEntry("Hermes","Hermes Version","Arahan hermes version untuk Hermes dalam Cortex.","command -v hermes && hermes --version"),
    CortexCommandEntry("Hermes","Hermes Setup Help","Arahan hermes setup help untuk Hermes dalam Cortex.","hermes setup --help"),
    CortexCommandEntry("Hermes","Hermes Update Help","Arahan hermes update help untuk Hermes dalam Cortex.","hermes update --help"),
    CortexCommandEntry("Hermes","Hermes Gateway Help","Arahan hermes gateway help untuk Hermes dalam Cortex.","hermes gateway --help"),
    CortexCommandEntry("Hermes","Hermes Model Help","Arahan hermes model help untuk Hermes dalam Cortex.","hermes model --help"),
    CortexCommandEntry("Hermes","Hermes Tools Help","Arahan hermes tools help untuk Hermes dalam Cortex.","hermes tools --help"),
    CortexCommandEntry("Hermes","Hermes Skills Help","Arahan hermes skills help untuk Hermes dalam Cortex.","hermes skills --help"),
    CortexCommandEntry("Hermes","Hermes Memory Help","Arahan hermes memory help untuk Hermes dalam Cortex.","hermes memory --help"),
    CortexCommandEntry("Hermes","Hermes Cron Help","Arahan hermes cron help untuk Hermes dalam Cortex.","hermes cron --help"),
    CortexCommandEntry("Hermes","Hermes Auth Help","Arahan hermes auth help untuk Hermes dalam Cortex.","hermes auth --help"),
    CortexCommandEntry("Hermes","Hermes Config Help","Arahan hermes config help untuk Hermes dalam Cortex.","hermes config --help"),
    CortexCommandEntry("Hermes","Hermes Doctor Help","Arahan hermes doctor help untuk Hermes dalam Cortex.","hermes doctor --help"),
    CortexCommandEntry("Hermes","Hermes Status Help","Arahan hermes status help untuk Hermes dalam Cortex.","hermes status --help"),
    CortexCommandEntry("Hermes","Hermes Logs Help","Arahan hermes logs help untuk Hermes dalam Cortex.","hermes logs --help"),
    CortexCommandEntry("Hermes","Hermes Sessions Help","Arahan hermes sessions help untuk Hermes dalam Cortex.","hermes sessions --help"),
    CortexCommandEntry("Hermes","Hermes Import Help","Arahan hermes import help untuk Hermes dalam Cortex.","hermes import --help"),
    CortexCommandEntry("Hermes","Hermes Export Help","Arahan hermes export help untuk Hermes dalam Cortex.","hermes export --help"),
    CortexCommandEntry("Hermes","Hermes Chat Help","Arahan hermes chat help untuk Hermes dalam Cortex.","hermes chat --help"),
    CortexCommandEntry("Hermes","Hermes Agents Help","Arahan hermes agents help untuk Hermes dalam Cortex.","hermes agents --help"),
    CortexCommandEntry("Ubuntu","Shell Functions","Senaraikan fungsi shell yang tersedia.","compgen -A function | head -40")
)

@Composable
private fun CortexCommandLibrary() {
    val context=LocalContext.current
    val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    var query by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf("") }
    var expandedCategories by remember { mutableStateOf(setOf<String>()) }
    val categories=listOf("Aksara","Ubuntu","Git","Hermes","OpenCode")
    val visibleCategories=remember(query) {
        val term=query.trim()
        categories.filter { category ->
            term.isBlank() || category.contains(term,true) || cortexCommandLibrary.any { entry ->
                entry.category==category && (
                    entry.title.contains(term,true) ||
                    entry.command.contains(term,true) ||
                    entry.description.contains(term,true)
                )
            }
        }
    }
    Column(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        CortexSearchField(query,{query=it})
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(7.dp)) {
            visibleCategories.forEach { category ->
                val entries=cortexCommandLibrary.filter { entry ->
                    entry.category==category && (
                        query.isBlank() ||
                        category.contains(query.trim(),true) ||
                        entry.title.contains(query,true) ||
                        entry.command.contains(query,true) ||
                        entry.description.contains(query,true)
                    )
                }
                val expanded=category in expandedCategories || query.isNotBlank()
                item(key="category-$category") {
                    AksaraGlassSurface(
                        Modifier.fillMaxWidth().aksaraBouncyClick {
                            expandedCategories=if(category in expandedCategories) expandedCategories-category else expandedCategories+category
                        },
                        radius=14.dp,blur=3.dp,brush=GlassGradient,border=Color.Transparent
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=11.dp),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(9.dp)
                        ) {
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                Text(category,color=uiTextColor(pale),fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                                Text("${entries.size} commands",color=uiTextColor(muted),fontSize=9.sp)
                            }
                            AksaraIcon(if(expanded)"chevron-up" else "chevron-down",Modifier.size(15.dp),AksaraUnifiedGlass.secondary)
                        }
                    }
                }
                if(expanded) items(entries) { entry ->
                    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=14.dp,blur=3.dp,brush=GlassGradient,border=Color.Transparent) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)
                        ) {
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                Text(entry.title,color=uiTextColor(pale),fontSize=11.sp,fontWeight=FontWeight.SemiBold)
                                Text(entry.command,color=uiTextColor(pale),fontFamily=FluidityTypography.mono,fontSize=10.sp)
                                if(copied==entry.title) Text("Copied",color=green,fontSize=9.sp)
                            }
                            AksaraGlassSurface(
                                Modifier.size(40.dp).aksaraBouncyClick(onClick={
                                    clipboard.setPrimaryClip(ClipData.newPlainText(entry.title,entry.command))
                                    val prefs=context.getSharedPreferences("cortex_input",Context.MODE_PRIVATE)
                                    val previous=runCatching { org.json.JSONArray(prefs.getString("clipboard_history","[]") ?: "[]") }.getOrDefault(org.json.JSONArray())
                                    val next=org.json.JSONArray().put(entry.command)
                                    for(i in 0 until previous.length()) {
                                        val value=previous.optString(i)
                                        if(value.isNotBlank() && value!=entry.command && next.length()<19) next.put(value)
                                    }
                                    prefs.edit().putString("clipboard_history",next.toString()).apply()
                                    copied=entry.title
                                }),
                                radius=20.dp,blur=1.dp,border=Color.Transparent
                            ) {
                                Box(Modifier.fillMaxSize().semantics { contentDescription="Copy ${entry.title} command" },
                                    contentAlignment=Alignment.Center) {
                                    AksaraIcon(if(copied==entry.title)"check" else "copy",Modifier.size(18.dp),
                                        if(copied==entry.title)green else Color.White)
                                }
                            }
                        }
                    }
                }
            }
            if(visibleCategories.isEmpty()) item {
                Text("No matching commands.",color=uiTextColor(pale),fontSize=11.sp,
                    modifier=Modifier.fillMaxWidth().padding(16.dp))
            }
        }
    }
}

@Composable
private fun CortexCompactMetrics(metrics:CortexMetrics?,onClick:()->Unit) {
    val context=LocalContext.current
    val cpu=metrics?.cpu?.let{"${(it*100).toInt()}%"} ?: "—"
    val ram=metrics?.availableRam?.let{android.text.format.Formatter.formatShortFileSize(context,it)} ?: "—"
    val disk=metrics?.availableStorage?.let{android.text.format.Formatter.formatShortFileSize(context,it)} ?: "—"
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick=onClick)
            .semantics { contentDescription="Runtime metrics. App CPU excludes Linux child processes. Tap for System Monitor." }
            .padding(horizontal=4.dp,vertical=5.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)
    ) {
        Text("APP $cpu",color=uiTextColor(pale),fontSize=8.sp,maxLines=1)
        Text("RAM $ram",color=uiTextColor(pale),fontSize=8.sp,maxLines=1)
        Text("DISK $disk",color=uiTextColor(pale),fontSize=8.sp,maxLines=1)
    }
}

private data class CortexMetrics(val cpu:Float?,val memory:Float?,val storage:Float?,val availableRam:Long?,val availableStorage:Long?,val thermal:String,val governor:Boolean,val uptime:Long,val sampledAt:Long)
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
                            System.currentTimeMillis())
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
    Text("System Monitor · Live",color=uiAccent(),fontSize=13.sp)
    val m=metrics
    if(m==null) Text("Menunggu bacaan runtime…",color=uiTextColor(muted),fontSize=12.sp)
    else {
        CortexMeter("Aksara App CPU",m.cpu)
        CortexMeter("Device RAM",m.memory)
        CortexMeter("Storage Usage",m.storage)
        CortexStatusLine("Available RAM",m.availableRam?.let{android.text.format.Formatter.formatFileSize(context,it)} ?: "—")
        CortexStatusLine("Free Storage",m.availableStorage?.let{android.text.format.Formatter.formatFileSize(context,it)} ?: "—")
        CortexStatusLine("Sampled",java.text.DateFormat.getTimeInstance().format(java.util.Date(m.sampledAt)))
        CortexStatusLine("Thermal Status",m.thermal)
        CortexStatusLine("Resource Governor",if(m.governor) "Normal" else "Restricted",if(m.governor) green else gold)
        CortexStatusLine("Runtime Uptime",if(readySince>0) android.text.format.DateUtils.formatElapsedTime(m.uptime/1000) else "—")
    }
    HorizontalDivider(color=glassEdge)
    CortexStatusLine("Active Sessions",active.toString(),gold)
    CortexStatusLine("Native ELF Loader",if(status=="Ready") "Verified" else status,if(status=="Ready") green else gold)
    CortexStatusLine("Developer Overlay",when(overlayReady){true->"Verified";false->"Degraded";null->"Not Checked"},if(overlayReady==true) green else gold)
}

@Composable
private fun CortexMeter(label:String,value:Float?) {
    Row(Modifier.fillMaxWidth()) {
        Text(label,color=uiTextColor(pale),fontSize=12.sp,modifier=Modifier.weight(1f))
        Text(value?.let { "${(it*100).toInt()}%" } ?: "N/A",color=uiAccent(),fontSize=12.sp)
    }
    if(value!=null) LinearProgressIndicator(progress={value},modifier=Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),color=uiAccent(),trackColor=AksaraUnifiedGlass.muted.copy(alpha=.22f),drawStopIndicator={})
}


@Composable
private fun CortexStatusLine(label:String,value:String,color:Color=pale) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(label,color=uiTextColor(muted),fontSize=12.sp,modifier=Modifier.weight(1f))
        Text(value,color=color,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun CortexSearchField(value:String,onChange:(String)->Unit) {
    AksaraGlobalSearchField(
        value=value,
        onValueChange=onChange,
        modifier=Modifier.fillMaxWidth(),
        placeholder="",
        contentDescription="Carian Cortex",
        height=52.dp,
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
            while(true) {
                allowed=withContext(Dispatchers.IO) { NativeResourceGovernor.allowExtraWork(context) }
                delay(2500)
            }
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
        Icon(painterResource(R.drawable.aksara_runtime_status),contentDescription=null,tint=uiIconAccent(),modifier=Modifier.fillMaxSize(.46f))
    }
}

@Composable
private fun CortexInitialization(status:String,stage:Int,progress:Int,modifier:Modifier=Modifier) {
    val installing=status=="Installing"
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
        Text("Aksara Cortex akan menyediakan persekitaran Ubuntu 26.04 ARM64 terus dalam Android melalui Native ELF Loader.",color=uiTextColor(pale),fontSize=13.sp)
        for (label in listOf("Tanpa PRoot","Tanpa Root Access","ARM64 Architecture","Glibc Environment","Android Integration","Developer Toolchain","OpenCode Coding Agent","Hermes Autonomous Agent","Persistent Storage","Background Execution")) {
            Text("• $label",color=uiTextColor(pale),fontSize=12.sp)
        }
        HorizontalDivider(color=glassEdge)
        CortexStatusLine("Base RootFS","Bundled")
        if(installing) {
            val steps=listOf("Ubuntu RootFS","Filesystem Configuration","Runtime Integrity Verification")
            steps.forEachIndexed { i,label ->
                val n=i+1
                CortexStatusLine(label,when {stage>n -> "Completed";stage==n -> "Running";else->"Pending"},if(stage>n) green else gold)
            }
            if(stage==1) {
                LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth(),color=uiAccent())
                CortexStatusLine("RootFS Extraction","$progress%")
            } else LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiAccent())
        } else {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Taip SETUJU untuk mula.",color=uiAccent(),fontSize=12.sp,modifier=Modifier.weight(1f))
                Text("Awaiting Consent",color=gold,fontSize=12.sp,maxLines=1)
            }
        }
    }
}


private data class CortexPackageGroup(val name:String,val packages:List<String>,val command:String)
private val cortexPackageGroups=listOf(
    CortexPackageGroup("Git & Essential",listOf("git","gh","openssh-client","curl","wget","nano"),"git gh openssh-client curl wget nano"),
    CortexPackageGroup("Language Runtime",listOf("python3","python3-venv","python3-pip","nodejs","npm"),"python3 python3-venv python3-pip nodejs npm"),
    CortexPackageGroup("Native Toolchain",listOf("gcc","g++","dpkg-dev","cmake","make","rustc","cargo"),"gcc g++ dpkg-dev cmake make rustc cargo"),
    CortexPackageGroup("Media & Utilities",listOf("ffmpeg","vim","tmux","htop","dnsutils"),"ffmpeg vim tmux htop dnsutils")
)

@Composable
private fun CortexPackagesPanel(runtime:String,command:(String)->Unit) {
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
    if(runtime!="Ready") {Text("Initialize Ubuntu sebelum mengurus packages.",color=uiTextColor(muted),fontSize=12.sp);return}
    val inventory=versions
    Text("Developer Environment",color=uiAccent(),fontSize=13.sp,fontFamily=FluidityTypography.heading)
    if(issue) Text("Inventory tidak tersedia. Buka semula dialog untuk cuba lagi.",color=uiAccent(),fontSize=11.sp)
    if(inventory==null&&!issue) LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiAccent())
    if(selected==null) {
        for(group in cortexPackageGroups) {
            val count=inventory?.let{m->group.packages.count{it in m}}
            AksaraGlassSurface(Modifier.fillMaxWidth().clickable {selected=group;query=""},radius=13.dp,blur=4.dp,brush=GlassGradient,border=glassEdge) {
                Row(Modifier.fillMaxWidth().padding(9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    AksaraIcon(when(group.name){"Git & Essentials"->"repo-branch";"Language Runtime"->"code";"Native Toolchain"->"toolchain";else->"utilities"},Modifier.size(17.dp),gold)
                    Column(Modifier.weight(1f)) {
                        Text(group.name,color=uiTextColor(pale),fontSize=13.sp,fontWeight=FontWeight.Medium)
                    }
                    Text(packageCountLabel(count,group.packages.size),color=if(count==group.packages.size) green else gold,fontSize=11.sp)
                }
            }
        }
        if(inventory==null || cortexPackageGroups.any{g->g.packages.any{inventory?.containsKey(it)!=true}}) CortexModalAction("Install All Developer Tools","package"){command(CortexPreviewRuntime.packageCommand)}
    } else {
        val group=selected!!
        TextButton(onClick={selected=null}){Text("Back to Packages",color=uiAccent())}
        Text(group.name,color=uiAccent(),fontSize=14.sp,fontFamily=FluidityTypography.heading)
        CortexSearchField(query,{query=it})
        group.packages.filter{it.contains(query,true)}.forEach{pkg->
            CortexStatusLine(pkg,inventory?.get(pkg) ?: if(inventory==null) "Checking" else "Missing",if(inventory?.containsKey(pkg)==true) green else muted)
        }
        val missing=group.packages.filter{inventory?.containsKey(it)!=true}
        if(inventory!=null && missing.isNotEmpty()) CortexModalAction("Install Missing Packages","package"){command("sudo apt-get update && sudo apt-get install --no-remove -y "+missing.joinToString(" "))}
    }
}

@Composable
private fun CortexGitHubPanel(runtime:String,command:(String)->Unit) {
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
    Text("Connection Status",color=uiAccent(),fontSize=13.sp,fontFamily=FluidityTypography.heading)
    if(runtime!="Ready"){Text("Initialize Ubuntu dahulu.",color=uiTextColor(muted),fontSize=12.sp);return}
    for((key,label) in listOf("git" to "Git Runtime","gh" to "GitHub CLI","auth" to "Authentication","helper" to "Credential Helper","ssh" to "SSH Client")) {
        val value=local[key] ?: "Checking"
        CortexStatusLine(label,value,if(value in setOf("Configured","Detected")) green else muted)
    }
    account?.let{CortexStatusLine("GitHub Account",it,if(it=="Verification Failed") gold else green)}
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

@Composable
private fun CortexDoctorPanel(runtime:String,command:(String)->Unit,recheck:()->Unit) {
    val context=LocalContext.current
    var request by remember(runtime) { mutableIntStateOf(1) }
    var quick by remember(runtime) { mutableStateOf(true) }
    var network by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<String>>(emptyList()) }
    var exit by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(request,runtime) {
        if(request>0 && runtime=="Ready") {
            running=true;lines=emptyList();exit=null
            try {
                val result=if(quick) CortexPanelProbe.quickDoctor(context){lines=it} else CortexPanelProbe.doctor(context,network){lines=it}
                lines=result.lines;exit=result.exit
            }catch(e:CancellationException){throw e}catch(_:Exception){exit=70}finally{running=false}
        }
    }
    Text("Runtime Health Diagnostics",color=uiAccent(),fontSize=13.sp,fontFamily=FluidityTypography.heading)
    if(runtime!="Ready"){Text("Runtime belum Ready.",color=uiTextColor(muted),fontSize=12.sp);CortexModalAction("Recheck Runtime","refresh",recheck);return}
    val checks=lines.filter{it.startsWith("[PASS]")||it.startsWith("[FAIL")||it.startsWith("[MISSING]")||it.startsWith("[AGENT]")||it.startsWith("[LIMITED]")||it.startsWith("HTTP ")}
    if(running) LinearProgressIndicator(modifier=Modifier.fillMaxWidth(),color=uiAccent())
    if(checks.isEmpty()) {
        for(label in listOf("Runtime","Developer Tools","Python Environment","Node Environment","Agent Dependencies")) CortexStatusLine(label,if(running) "Running" else "Not Tested",muted)
    } else {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=220.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            val grouped=checks.groupBy { line ->
                val label=line.substringAfter("]","").trim().lowercase()
                when {
                    line.startsWith("HTTP ") || label.contains("dns") || label.contains("https") -> "Network"
                    label.contains("hermes") || label.contains("opencode") || line.startsWith("[AGENT]") -> "Agent Dependencies"
                    label.contains("python") -> "Python Environment"
                    label.contains("node") || label.contains("npm") || label.contains("pnpm") -> "Node Environment"
                    label.contains("rootfs") || label.contains("arm64") || label.contains("storage") || label.contains("glibc") || label.contains("loader") -> "Runtime"
                    else -> "Developer Tools"
                }
            }
            val order=listOf("Runtime","Developer Tools","Python Environment","Node Environment","Agent Dependencies","Network")
            items(grouped.entries.sortedBy{order.indexOf(it.key).let{index->if(index<0)Int.MAX_VALUE else index}},key={it.key}){(label,entries)->
                var expanded by remember(label){mutableStateOf(false)}
                val failed=entries.any{it.startsWith("[FAIL")||it.startsWith("[MISSING]")}
                val limited=entries.any{it.startsWith("[LIMITED]")||it.startsWith("[AGENT]")||it.contains("not execution tested",true)||it.startsWith("HTTP ")}
                val allPassed=entries.all{it.startsWith("[PASS]")} && !limited
                val presenceOnly=entries.all{it.startsWith("[PASS]")&&it.contains("not execution tested",true)}
                val summary=when{failed->"Failed";running->"Running";presenceOnly->"Present";allPassed->"Passed";else->"Limited / observed"}
                Column {
                    Row(Modifier.fillMaxWidth().clickable{expanded=!expanded}.padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                        Text(label,color=uiTextColor(pale),fontSize=11.sp,modifier=Modifier.weight(1f))
                        Text(summary,color=if(failed)Color(0xFFE07A88) else if(allPassed&&!running)green else gold,fontSize=10.sp)
                    }
                    if(expanded) entries.forEach{line->Text(line,color=when{line.startsWith("[FAIL")||line.startsWith("[MISSING]")->Color(0xFFE07A88);else->pale},fontSize=10.sp)}
                }
            }
        }
    }
    if(exit!=null) CortexStatusLine("Diagnostic Result",if(exit==0) "Completed" else "Exit $exit",if(exit==0)green else gold)
    if(running) TextButton(onClick={request=0;running=false;exit=null}){Text("Cancel Diagnostics",color=uiAccent())}
    else {
        CortexModalAction("Run Full Diagnostics","activity"){quick=false;network=false;request++}
        CortexModalAction("Network Diagnostics","network"){quick=false;network=true;request++}
        if(checks.any{it.contains("APT",true)||it.contains("Dpkg",true)} && checks.any{it.startsWith("[FAIL")&&(it.contains("APT",true)||it.contains("Dpkg",true))})
            CortexModalAction("Repair APT","utilities"){command("aksara-doctor --repair-apt")}
        if(checks.any{it.contains("Degraded")||it.contains("Interrupted")}) CortexModalAction("Recover Stale Readiness","refresh"){command("aksara-doctor --recover")}
        if(checks.any{it.startsWith("[FAIL")||it.startsWith("[MISSING]")})CortexModalAction("Repair Workstation (Offline)","toolchain"){command("aksara-doctor --repair-workstation")}
        CortexModalAction("Dependency Inventory","grid"){command("aksara-doctor --dependencies")}
    }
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
            if(staging)LinearProgressIndicator(Modifier.fillMaxWidth(),color=uiAccent())
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                TextButton(onClick={artifactView=false}) { Text("Linux Files",color=if(!artifactView)uiAccent() else muted) }
                TextButton(onClick={artifactView=true}) { Text("Chat Artifacts",color=if(artifactView)uiAccent() else muted) }
            }
            if(artifactView) {
                if(artifacts.isEmpty())Text("No artifacts",color=uiTextColor(muted),fontSize=12.sp)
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
                                    }){Text("Attach to Chat",color=uiAccent())}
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
