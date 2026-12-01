package my.aksara.nativeapp.core.linux

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.lifecycle.viewmodel.compose.viewModel
import com.termux.view.TerminalView
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.feature.chat.ChatWallpaper
import my.aksara.nativeapp.feature.chat.LocalWorkspaceWallpaperBackdrop

/**
 * Linux V2 Control Deck: branded glass chrome around a real, opaque native PTY.
 * Compose never parses terminal output or emulates shell commands.
 */
@Composable
fun AksaraLinuxScreen(
    onBack: () -> Unit,
    onDialogVisibilityChange: (Boolean) -> Unit,
    vm: AksaraLinuxViewModel = viewModel()
) {
    val navigation=my.aksara.nativeapp.feature.chat.LocalWorkspaceNavigation.current
    val rootBackdrop=LocalWorkspaceWallpaperBackdrop.current
    val backdrop = rootBackdrop ?: remember { HazeState() }
    val margins = aksaraDeviceMargins()
    val context = LocalContext.current
    val backupPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.exportVault(uri)
    }
    val restorePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importVault(uri)
    }
    val filesPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.importFiles(uris)
    }
    val advancedTreePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.connectAdvancedFolder(uri)
    }
    val agentRequest by AksaraLinuxRuntime.agentRequest.collectAsState()
    LaunchedEffect(agentRequest,vm.installed,vm.installing,vm.slots.size){
        val agent=agentRequest
        if(agent!=null && vm.installed && !vm.installing && vm.launchAgent(agent)) AksaraLinuxRuntime.consumeAgent(agent)
    }
    val current = vm.slots.getOrNull(vm.selected)
    val diagnosticProposal by my.aksara.nativeapp.feature.chat.NativeEcosystemBridge.pending.collectAsState()
    var deck by rememberSaveable { mutableStateOf("keys") }
    var commandCategory by rememberSaveable { mutableStateOf("FILES") }
    BackHandler { onBack() }
    DisposableEffect(Unit) {
        onDialogVisibilityChange(false)
        onDispose { onDialogVisibilityChange(false) }
    }
    CompositionLocalProvider(LocalBackdrop provides backdrop, LocalGlassOutlineAccent provides LinuxDeckCrimson) {
        Box(Modifier.fillMaxSize()) {
            if(rootBackdrop==null) ChatWallpaper(Modifier.fillMaxSize().hazeSource(backdrop))
            Column(
                Modifier.fillMaxSize().safeDrawingPadding()
                    .padding(horizontal = margins.horizontal)
                    .padding(top = margins.top+5.dp, bottom = margins.bottom),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(Modifier.fillMaxWidth().height(58.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                    my.aksara.nativeapp.feature.chat.WorkspaceHeaderIcon("menu","Aksara Today",{navigation?.today()})
                    Spacer(Modifier.width(40.dp))
                    my.aksara.nativeapp.feature.chat.AksaraWorkspaceSwitch(true,Modifier.weight(1f))
                    Spacer(Modifier.width(40.dp))
                    Spacer(Modifier.width(40.dp))
                }
                my.aksara.nativeapp.feature.chat.WorkspaceLiveActivity(true)
                // Independent, matching Liquid Glass capsules: identity on the left,
                // and a truly live PTY status on the right. No extra parent card.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AksaraGlassSurface(Modifier.weight(1f).height(76.dp),
                        radius = 19.dp, blur = 9.dp) {
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 13.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            Box(
                                Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
                                    .background(Brush.linearGradient(
                                        listOf(Color(0x669A1722), Color(0x345B1017))
                                    ))
                                    .border(1.dp, LinuxDeckCrimson.copy(alpha = .82f), RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                AksaraIcon("terminal", Modifier.size(24.dp))
                            }
                            Column(Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                AksaraText("AKSARA KALI LINUX", size = 14.5f, weight = 700,
                                    family = AksaraTypography.heading, tracking = .35f)
                                AksaraText(
                                    if (vm.installed) AksaraLinuxRuntime.distroLabel(context) + " · ARM64"
                                    else if (vm.bundled) "ARM64 · INITIAL SETUP"
                                    else "ANDROID · KALI UNAVAILABLE",
                                    size = 8.8f, color = AksaraColors.muted
                                )
                            }
                        }
                    }
                    AksaraGlassSurface(Modifier.width(116.dp).height(76.dp),
                        radius = 19.dp, blur = 9.dp) {
                        Column(
                            Modifier.fillMaxSize()
                                .padding(horizontal = 9.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                LinuxRuntimePulse(current != null && !current.ended)
                                AksaraText(
                                    if (current?.ended == true) {
                                         val code = current.exitCode
                                         if (code == null) "STOPPED" else when {
                                             code == 0 -> "EXIT 0"
                                             code < 0 -> "SIGNAL " + (-code)
                                             else -> "ERROR " + code
                                         }
                                     } else "LIVE PTY",
                                    size = 10f, weight = 700,
                                    color = if (current?.ended == true)
                                        LinuxDeckRose else LinuxDeckMint
                                )
                            }
                            AksaraText(
                                if (vm.installed) "PROOT · ROOTLESS" else "APP SANDBOX",
                                size = 8f, color = AksaraColors.muted
                            )
                        }
                    }
                }

                diagnosticProposal?.let{proposal->
                    AksaraGlassSurface(Modifier.fillMaxWidth(),radius=12.dp){
                        Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            AksaraText("Native diagnostic · "+proposal.command,size=11f,color=LinuxDeckCrimson)
                            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                AksaraButton("Salin arahan",{
                                    val command=my.aksara.nativeapp.feature.chat.NativeEcosystemBridge.take(proposal.id)
                                    if(command!=null)context.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Aksara diagnostic",command))
                                    else Toast.makeText(context,"Cadangan tamat tempoh.",Toast.LENGTH_SHORT).show()
                                },Modifier.weight(1f),height=32.dp)
                                AksaraButton("Batal",{my.aksara.nativeapp.feature.chat.NativeEcosystemBridge.clear()},Modifier.weight(1f),height=32.dp)
                            }
                            AksaraText("Tidak menjalankan arahan; tampal dan Enter sendiri pada shell yang sesuai.",size=9f,color=AksaraColors.muted)
                        }
                    }
                }
                // Three equal-width facts stay readable without horizontal status scrolling.
                Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        LinuxDeckStat("RUNTIME", if (vm.installed) "KALI" else "ANDROID",
                            LinuxDeckBlue, Modifier.weight(1f))
                        LinuxDeckStat("SESSIONS", "${vm.slots.count { !it.ended }}/${vm.slots.size} LIVE",
                            LinuxDeckCrimson, Modifier.weight(1f))
                        LinuxDeckStat("STORAGE", if (vm.installed) "/workspace" else "PRIVATE",
                            LinuxDeckCrimson, Modifier.weight(1f))
                }

                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 16.dp, blur = 8.dp) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        vm.slots.forEachIndexed { index, slot ->
                            val active = vm.selected == index
                            Row(
                                Modifier.clip(RoundedCornerShape(11.dp))
                                    .background(if (active) Color(0x669A1722) else Color(0x201B0A0D))
                                    .border(1.dp, LinuxDeckCrimson.copy(alpha = if (active) .95f else .60f),
                                        RoundedCornerShape(11.dp))
                                    .clickable { vm.selectSession(index) }
                                    .padding(start = 11.dp, end = 7.dp, top = 8.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape)
                                    .background(if (slot.ended) LinuxDeckRose
                                        else if (active) LinuxDeckMint else AksaraColors.muted))
                                AksaraText(slot.name, size = 11f,
                                    color = if (active) AksaraColors.text else AksaraColors.muted)
                                AksaraText("×",
                                    Modifier.testTag("linux-close-session-$index")
                                        .clickable { vm.closeSession(index) }
                                        .padding(horizontal = 3.dp),
                                    size = 15f, color = LinuxDeckCrimson)
                            }
                        }
                        if (vm.installed && vm.slots.size < 6 && !vm.installing) {
                            Box(Modifier.size(33.dp).clip(RoundedCornerShape(10.dp))
                                .border(1.dp, LinuxDeckCrimson.copy(alpha = .82f), RoundedCornerShape(10.dp))
                                .clickable { vm.addSession() }.testTag("linux-add-session"),
                                contentAlignment = Alignment.Center) {
                                AksaraText("+", size = 19f, weight = 600, color = LinuxDeckCrimson)
                            }
                        }
                    }
                }

                if (current?.ended == true) {
                    AksaraButton(if (vm.restarting) "Memulakan sesi..." else "Sesi terhenti · Mulakan semula",
                        { vm.restartSession() }, Modifier.fillMaxWidth().testTag("linux-restart-session"),
                        icon = "terminal", enabled = !vm.restarting)
                }
                // The PTY receives the remaining viewport height after IME reflow.
                // No expensive backdrop blur is applied to live terminal glyphs.
                Column(
                    Modifier.fillMaxWidth().weight(1f)
                        .clip(RoundedCornerShape(19.dp))
                        .border(1.dp, LinuxDeckCrimson.copy(alpha = .86f), RoundedCornerShape(19.dp))
                        .background(Color(0xFF000000))
                        .testTag("linux-terminal-pty")
                ) {
                    Row(
                        Modifier.fillMaxWidth()
                            .background(Brush.horizontalGradient(
                                listOf(Color(0x555A1015), Color(0x292A080D), Color(0x253D0A0A))))
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AksaraText("●", size = 7f, color = LinuxDeckMint)
                        AksaraText(when {
                            vm.installed -> "aksara · kali · /workspace"
                            vm.bundled -> "aksara · first-time setup"
                            else -> "aksara · android fallback · bundle missing"
                        },
                            Modifier.weight(1f), size = 10f, color = AksaraColors.muted)

                    }
                    val kaliMark = remember(context) {
                        runCatching { context.assets.open("linux/kali-dragon.png").use {
                            android.graphics.BitmapFactory.decodeStream(it)?.let(::trimKaliDragonPadding)
                        } }.getOrNull()
                    }
                    Box(Modifier.fillMaxSize()) {
                    AndroidView(
                        factory = { context ->
                            TerminalView(context, null).apply {
                                isFocusable = true
                                isFocusableInTouchMode = true
                                setBackgroundColor(android.graphics.Color.rgb(0, 0, 0))
                                // Termux TerminalView.setTypeface() dereferences mRenderer.
                                // setTextSize() MUST initialize the renderer first.
                                setTextSize(vm.fontSize)
                                setTypeface(runCatching {
                                    Typeface.createFromAsset(context.assets,
                                        "fonts/jetbrains_mono_nl_regular.ttf")
                                }.getOrDefault(Typeface.MONOSPACE))
                                vm.attach(this)
                            }
                        },
                        update = { terminal -> vm.attach(terminal) },
                        onRelease = { terminal -> vm.detach(terminal) },
                        modifier = Modifier.fillMaxSize()
                    )
                    kaliMark?.let { mark ->
                        val dragon = remember(mark) { mark.asImageBitmap() }
                        // Draw against the actual PTY viewport, independent of intrinsic image
                        // constraints, text history, scroll position and keyboard reflow.
                        Canvas(Modifier.matchParentSize().testTag("linux-dragon-watermark")) {
                            val scale = minOf(size.width * 0.58f / dragon.width,
                                size.height * 0.58f / dragon.height)
                            if (scale > 0f) {
                                val w = (dragon.width * scale).roundToInt().coerceAtLeast(1)
                                val h = (dragon.height * scale).roundToInt().coerceAtLeast(1)
                                drawImage(dragon,
                                    dstOffset = IntOffset(((size.width - w) / 2f).roundToInt(),
                                        ((size.height - h) / 2f).roundToInt()),
                                    dstSize = IntSize(w, h), alpha = 0.10f)
                            }
                        }
                    }
                    }
                }

                // Same glass radius and blur as both header capsules.
                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 19.dp, blur = 9.dp) {
                    Column(Modifier.fillMaxWidth().padding(9.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            LinuxDeckSwitch("KEYBOARD", deck == "keys", Modifier.weight(1f)) { deck = "keys" }
                            LinuxDeckSwitch("COMMANDS", deck == "commands", Modifier.weight(1f)) { deck = "commands" }
                            LinuxDeckSwitch("ADVANCED", deck == "system", Modifier.weight(1f)) { deck = "system" }
                            AksaraText("PASTE", Modifier.clickable { vm.paste() }
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                                size = 10f, weight = 650, color = LinuxDeckCrimson)
                        }
                        when (deck) {
                            // No horizontal slide: nine essential PTY keys fit one row.
                            // Paste stays in the deck header; ENTER ends this key strip.
                            "keys" -> Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                listOf("ESC", "CTRL", "ALT", "TAB", "←", "↓", "↑", "→", "ENTER")
                                    .forEach { key ->
                                        LinuxDeckKey(
                                            key,
                                            (key == "CTRL" && vm.ctrlDown) ||
                                                (key == "ALT" && vm.altDown),
                                            Modifier.weight(if (key == "ENTER") 1.4f else 1f)
                                        ) { vm.extraKey(key) }
                                    }
                            }
                            "commands" -> {
                                // Category picker and actions are only recomposed when this
                                // mode is visible. No shell reads, polling or automatic writes.
                                val categories = LinuxQuickCommands.categories(vm.installed)
                                val selectedCategory = categories.firstOrNull {
                                    it.name == commandCategory
                                } ?: categories.first()
                                // Categories and actions fill balanced, non-scrolling rows.
                                Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    categories.forEach { category ->
                                        LinuxDeckCommandCategory(
                                            category.label, category.icon,
                                            category == selectedCategory, Modifier.weight(1f)
                                        ) { commandCategory = category.name }
                                    }
                                }
                                val actions = LinuxQuickCommands.forRuntime(
                                    vm.installed, selectedCategory
                                )
                                Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    actions.forEach { action ->
                                        LinuxDeckCommandAction(
                                            action, Modifier.weight(1f)
                                        ) { vm.runQuickCommand(action.id) }
                                    }
                                }
                            }
                            else -> {
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    LinuxDeckStat("USERLAND", if (vm.installed) "KALI" else "NOT INSTALLED", LinuxDeckBlue)
                                    LinuxDeckStat("ISOLATION", "PROOT · NO ROOT", LinuxDeckCrimson)
                                    LinuxDeckStat("STORAGE", "APP PRIVATE", LinuxDeckCrimson)
                                }
                                AksaraText("SAF File Bridge → /workspace/imports · Storan Linux kekal dalam sandbox aplikasi.",
                                    size = 9.2f, color = AksaraColors.muted)
                                Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AksaraButton("FILES", {
                                        filesPicker.launch(arrayOf("*/*"))
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f,
                                        enabled = !vm.vaultBusy)
                                    AksaraButton("BACKUP", {
                                        backupPicker.launch("aksara-linux-workspace.zip")
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f,
                                        enabled = !vm.vaultBusy)
                                    AksaraButton("ZIP", {
                                        restorePicker.launch(arrayOf("application/zip",
                                            "application/octet-stream"))
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f,
                                        enabled = !vm.vaultBusy)
                                    AksaraButton("LOCALHOST", {
                                        runCatching {
                                            context.startActivity(Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("http://127.0.0.1:8000/")))
                                        }.onFailure {
                                            Toast.makeText(context,
                                                "Browser tidak dapat dibuka.",
                                                Toast.LENGTH_SHORT).show()
                                        }
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f)
                                }
                                AksaraText(
                                    "ADVANCED FOLDER: " + (vm.advancedFolder ?: "Belum dipilih") +
                                        " · PULL → /workspace/android-in · PUSH ← /workspace/android-out",
                                    size = 9f, color = AksaraColors.muted
                                )
                                Row(Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    AksaraButton("FOLDER", {
                                        advancedTreePicker.launch(null)
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f,
                                        enabled = !vm.vaultBusy)
                                    AksaraButton("PULL", {
                                        vm.advancedPull()
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f,
                                        enabled = !vm.vaultBusy && vm.advancedFolder != null)
                                    AksaraButton("PUSH", {
                                        vm.advancedPush()
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f,
                                        enabled = !vm.vaultBusy && vm.advancedFolder != null)
                                    AksaraButton("UNLINK", {
                                        vm.disconnectAdvancedFolder()
                                    }, Modifier.weight(1f), height = 31.dp, size = 9f,
                                        enabled = !vm.vaultBusy && vm.advancedFolder != null)
                                }
                                vm.vaultStatus?.let { status ->
                                    AksaraText(status, size = 9f, color = LinuxDeckCrimson)
                                }
                            }
                        }
                    }
                }
                vm.problem?.let { AksaraText(it, size = 11f, color = LinuxDeckRose) }
            }
        }
    }
}

/** Remove transparent and opaque-black asset margins against the black PTY. */
private fun trimKaliDragonPadding(bitmap: Bitmap): Bitmap {
    val width = bitmap.width
    val height = bitmap.height
    val row = IntArray(width)
    var left = width
    var right = -1
    var top = height
    var bottom = -1
    for (y in 0 until height) {
        bitmap.getPixels(row, 0, width, 0, y, width, 1)
        for (x in 0 until width) {
            val pixel = row[x]
            val alpha = pixel ushr 24
            val brightness = maxOf((pixel ushr 16) and 255, (pixel ushr 8) and 255, pixel and 255)
            if (alpha * brightness / 255 >= 8) {
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
            }
        }
    }
    if (right < left || bottom < top) return bitmap
    if (left == 0 && top == 0 && right == width - 1 && bottom == height - 1) return bitmap
    return Bitmap.createBitmap(bitmap, left, top, right - left + 1, bottom - top + 1)
}

private val LinuxDeckCrimson = Color(0xFFEF4444)
private val LinuxDeckMint = Color(0xFF8CE2CC)
private val LinuxDeckBlue = Color(0xFFFF8888)
private val LinuxDeckRose = Color(0xFFFFA9A9)

@Composable private fun LinuxRuntimePulse(running: Boolean) {
    val alpha by rememberInfiniteTransition(label = "linux-pty-live").animateFloat(
        initialValue = .42f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1300), RepeatMode.Reverse),
        label = "live-alpha"
    )
    Box(Modifier.size(8.dp).clip(CircleShape)
        .background((if (running) LinuxDeckMint else LinuxDeckRose)
            .copy(alpha = if (running) alpha else 1f)))
}

@Composable private fun LinuxDeckStat(
    name: String, value: String, accent: Color, modifier: Modifier = Modifier
) {
    Column(modifier.clip(RoundedCornerShape(10.dp))
        .background(Color(0x3C301015))
        .border(1.dp, LinuxDeckCrimson.copy(alpha = .65f), RoundedCornerShape(10.dp))
        .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        AksaraText(name, size = 9.4f, line = 12f, weight = 600, color = AksaraColors.muted)
        AksaraText(value, size = 12f, line = 16f, weight = 700,
            family = AksaraTypography.heading, color = accent)
    }
}

@Composable private fun LinuxDeckCommandCategory(
    label: String, icon: String, active: Boolean, modifier: Modifier, onClick: () -> Unit
) {
    Row(modifier.heightIn(min = 38.dp).clip(RoundedCornerShape(10.dp))
        .background(if (active) Color(0x63952229) else Color(0x252B1014))
        .border(1.dp, LinuxDeckCrimson.copy(alpha = if (active) .95f else .60f),
            RoundedCornerShape(10.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 5.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        AksaraIcon(icon, Modifier.size(14.dp),
            if (active) LinuxDeckCrimson else AksaraColors.muted)
        AksaraText(label, size = 9.5f, weight = if (active) 700 else 500,
            color = if (active) LinuxDeckCrimson else AksaraColors.text)
    }
}

@Composable private fun LinuxDeckCommandAction(
    action: LinuxQuickCommands.Action, modifier: Modifier, onClick: () -> Unit
) {
    Row(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
        .background(Color(0x383D1218))
        .border(1.dp, LinuxDeckCrimson.copy(alpha = .65f), RoundedCornerShape(10.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 6.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        AksaraIcon(action.icon, Modifier.size(15.dp), LinuxDeckCrimson)
        AksaraText(action.label, size = 10f, weight = 600)
    }
}

@Composable private fun LinuxDeckSwitch(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(9.dp))
        .background(if (active) Color(0x668F1B25) else Color(0x1E300D12))
        .border(1.dp, LinuxDeckCrimson.copy(alpha = if (active) .95f else .60f),
            RoundedCornerShape(9.dp))
        .clickable(onClick = onClick).padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
        AksaraText(label, size = 9f, weight = if (active) 700 else 500,
            color = if (active) LinuxDeckCrimson else AksaraColors.muted)
    }
}

@Composable private fun LinuxDeckKey(
    label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit
) {
    Box(modifier.heightIn(min = 39.dp)
        .clip(RoundedCornerShape(9.dp))
        .background(if (active) Color(0x779A1A21) else Color(0x33360D12))
        .border(1.dp, LinuxDeckCrimson.copy(alpha = if (active) .95f else .60f),
            RoundedCornerShape(9.dp))
        .clickable(onClick = onClick)
        .padding(horizontal = 1.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center) {
        AksaraText(label, size = if (label == "ENTER") 9f else 9.4f, weight = 600,
            color = if (active) LinuxDeckCrimson else AksaraColors.text)
    }
}
