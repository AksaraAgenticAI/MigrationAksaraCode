package my.aksara.nativeapp.core.linux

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatWallpaper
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

private val red = Color(0xFFCB303C)
private val gold = Color(0xFFF0C27C)
private val pale = Color(0xFFF7EDE4)
private val panel = Color(0xCC19141A)
private val glassTint = Brush.verticalGradient(listOf(Color(0x246F2833), Color(0x25101722)))
private val terminalTint = Brush.verticalGradient(listOf(Color(0x73101218), Color(0x73101218)))
private val shape = RoundedCornerShape(15.dp)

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
    var detail by mutableStateOf("Menyemak Cortex ARM64…")
        private set
    var session by mutableStateOf<TerminalSession?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var terminal: TerminalView? = null
    private var ctrl = false
    init {
        AksaraRuntimeService.stopTerminal = { stopSession() }
        checkRuntime()
    }

    private fun stopSession() {
        session?.finishIfRunning()
        AksaraRuntimeService.updateTerminal(false)
    }

    fun checkRuntime() {
        if (busy || session?.isRunning == true) return
        busy = true
        viewModelScope.launch {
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
                    detail = "Taip setuju untuk memasang Ubuntu 26.04 ARM64. Arkib base dibundel dalam APK."
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = "Error"; detail = e.message.orEmpty().take(750) }
            finally { busy = false }
        }
    }

    fun submit(text: String) {
        if (busy) return
        if (session?.isRunning == true) {
            AksaraRuntimeService.start(getApplication<Application>())
            session?.write(text + "\r")
        } else if (text.trim().equals("setuju", true)) {
            busy = true
            status = "Installing"
            detail = "Memasang Ubuntu…"
            viewModelScope.launch {
                try {
                    val developerReady = withContext(Dispatchers.IO) {
                        CortexPreviewRuntime.install(getApplication()) { percent ->
                            viewModelScope.launch { progress = percent.coerceIn(0,100) }
                        }
                    }
                    startSession(developerReady)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { status = "Error"; detail = e.message.orEmpty().take(750) }
                finally { busy = false }
            }
        } else checkRuntime()
    }

    private fun startSession(developerReady: Boolean) {
        val app = getApplication<Application>()
        AksaraRuntimeService.start(app)
        session?.finishIfRunning()
        val next = TerminalSession(CortexPreviewRuntime.runner(app).absolutePath,
            CortexPreviewRuntime.home(app).absolutePath,
            CortexPreviewRuntime.argv(app, "-l", "-i"), CortexPreviewRuntime.env(app), 3000, this)
        session = next
        terminal?.attachSession(next)
        status = "Ready"
        AksaraRuntimeService.updateTerminal(true)
        detail = if (developerReady) "Ubuntu & glibc development overlay lulus. Packages tersedia untuk setup." else "Ubuntu lulus; glibc development overlay belum lengkap. Tutup sesi dan cuba Doctor semula."
    }

    fun attach(view: TerminalView) {
        terminal = view
        view.setTerminalViewClient(this)
        session?.let { if (view.currentSession !== it) view.attachSession(it) }
    }
    fun detach(view: TerminalView) { if (terminal === view) terminal = null }
    fun interrupt() { session?.takeIf { it.isRunning }?.write("\u0003") }
    fun clipboard(): String = (getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
        .primaryClip?.getItemAt(0)?.coerceToText(getApplication())?.toString().orEmpty().take(8192)
    fun importDocument(uri: Uri) {
        viewModelScope.launch { detail = try { CortexPreviewRuntime.importFile(getApplication(), uri) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { "Import gagal: " + e.message.orEmpty().take(150) } }
    }
    fun exportDocument(relative: String, uri: Uri) {
        viewModelScope.launch { detail = try { CortexPreviewRuntime.exportFile(getApplication(), relative, uri); "Export selesai." }
            catch (e: CancellationException) { throw e } catch (e: Exception) { "Export gagal: " + e.message.orEmpty().take(150) } }
    }
    override fun onCleared() { session?.finishIfRunning(); terminal = null; super.onCleared() }
    override fun onTextChanged(changedSession: TerminalSession) { if (session === changedSession) terminal?.onScreenUpdated() }
    override fun onTitleChanged(changedSession: TerminalSession) { terminal?.invalidate() }
    override fun onSessionFinished(finishedSession: TerminalSession) {
        if (session === finishedSession) {
            status = "Stopped"
            AksaraRuntimeService.updateTerminal(false)
            detail = "Sesi tamat (exit " + runCatching { finishedSession.exitStatus }.getOrDefault(-1) + "). Tekan Enter untuk memulakan semula."
            terminal?.onScreenUpdated()
        }
    }
    override fun onCopyTextToClipboard(session: TerminalSession, text: String) {
        (getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Aksara Cortex", text))
    }
    override fun onPasteTextFromClipboard(session: TerminalSession?) { session?.write(clipboard()) }
    override fun onBell(session: TerminalSession) {}
    override fun onColorsChanged(session: TerminalSession) { terminal?.setBackgroundColor(android.graphics.Color.TRANSPARENT); terminal?.invalidate() }
    override fun onTerminalCursorStateChange(state: Boolean) {}
    override fun getTerminalCursorStyle(): Int? = null
    override fun onScale(scale: Float) = 1f
    override fun onSingleTapUp(e: MotionEvent) {
        terminal?.let { view -> view.requestFocus(); (getApplication<Application>().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(view, InputMethodManager.SHOW_IMPLICIT) }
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
    override fun readAltKey() = false
    override fun readShiftKey() = false
    override fun readFnKey() = false
    override fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: TerminalSession) = false
    override fun onEmulatorSet() { terminal?.onScreenUpdated() }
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
    var input by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf("") }
    var exportPath by rememberSaveable { mutableStateOf("") }
    var storageFolder by rememberSaveable { mutableStateOf("") }
    var browserRequest by remember { mutableStateOf<String?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm.session, lifecycle) {
        while (vm.session != null) {
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && browserRequest==null) {
                browserRequest=withContext(Dispatchers.IO) { runCatching { CortexPreviewRuntime.takeBrowserRequest(context) }.getOrNull() }
            }
            delay(750)
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importDocument) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let { vm.exportDocument(exportPath,it) } }
    LaunchedEffect(dialog,browserRequest) { onDialogVisibilityChange(dialog.isNotEmpty() || browserRequest!=null) }
    DisposableEffect(Unit) { onDispose { onDialogVisibilityChange(false) } }
    BackHandler { if(browserRequest!=null) browserRequest=null else if (dialog.isNotEmpty()) dialog="" else onBack() }
    fun command(value: String) { input = value; dialog="" }
    val backdrop = remember { HazeState() }
    val margins = aksaraDeviceMargins()
    CompositionLocalProvider(LocalBackdrop provides backdrop, LocalGlassOutlineAccent provides red) {
    Box(Modifier.fillMaxSize()) {
    ChatWallpaper(Modifier.fillMaxSize().hazeSource(backdrop))
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=margins.horizontal)
        .padding(top=margins.top,bottom=margins.bottom),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        AksaraGlassSurface(Modifier.fillMaxWidth(),radius=19.dp,blur=9.dp,brush=glassTint) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("A",color=gold,fontSize=31.sp,modifier=Modifier.padding(end=12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Aksara Linux",color=pale,fontSize=22.sp)
                    Text("Cortex Engine",color=gold,fontSize=13.sp)
                }
                Text(vm.status,color=if(vm.status=="Ready") Color(0xFF77D3A0) else gold,fontSize=12.sp)
            }
            Text("Ubuntu 26.04 ARM64 · Rootless · QA",color=gold,fontSize=11.sp)
        }
        }
        AksaraGlassSurface(Modifier.weight(1f).fillMaxWidth(),radius=19.dp,blur=22.dp,brush=terminalTint) {
        Column(Modifier.fillMaxSize().padding(6.dp)) {
            Row(Modifier.fillMaxWidth().background(Color(0x203F1B22), RoundedCornerShape(12.dp)).padding(8.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(">_  Aksara Linux Terminal",color=gold,fontSize=13.sp,modifier=Modifier.weight(1f))
                Text("Ctrl+C",color=gold,fontSize=12.sp,modifier=Modifier.clickable { vm.interrupt() }.padding(4.dp))
            }
            if (vm.session != null) {
                AndroidView(factory={ ctx -> TerminalView(ctx,null).apply {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 10f, ctx.resources.displayMetrics).toInt().coerceAtLeast(1))
                    setTypeface(android.graphics.Typeface.MONOSPACE)
                    isFocusable=true; isFocusableInTouchMode=true
                    vm.attach(this)
                } }, update={ vm.attach(it) }, onRelease={ vm.detach(it) }, modifier=Modifier.weight(1f).fillMaxWidth())
            } else {
                Column(Modifier.weight(1f).padding(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("Cortex Engine · " + vm.status,color=gold,fontFamily=FontFamily.Monospace,fontSize=14.sp)
                    Text(vm.detail,color=pale,fontSize=13.sp,modifier=Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()))
                    if(vm.status=="Error") TextButton(onClick={vm.checkRuntime()}) { Text("Cuba lagi",color=gold) }
                    if (vm.status=="Installing") LinearProgressIndicator(progress={vm.progress/100f},modifier=Modifier.fillMaxWidth(),color=red)
                    Text("Terminal berkongsi sandbox Aksara. Jalankan hanya arahan dan pakej yang kau percayai.",color=Color(0xFFD6AAA8),fontSize=12.sp)
                }
            }
            if (vm.session != null) Text(vm.detail,color=gold,fontSize=10.sp,maxLines=2)
        }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Storage","GitHub","Packages","Doctor").forEach { item ->
                AksaraGlassSurface(Modifier.weight(1f).clickable {
                    if(item=="Doctor" && vm.session?.isRunning==true) command(CortexPreviewRuntime.doctorCommand) else dialog=item
                },radius=15.dp,blur=9.dp,brush=glassTint) {
                    Box(Modifier.fillMaxWidth().padding(vertical=11.dp),contentAlignment=Alignment.Center) { Text(item,color=gold,fontSize=11.sp) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            AksaraGlassSurface(Modifier.clickable { input=vm.clipboard() },radius=15.dp,blur=9.dp,brush=glassTint) {
                Text("Paste",color=gold,fontSize=12.sp,modifier=Modifier.padding(10.dp))
            }
            OutlinedTextField(value=input,onValueChange={input=it},modifier=Modifier.weight(1f),singleLine=true,
                shape=shape, keyboardOptions=KeyboardOptions(imeAction=ImeAction.Send), keyboardActions=KeyboardActions(onSend={if(!vm.busy){val value=input;input="";vm.submit(value)}}),
                placeholder={Text("Type a command…",fontSize=11.sp,color=pale.copy(alpha=.6f))},textStyle=LocalTextStyle.current.copy(fontSize=13.sp,color=pale),
                colors=OutlinedTextFieldDefaults.colors(focusedBorderColor=gold,unfocusedBorderColor=red,focusedTextColor=pale,unfocusedTextColor=pale,cursorColor=gold))
            AksaraGlassSurface(Modifier.clickable(enabled=!vm.busy) { val value=input; input=""; vm.submit(value) },radius=15.dp,blur=9.dp,brush=glassTint) {
                Text("Enter",color=gold,fontSize=12.sp,modifier=Modifier.padding(12.dp))
            }
        }
    }
    }
    }
    browserRequest?.let { url ->
        AlertDialog(onDismissRequest={browserRequest=null},title={Text("Open Android browser",color=gold)},containerColor=panel,
            text={Text(url,color=pale,maxLines=6)},
            confirmButton={TextButton(onClick={browserRequest=null;runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }}) { Text("Open",color=gold) }},
            dismissButton={TextButton(onClick={browserRequest=null}) {Text("Cancel",color=gold)}})
    }
    if(dialog.isNotEmpty()) AlertDialog(onDismissRequest={dialog=""},title={Text(dialog,color=gold)},containerColor=panel,
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            when(dialog) {
                "Storage" -> {
                    Text(if(android.os.Environment.isExternalStorageManager()) "Shared storage: Granted · /storage/emulated/0" else "Shared storage: Belum diberikan. Import/export picker masih tersedia.",color=pale,fontSize=12.sp)
                    TextButton(onClick={runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:"+context.packageName))) }}) {Text("Storage permission",color=gold)}
                    CortexStorageBrowser(
                        folder=storageFolder,
                        onFolder={storageFolder=it},
                        onImport={dialog="";importer.launch(arrayOf("*/*"))},
                        onExport={entry->
                            exportPath=entry.relative
                            dialog=""
                            exporter.launch(entry.name)
                        }
                    )
                }
                "GitHub" -> {
                    Text("Pasang gh melalui Packages dahulu. Login device flow; token kekal di dalam home Cortex. Jangan kongsi token dalam chat.",color=pale)
                    TextButton(onClick={command("gh auth login --hostname github.com --web --git-protocol https")}) { Text("Login command",color=gold) }
                    TextButton(onClick={context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/login/device")))}) { Text("Open device login",color=gold) }
                    TextButton(onClick={command(CortexPreviewRuntime.credentialCommand)}) { Text("Setup Git credentials (shell helper)",color=gold) }
                    TextButton(onClick={command(CortexPreviewRuntime.trustCommand)}) { Text("Trust current repo only",color=gold) }
                    TextButton(onClick={command("gh api user --jq .login")}) { Text("Verify GitHub account",color=gold) }
                }
                "Packages" -> {
                    Text("Developer toolkit dipasang dari Ubuntu APT melalui arahan yang kau sahkan. Perlu internet dan storan mencukupi.",color=pale)
                    TextButton(onClick={command("sudo apt-get check; apt-mark showhold; apt-cache policy libc6 libc6-dev libc-dev-bin")}) { Text("Check APT dependencies",color=gold) }
                    TextButton(onClick={command("sudo apt-get update && sudo apt-get install --no-remove -y git gh openssh-client curl wget nano tmux")}) { Text("Install Git & essentials",color=gold) }
                    TextButton(onClick={command("sudo apt-get install --no-remove -y python3 python3-venv python3-pip nodejs npm")}) { Text("Install Python & Node.js",color=gold) }
                    TextButton(onClick={command("sudo apt-get install --no-remove -y gcc g++ dpkg-dev cmake make rustc cargo")}) { Text("Install compilers",color=gold) }
                    TextButton(onClick={command("sudo apt-get install --no-remove -y ffmpeg vim htop dnsutils")}) { Text("Install media & utilities",color=gold) }
                    TextButton(onClick={command(CortexPreviewRuntime.packageCommand)}) { Text("Install all developer tools",color=gold) }
                    TextButton(onClick={command("sudo apt-get remove golang-go golang-1.26-go golang-1.26-src")}) { Text("Remove unused Go (review APT plan)",color=gold) }
                    TextButton(onClick={command("apt list --installed")}) { Text("List installed packages",color=gold) }
                }
                else -> { Text(vm.detail,color=pale); TextButton(onClick={dialog="";vm.checkRuntime()}) {Text("Recheck runtime",color=gold)} }
            }
        }},
        confirmButton={TextButton(onClick={dialog=""}){Text("Close",color=gold)}})
}

@Composable
private fun CortexStorageBrowser(
    folder: String,
    onFolder: (String) -> Unit,
    onImport: () -> Unit,
    onExport: (CortexPreviewRuntime.StorageEntry) -> Unit
) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var listing by remember(folder) { mutableStateOf<CortexPreviewRuntime.StorageListing?>(null) }
    var error by remember(folder) { mutableStateOf<String?>(null) }
    var loading by remember(folder) { mutableStateOf(true) }
    var selected by remember(folder) { mutableStateOf<CortexPreviewRuntime.StorageEntry?>(null) }
    LaunchedEffect(folder, refresh) {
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
        Text(if(folder.isEmpty()) "/home" else "/home/$folder",color=gold,fontFamily=FontFamily.Monospace,fontSize=12.sp)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=onImport) { Text("Import",color=gold) }
            TextButton(onClick={refresh++},enabled=!loading) { Text("Refresh",color=gold) }
            if(folder.isNotEmpty()) TextButton(onClick={onFolder(folder.substringBeforeLast('/', ""))}) { Text("Up",color=gold) }
        }
        when {
            loading -> LinearProgressIndicator(Modifier.fillMaxWidth(),color=gold)
            error!=null -> Text(error.orEmpty(),color=pale,fontSize=13.sp)
            listing?.entries.isNullOrEmpty() -> Text("Folder kosong. Fail daripada terminal akan muncul di sini.",color=pale,fontSize=13.sp)
            else -> {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=280.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    items(listing?.entries.orEmpty(),key={it.relative}) { entry ->
                        val active = selected?.relative == entry.relative
                        Row(Modifier.fillMaxWidth().clip(shape)
                            .background(if(active) Color(0x345E4240) else Color(0x181F2936))
                            .border(1.dp,if(active) gold else red.copy(alpha=.32f),shape)
                            .clickable { if(entry.directory) onFolder(entry.relative) else selected=entry }
                            .padding(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(entry.name,color=pale,fontSize=13.sp,maxLines=2)
                                Text(if(entry.directory) "Folder" else android.text.format.Formatter.formatFileSize(context,entry.bytes),color=gold,fontSize=11.sp)
                            }
                            Text(if(entry.directory) "›" else if(active) "✓" else "·",color=gold)
                        }
                    }
                }
                if(listing?.truncated==true) Text("500 entri pertama. Buka subfolder untuk melihat fail lain.",color=gold,fontSize=11.sp)
            }
        }
        val file = selected
        if(file!=null && !loading) {
            Text("Dipilih: " + file.name,color=pale,fontSize=12.sp,maxLines=2)
            if(file.bytes > 256L*1024*1024) Text("Melebihi had export 256 MiB.",color=gold,fontSize=12.sp)
            TextButton(onClick={onExport(file)},enabled=file.bytes<=256L*1024*1024) { Text("Export file",color=gold) }
        }
    }
}
