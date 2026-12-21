package my.aksara.nativeapp.core.linux

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File

/**
 * Real PTY-backed Android terminal sessions.
 *
 * Runtime label is deliberately "Android shell" until a self-contained
 * Linux userland has passed its independent executable/bootstrap checks.
 * No root, su or automatic privileged commands are used.
 */
internal object LinuxMonitorSnapshot {
    data class Session(val name:String,val pid:Int,val running:Boolean,val ended:Boolean,val exitCode:Int?)
    private val mutable=kotlinx.coroutines.flow.MutableStateFlow<List<Session>>(emptyList())
    val sessions:kotlinx.coroutines.flow.StateFlow<List<Session>> = mutable
    private var owner=java.lang.ref.WeakReference<AksaraLinuxViewModel>(null)
    fun attach(vm:AksaraLinuxViewModel){owner=java.lang.ref.WeakReference(vm)}
    fun detach(vm:AksaraLinuxViewModel){if(owner.get()===vm){owner.clear();publish(emptyList())}}
    fun publish(rows:List<Session>){mutable.value=rows}
    fun stop(pid:Int):Boolean=owner.get()?.stopOwnedSession(pid)?:false
}

class AksaraLinuxViewModel(app: Application) : AndroidViewModel(app),
    TerminalSessionClient, TerminalViewClient {

    class Slot(val name: String, val terminal: TerminalSession) {
        val startedAt: Long = System.currentTimeMillis()
        var ended by mutableStateOf(false)
        var endedAt by mutableStateOf<Long?>(null)
        var exitCode by mutableStateOf<Int?>(null)
    }

    val slots = mutableStateListOf<Slot>()
    var selected by mutableIntStateOf(0)
        private set
    /** Extra-key Ctrl/Alt: one-shot, consumed by the next key or character the terminal receives. */
    private val modifiers = TerminalModifierLatch()
    val ctrlDown get() = modifiers.ctrl
    val altDown get() = modifiers.alt
    var fontSize by mutableIntStateOf(
        app.getSharedPreferences("aksara_linux", Context.MODE_PRIVATE)
            .getInt("terminal_font_size", 15).coerceIn(11, 26))
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var vaultStatus by mutableStateOf<String?>(null)
        private set
    var vaultBusy by mutableStateOf(false)
        private set
    var advancedFolder by mutableStateOf<String?>(null)
        private set
    var installed by mutableStateOf(AksaraLinuxRuntime.installed(app))
        private set
    val bundleProblem: String? = AksaraLinuxRuntime.bundleProblem(app)
    val bundled: Boolean = bundleProblem == null
    var installing by mutableStateOf(false)
        private set
    var installStatus by mutableStateOf<String?>(null)
        private set
    var installProgress by mutableStateOf(LinuxInstallProgress(0, "Bersedia"))
        private set
    var restarting by mutableStateOf(false)
        private set

    private var terminalView: TerminalView? = null
    private var nextSlotNumber = 1

    init {
        LinuxMonitorSnapshot.attach(this)
        addSession()
        viewModelScope.launch {
            snapshotFlow { slots.map { slot -> slot.name+" · "+if(slot.ended)"Tamat (exit "+(slot.exitCode?.toString()?:"?")+")" else "PTY tersedia" } }
                .collect { publishMonitorSessions() }
        }
        if (!installed && bundled) watchSetupConsent()
        viewModelScope.launch {
            advancedFolder = withContext(Dispatchers.IO) {
                LinuxAdvancedStorage.connectedName(getApplication())
            }
        }
    }

    private fun watchSetupConsent() {
        viewModelScope.launch {
            val app = getApplication<Application>()
            while (!installed) {
                val accepted=withContext(Dispatchers.IO){
                    val token=AksaraLinuxBootstrap.consent(app)
                    !installing && token.isFile && runCatching{token.readText().trim()=="SETUJU"&&token.delete()}.getOrDefault(false)
                }
                if(accepted&&!installing)installKali()
                delay(250)
            }
        }
    }

    fun installKali() {
        if (installed || installing || !bundled) return
        installing = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.install.progress","idle")
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.install","installing")
        installProgress = LinuxInstallProgress(0, "Menyediakan ruang Linux")
        installStatus = installProgress.stage
        problem = null
        viewModelScope.launch {
            try {
                kotlinx.coroutines.runInterruptible(Dispatchers.IO) {
                    AksaraLinuxRuntime.install(getApplication()) { progress ->
                        AksaraLinuxBootstrap.progress(getApplication(), progress)
                        // Install runs on Dispatchers.IO; Compose snapshot state is
                        // safe to update from the worker. Runtime throttles callbacks
                        // to actual stage/percentage transitions.
                        installProgress = progress
                        installStatus = progress.stage
                        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.install.progress",progress.percent.toString())
                    }
                }
                installed = AksaraLinuxRuntime.installed(getApplication())
                require(installed) { "Pemasangan Kali tidak lengkap." }
                my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.install","installed")
                slots.forEach { it.terminal.finishIfRunning() }
                slots.clear()
                selected = 0
                clearModifiers()
                addSession()
                installStatus = "Kali dipasang. Sesi Linux dimulakan."
                AksaraLinuxBootstrap.done(getApplication()).writeText(
                    "[OK] Kali Linux sedia digunakan.\n")
            } catch (cancelled:kotlinx.coroutines.CancellationException) { throw cancelled
            } catch (failure: Exception) {
                problem = failure.message ?: "Pemasangan Kali gagal."
                installStatus = "Pemasangan gagal."
                runCatching { AksaraLinuxBootstrap.output(getApplication()).appendText("[ERROR] " + problem + "\n") }
                runCatching { AksaraLinuxBootstrap.done(getApplication()).writeText("[FAILED] Mulakan semula sesi setup untuk cuba lagi.\n") }
            } finally {
                installing = false
                my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.install",if(installed)"installed" else "idle")
                my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.install.progress","idle")
            }
        }
    }

    /** A PTY belongs to a slot rather than to a recomposed terminal view. */
    private fun newSlot(name: String, agent:String?=null): Slot {
        val app = getApplication<Application>()
        val workspace = File(app.filesDir, "linux-workspace").apply { mkdirs() }
        val session = when {
            installed -> AksaraLinuxRuntime.createSession(app, this,agent)
            bundled -> AksaraLinuxBootstrap.createSession(app, this)
            else -> TerminalSession(
                "/system/bin/sh", workspace.absolutePath,
                arrayOf("/system/bin/sh", "-c",
                    "printf '%s\\n' \"[ERROR] \$AKSARA_KALI_ERROR\" 'Ini Android Shell, bukan Kali Linux.' 'Pasang APK ARM64 Kali yang disahkan; SETUJU belum tersedia.'; exec /system/bin/sh"),
                arrayOf("HOME=" + workspace.absolutePath,
                    "PATH=/system/bin:/system/xbin", "TERM=xterm-256color",
                    "LANG=en_US.UTF-8", "AKSARA_KALI_ERROR=" + (bundleProblem ?: "Bundle tidak tersedia")), 2000, this
            )
        }
        return Slot(name, session)
    }

    fun addSession() {
        if (slots.size >= 6 || (!installed && slots.isNotEmpty())) return
        try {
            val slot = newSlot((if (installed) "Linux " else "Shell ") + nextSlotNumber++)
            slots.add(slot)
            selected = slots.lastIndex
            clearModifiers()
            terminalView?.attachSession(slot.terminal)
            problem = if (!installed && !bundled) bundleProblem else null
        } catch (failure: Exception) {
            problem = failure.message ?: "Sesi PTY tidak dapat dimulakan."
        }
    }

    fun launchAgent(id:String):Boolean {
        if(!installed || installing || id !in setOf("opencode","hermes"))return false
        val name=if(id=="opencode")"OpenCode" else "Hermes Agent"
        val existing=slots.indexOfFirst{it.name==name && !it.ended}
        if(existing>=0){selectSession(existing);return true}
        if(slots.size>=6){problem="Tutup satu sesi Linux dahulu untuk membuka "+name;return false}
        return try{
            val slot=newSlot(name,id)
            slots.add(slot)
            selected=slots.lastIndex
            clearModifiers()
            terminalView?.attachSession(slot.terminal)
            problem=null
            true
        }catch(failure:Exception){problem=failure.message?:"Agent tidak dapat dimulakan.";false}
    }

    fun selectSession(index: Int) {
        if (index !in slots.indices || selected == index) return
        selected = index
        clearModifiers()
        terminalView?.attachSession(slots[index].terminal)
    }

    fun closeSession(index: Int) {
        if (index !in slots.indices) return
        val next = LinuxSessionSelection.afterClose(selected, index, slots.size)
        val old = slots.removeAt(index)
        old.terminal.finishIfRunning()
        clearModifiers()
        if (slots.isEmpty()) {
            selected = 0
            addSession()
        } else {
            selected = next
            terminalView?.attachSession(slots[selected].terminal)
        }
    }

    /** Restart a finished PTY in place. Reject duplicate taps and stale requests. */
    fun restartSession() {
        if (restarting || installing) return
        val plan = LinuxSessionSelection.restartPlan(
            selected, slots.map { it.name }, slots.getOrNull(selected)?.ended == true
        ) ?: return
        val old = slots[plan.index]
        restarting = true
        try {
            val replacement = newSlot(plan.name,when(plan.name){"OpenCode"->"opencode";"Hermes Agent"->"hermes";else->null})
            // Replace the exact old slot; a process-finished callback for old
            // cannot mark the replacement as terminated.
            slots[plan.index] = replacement
            old.terminal.finishIfRunning()
            clearModifiers()
            terminalView?.attachSession(replacement.terminal)
            problem = null
        } catch (failure: Exception) {
            problem = failure.message ?: "Gagal memulakan semula sesi Linux."
        } finally {
            restarting = false
        }
    }

    private fun clearModifiers() = modifiers.release()

    fun attach(view: TerminalView) {
        if (terminalView !== view) {
            terminalView = view
            view.setTerminalViewClient(this)
            view.setTextSize(fontSize)
        }
        val session = slots.getOrNull(selected)?.terminal ?: return
        if (view.currentSession !== session) view.attachSession(session)
    }

    fun detach(view: TerminalView) {
        if (terminalView === view) terminalView = null
    }

    fun send(sequence: String) {
        slots.getOrNull(selected)?.takeUnless { it.ended }?.terminal?.write(sequence)
    }

    fun extraKey(label: String) {
        when (label) {
            "CTRL", "ALT" -> {
                if (label == "CTRL") modifiers.toggleCtrl() else modifiers.toggleAlt()
                // The modified key is typed next: give the terminal the keyboard focus.
                if (modifiers.engaged) terminalView?.let { view -> view.requestFocus(); showKeyboard(view) }
            }
            "ENTER" -> if (slots.getOrNull(selected)?.ended == true) restartSession() else key(label)
            else -> key(label)
        }
    }

    /** Explicit tap only; all commands are literal compile-time read-only strings. */
    fun runQuickCommand(id: String) {
        val sequence = LinuxQuickCommands.sequence(id, installed) ?: return
        if (slots.getOrNull(selected)?.ended == true) {
            problem = "Sesi telah tamat. Mulakan semula untuk menghantar arahan."
            return
        }
        send(sequence)
    }

    fun resizeFont(delta: Int) {
        fontSize = (fontSize + delta).coerceIn(11, 26)
        getApplication<Application>().getSharedPreferences("aksara_linux", Context.MODE_PRIVATE)
            .edit().putInt("terminal_font_size", fontSize).apply()
        terminalView?.setTextSize(fontSize)
    }

    /** Explicit SAF actions from SYSTEM deck; no broad storage permissions. */
    fun exportVault(uri: Uri) {
        if (vaultBusy) return
        vaultBusy = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","running")
        vaultStatus = "Mengeksport projek..."
        viewModelScope.launch {
            try {
                val result = LinuxProjectVault.export(getApplication(), uri)
                vaultStatus = "Backup berjaya: " + result.files + " fail. SSH keys dikecualikan."
            } catch (cancelled:kotlinx.coroutines.CancellationException) { throw cancelled
            } catch (error: Exception) {
                vaultStatus = "Backup gagal: " + (error.message ?: "I/O tidak diketahui").take(140)
            } finally { vaultBusy = false;my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","idle") }
        }
    }

    fun importVault(uri: Uri) {
        if (vaultBusy) return
        vaultBusy = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","running")
        vaultStatus = "Menyemak arkib Linux..."
        viewModelScope.launch {
            try {
                val result = LinuxProjectVault.restore(getApplication(), uri)
                vaultStatus = "Import berjaya: " + result.files + " fail → " + result.location
            } catch (error: Exception) {
                vaultStatus = "Import gagal: " + (error.message ?: "I/O tidak diketahui").take(140)
            } finally { vaultBusy = false;my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","idle") }
        }
    }

    /** Android SAF -> /workspace/imports; never auto-executes imported scripts. */
    fun importFiles(uris: List<Uri>) {
        if (vaultBusy || uris.isEmpty()) return
        vaultBusy = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","running")
        vaultStatus = "Menyalin fail ke workspace Linux..."
        viewModelScope.launch {
            try {
                val result = LinuxFileBridge.importDocuments(getApplication(), uris)
                vaultStatus = "FILES " + result.count + " fail (" +
                    (result.bytes / 1024) + " KiB) → " + result.guestDirectory
            } catch (error: Exception) {
                vaultStatus = "Import fail gagal: " +
                    (error.message ?: "Tidak dapat membaca fail.").take(140)
            } finally {
                vaultBusy = false
                my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","idle")
            }
        }
    }

    /** ADVANCED: link a user-selected Android SAF folder; no guest host path. */
    fun connectAdvancedFolder(uri: Uri) {
        if (vaultBusy) return
        vaultBusy = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","running")
        vaultStatus = "Menyambungkan folder Android..."
        viewModelScope.launch {
            try {
                val selected = withContext(Dispatchers.IO) {
                    LinuxAdvancedStorage.connect(getApplication(), uri)
                }
                advancedFolder = selected
                vaultStatus = "ADVANCED: Folder \"" + selected + "\" bersambung."
            } catch (error: Exception) {
                vaultStatus = "Folder gagal: " +
                    (error.message ?: "Akses Android tidak diberikan.").take(140)
            } finally { vaultBusy = false;my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","idle") }
        }
    }

    fun disconnectAdvancedFolder() {
        if (vaultBusy) return
        vaultBusy = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","running")
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    LinuxAdvancedStorage.disconnect(getApplication())
                }
                advancedFolder = null
                vaultStatus = "ADVANCED: Akses folder telah dibatalkan."
            } catch (error: Exception) {
                vaultStatus = "Tidak dapat membatalkan akses: " +
                    (error.message ?: "Tidak diketahui.").take(140)
            } finally { vaultBusy = false;my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","idle") }
        }
    }

    fun advancedPull() {
        if (vaultBusy) return
        vaultBusy = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","running")
        vaultStatus = "ADVANCED: Membaca folder Android..."
        viewModelScope.launch {
            try {
                val result = LinuxAdvancedStorage.pull(getApplication())
                vaultStatus = "PULL " + result.count + " fail → " + result.location +
                    if (result.skipped > 0) " (" + result.skipped + " folder dilangkau)" else ""
            } catch (error: Exception) {
                vaultStatus = "PULL gagal: " +
                    (error.message ?: "Ralat Android Folder Provider.").take(140)
            } finally { vaultBusy = false;my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","idle") }
        }
    }

    fun advancedPush() {
        if (vaultBusy) return
        vaultBusy = true
        my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","running")
        vaultStatus = "ADVANCED: Mengeksport /workspace/android-out..."
        viewModelScope.launch {
            try {
                val result = LinuxAdvancedStorage.push(getApplication())
                vaultStatus = "PUSH " + result.count + " fail → " + result.location +
                    if (result.skipped > 0) " (" + result.skipped + " entri dilangkau)" else ""
            } catch (error: Exception) {
                vaultStatus = "PUSH gagal: " +
                    (error.message ?: "Ralat Android Folder Provider.").take(140)
            } finally { vaultBusy = false;my.aksara.nativeapp.feature.chat.NativeRuntimeBus.publish("linux.storage","idle") }
        }
    }

    fun paste() {
        val clipboard = getApplication<Application>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)
            ?.coerceToText(getApplication())?.toString() ?: return
        send(text.take(8192))
    }

    override fun onCleared() {
        slots.forEach { it.terminal.finishIfRunning() }
        slots.clear()
        LinuxMonitorSnapshot.detach(this)
        terminalView = null
        super.onCleared()
    }

    // Session callbacks are dispatched by the Termux emulator's main handler.
    override fun onTextChanged(changedSession: TerminalSession) {
        if (slots.getOrNull(selected)?.terminal === changedSession)
            terminalView?.onScreenUpdated()
    }
    override fun onTitleChanged(changedSession: TerminalSession) {
        if (slots.getOrNull(selected)?.terminal === changedSession)
            terminalView?.invalidate()
    }
    private fun publishMonitorSessions(){
        LinuxMonitorSnapshot.publish(slots.map{slot->
            LinuxMonitorSnapshot.Session(slot.name,slot.terminal.pid,slot.terminal.isRunning,slot.ended,slot.exitCode)
        })
    }
    internal fun stopOwnedSession(pid:Int):Boolean{
        if(pid<=0)return false
        val slot=slots.firstOrNull{it.terminal.pid==pid&&!it.ended&&it.terminal.isRunning}?:return false
        slot.terminal.finishIfRunning()
        publishMonitorSessions()
        return true
    }
    override fun onSessionFinished(finishedSession: TerminalSession) {
        slots.firstOrNull { it.terminal === finishedSession }?.let {
            it.ended = true
            it.endedAt = System.currentTimeMillis()
            it.exitCode = runCatching { finishedSession.exitStatus }.getOrNull()
        }
        publishMonitorSessions()
        if (slots.getOrNull(selected)?.terminal === finishedSession)
            terminalView?.onScreenUpdated()
    }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        val manager = getApplication<Application>()
            .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("Aksara Linux", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) = paste()
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) {
        if (slots.getOrNull(selected)?.terminal === session) terminalView?.invalidate()
    }
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int? = null

    // TerminalViewClient: full keyboard, IME, selection and screen handling.
    override fun onScale(scale: Float): Float {
        if (scale > 1.10f) resizeFont(1)
        if (scale < 0.90f) resizeFont(-1)
        return 1f
    }
    override fun onSingleTapUp(e: MotionEvent) {
        val view = terminalView ?: return
        view.requestFocus()
        showKeyboard(view)
    }
    private fun showKeyboard(view: TerminalView) {
        val ime = getApplication<Application>()
            .getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        ime.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }
    /** An extra key, delivered through TerminalView with the latched modifiers (released by taking them). */
    private fun key(label: String) {
        val code = TerminalExtraKeys.keyCode(label) ?: return
        val session = slots.getOrNull(selected)?.takeUnless { it.ended }?.terminal ?: return
        val view = terminalView?.takeIf { it.currentSession === session } ?: return
        TerminalExtraKeys.dispatch(view, code, modifiers.takeMeta())
    }
    override fun shouldBackButtonBeMappedToEscape() = false
    override fun shouldEnforceCharBasedInput() = true
    override fun shouldUseCtrlSpaceWorkaround() = false
    override fun isTerminalViewSelected() = true
    override fun copyModeChanged(copyMode: Boolean) {}
    // A latched extra-key modifier applies to this key only (see TerminalModifierLatch).
    override fun onKeyDown(keyCode: Int, e: KeyEvent, session: TerminalSession): Boolean {
        val view = terminalView ?: return false
        val modified = modifiers.keyDown(e) ?: return false
        view.onKeyDown(keyCode, modified)
        return true
    }
    override fun onKeyUp(keyCode: Int, e: KeyEvent) = false
    override fun onLongPress(event: MotionEvent) = false
    override fun readControlKey() = modifiers.ctrl
    override fun readAltKey() = modifiers.alt
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession): Boolean { modifiers.onCodePoint(); return false }
    override fun onEmulatorSet() {
        publishMonitorSessions()
        terminalView?.onScreenUpdated()
    }

    override fun logError(tag: String, message: String) { Log.e(tag, message) }
    override fun logWarn(tag: String, message: String) { Log.w(tag, message) }
    override fun logInfo(tag: String, message: String) { Log.i(tag, message) }
    override fun logDebug(tag: String, message: String) { Log.d(tag, message) }
    override fun logVerbose(tag: String, message: String) { Log.v(tag, message) }
    override fun logStackTraceWithMessage(tag: String, message: String, e: Exception) {
        Log.e(tag, message, e)
    }
    override fun logStackTrace(tag: String, e: Exception) { Log.e(tag, "Terminal error", e) }
}
