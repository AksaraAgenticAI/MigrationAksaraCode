package my.aksara.nativeapp.feature.chat

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*

/**
 * PR #314. A single universal search, recent conversations, and a dedicated
 * management view share the existing Liquid Glass dialog and safe IME insets.
 * Memory is status-only here: its OFF-by-default privacy policy lives in Settings.
 */
@Composable
internal fun AksaraSearchHub(
    state: ChatState,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onRestore: () -> Unit,
    onRestoreSession: (String) -> Unit,
    onClear: () -> Unit,
    onJumpToMessage: (String) -> Unit,
    onExportSessions: () -> Unit,
    onExportSession: (String?) -> Unit,
    onImportSessions: () -> Unit,
    onDeleteSession: suspend (String) -> Boolean,
    onNewMessage:()->Unit=onClear,
    onAction:(String)->Unit={}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var management by rememberSaveable { mutableStateOf(false) }
    var selectedSessionId by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingSession by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val sessions = remember(state.archive, state.sessionStarts, state.messages) {
        val stored = groupSessions(state.archive, state.sessionStarts)
        val current = state.messages
        if (current.isNotEmpty() && stored.none { saved ->
                saved.messages.any { it.id == current.first().id }
            }) stored + ArchivedConversation(current.first().id, current)
        else stored
    }.asReversed()
    val terms = query.trim()
    val commands=remember {
        buildList {
            if(my.aksara.nativeapp.BuildConfig.CORTEX_PREVIEW) {
                add(Triple("Launch Ubuntu","terminal","launch-ubuntu"))
                add(Triple("Launch OpenCode","code","launch-opencode"))
                add(Triple("Launch Hermes","brain","launch-hermes"))
            } else add(Triple("Launch Linux","terminal","linux-page"))
            add(Triple("Studio Antara","image","studio"))
            add(Triple("Novel & Perpustakaan","book","literary-notice"))
            add(Triple("Settings","settings","settings"))
            add(Triple("Account","user","settings:account"))
            add(Triple("Customize Aksara","palette","settings:customize"))
            add(Triple("Chat & Attachments","chat","settings:Chat & Lampiran"))
            add(Triple("Voice & Audio","voice","settings:Voice & Audio"))
            add(Triple("Memory & Privacy","shield","settings:Memori & Privasi"))
            add(Triple("Aksara Skills","grid","settings:Aksara Skill"))
            add(Triple("Aksara Memory","book","settings:Aksara Memory"))
            add(Triple("About Aksara","info","settings:Tentang Aksara"))
            add(Triple("Aksara Engineering","microchip","settings:engineering"))
            add(Triple("Shared Workspace","file-text","explorer"))
            add(Triple("System Monitor","activity","monitor"))
        }
    }
    val matchingCommands=commands.filter { terms.isBlank() || it.first.contains(terms,ignoreCase=true) }
    val profileName=LocalAksaraAccount.current?.name?:"Guest"
    val poems by produceState<List<PoemSearchHit>>(emptyList(),context,terms) {
        value=emptyList()
        if(terms.isNotBlank()) value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            searchPackagedPoems(context,terms)
        }
    }
    val matches = remember(sessions, terms) { findUnifiedHistory(sessions, terms) }
    val selected = sessions.firstOrNull { it.startId == selectedSessionId }
    val canManage = state.loaded && !state.busy && !deleting

    fun back(){when {confirmDelete->confirmDelete=false;choosingSession->choosingSession=false;management->management=false;else->onClose()}}
    val backProgress=fluidityBackProgress(enabled=true,animated=aksaraMotionAllowed(),onBack={back()})
    CompositionLocalProvider(LocalFluidityBackProgress provides backProgress) {
    AksaraGlassModal(onClose = {back()}, preferredHeight = 720.dp) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            AksaraDialogHeader(
                if(management)uiLabel("Manage Sessions & Memory","Urus Sesi & Memori") else uiLabel("Search","Carian"),
                onBack={back()}
            )
            Spacer(Modifier.height(13.dp))

            if (!management) {
                AksaraGlassSurface(Modifier.fillMaxWidth().height(52.dp), radius = 14.dp) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AksaraIcon("search", Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it.take(160) },
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription = "Cari mesej, tajuk atau sesi"
                            },
                            singleLine = true,
                            textStyle = AksaraTypography.style(12f, 19f),
                            cursorBrush = SolidColor(AksaraColors.gold),
                            decorationBox = { inner ->
                                Box {
                                    inner()
                                }
                            }
                        )
                        if (query.isNotEmpty()) AksaraButton(
                            "", { query = "" }, Modifier.width(30.dp).semantics {
                                contentDescription = "Kosongkan carian"
                            }, icon="close",height = 30.dp, size = 15f
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                AksaraFixedLazyPages(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if(terms.isBlank()) item {
                        AksaraButton(uiLabel("New Chat","Chat Baharu"),onNewMessage,Modifier.fillMaxWidth(),icon="new-message",height=45.dp,size=11.5f,enabled=canManage)
                    }
                    items(matchingCommands,key={"action-"+it.third}) { (title,icon,route) ->
                        AksaraSettingsCluster {
                            AksaraSettingsRow(title,icon,{onAction(route)})
                        }
                    }
                    if(poems.isNotEmpty()) {
                        item { AksaraText(uiLabel("Poems","Puisi"),size=12.5f,weight=650) }
                        items(poems,key={"poem-"+it.id}) { hit ->
                            AksaraSettingsCluster {
                                AksaraSettingsRow(hit.title,"book",{onAction("literary-notice:"+hit.id)})
                            }
                        }
                    }
                    if (terms.isNotBlank()) {
                        item {
                            AksaraText(
                                uiLabel("Matching sessions (","Sesi sepadan (") + matches.sessions.size + ")",
                                size = 12.5f, weight = 650, color = AksaraColors.gold
                            )
                        }
                    }
                    items(
                        if (terms.isBlank()) sessions.take(70) else matches.sessions,
                        key = { "session-" + it.startId }
                    ) { session ->
                        AksaraGlassSurface(
                            Modifier.fillMaxWidth().aksaraBouncyClick(enabled = canManage) {
                                onRestoreSession(session.startId)
                                onClose()
                            },
                            radius = 14.dp
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 7.dp, top = 9.dp, bottom = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AksaraIcon("chat", Modifier.size(18.dp))
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    AksaraText(
                                        session.title, size = 12f, weight = 650,
                                        line = 16f
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    AksaraText(
                                        session.messages.size.toString() + " mesej · " +
                                            session.messages.lastOrNull()?.text.orEmpty()
                                                .replace("\n", " ").take(65),
                                        size = 10f, line = 14f,
                                        color = AksaraColors.muted
                                    )
                                }
                                AksaraButton(
                                    "⋯", {
                                        selectedSessionId = session.startId
                                        choosingSession = false
                                        confirmDelete = false
                                        management = true
                                    },
                                    Modifier.width(40.dp).semantics {
                                        contentDescription = "Urus sesi " + session.title
                                    }, height = 40.dp, size = 20f, enabled = canManage
                                )
                            }
                        }
                    }
                    if (sessions.isNotEmpty() && terms.isNotBlank() && matches.sessions.isEmpty()) item {
                        AksaraText(
                            uiLabel("No matching titles or sessions.","Tiada tajuk atau sesi yang sepadan."),
                            size = 11f, color = AksaraColors.muted
                        )
                    }
                    if (terms.isNotBlank()) {
                        item {
                            Spacer(Modifier.height(6.dp))
                            AksaraText(
                                uiLabel("Matching messages (","Mesej sepadan (") + matches.messages.size + ")",
                                size = 12.5f, weight = 650, color = AksaraColors.gold
                            )
                        }
                        items(matches.messages, key = { "message-" + it.second.id }) { (session, message) ->
                            AksaraGlassSurface(
                                Modifier.fillMaxWidth().aksaraBouncyClick(enabled = canManage) {
                                    if (state.messages.none { it.id == message.id }) {
                                        onRestoreSession(session.startId)
                                    }
                                    onJumpToMessage(message.id)
                                    onClose()
                                }, radius = 14.dp
                            ) {
                                Column(Modifier.fillMaxWidth().padding(11.dp)) {
                                    AksaraText(session.title, size = 10f, color = AksaraColors.gold)
                                    Spacer(Modifier.height(4.dp))
                                    AksaraText(
                                        (if (message.role == "user") profileName+": " else "Aksara: ") +
                                            matchingExcerpt(message.text, terms),
                                        size = 11.5f, line = 17f
                                    )
                                }
                            }
                        }
                        if (matches.messages.isEmpty()) item {
                            AksaraText(
                                uiLabel("No matching messages.","Tiada kandungan mesej yang sepadan."),
                                size = 11f, color = AksaraColors.muted
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Spacer(Modifier.height(6.dp))
                AksaraButton(
                    uiLabel("Manage Sessions & Memory","Urus Sesi & Memori"), {
                        management = true
                        choosingSession = false
                        confirmDelete = false
                    }, Modifier.fillMaxWidth(), icon = "settings", height = 45.dp, size = 11.5f
                )
            } else {
                AksaraModalPages(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 14.dp) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AksaraIcon("brain", Modifier.size(21.dp))
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                AksaraText(uiLabel("Aksara Memory","Memori Aksara"), size = 12f, weight = 650)
                                AksaraText(
                                    if (state.memoryEnabled) "Diaktifkan" else "Dimatikan",
                                    size = 10.5f, color = AksaraColors.muted
                                )
                            }
                            AksaraButton("", onSettings, Modifier.width(39.dp).semantics {
                                contentDescription = "Buka tetapan Memori dan Privasi"
                            }, icon="settings",height = 39.dp, size = 20f)
                        }
                    }
                    AksaraText(
                        uiLabel("Search & History does not change memory settings.","Tetapan memori tidak diubah oleh Carian & Sejarah."),
                        size = 10f, color = AksaraColors.muted
                    )
                    Spacer(Modifier.height(3.dp))
                    AksaraText(uiLabel("Selected session","Sesi dipilih"), size = 12f, weight = 650, color = AksaraColors.gold)
                    AksaraGlassSurface(
                        Modifier.fillMaxWidth().aksaraBouncyClick {
                            choosingSession = !choosingSession
                            confirmDelete = false
                        }, radius = 14.dp
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AksaraIcon("chat", Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                AksaraText(
                                    selected?.title ?: "Pilih sesi untuk diurus",
                                    size = 12f, weight = 600
                                )
                                AksaraText(
                                    selected?.let { it.messages.size.toString() + " mesej" }
                                        ?: sessions.size.toString() + " sesi tersedia",
                                    size = 10f, color = AksaraColors.muted
                                )
                            }
                            AksaraText(if (choosingSession) "⌃" else "⌄", size = 18f)
                        }
                    }
                    if (choosingSession) {
                        if (sessions.isEmpty()) AksaraText(
                            uiLabel("No session to select.","Tiada sesi untuk dipilih."), size = 11f,
                            color = AksaraColors.muted
                        )
                        else AksaraFixedLazyPages(
                            Modifier.fillMaxWidth().height(230.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(sessions, key = { "manage-" + it.startId }) { session ->
                                AksaraGlassSurface(
                                    Modifier.fillMaxWidth().aksaraBouncyClick {
                                        selectedSessionId = session.startId
                                        choosingSession = false
                                        confirmDelete = false
                                    }, radius = 12.dp,
                                    border = if (selectedSessionId == session.startId)
                                        AksaraColors.gold else AksaraColors.border
                                ) {
                                    AksaraText(
                                        session.title,
                                        Modifier.fillMaxWidth().padding(10.dp),
                                        size = 11f
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    AksaraButton(
                        uiLabel("Open selected session","Buka sesi dipilih"), {
                            selected?.let {
                                onRestoreSession(it.startId)
                                onClose()
                            }
                        }, Modifier.fillMaxWidth(),
                        icon = "chat", height = 43.dp, size = 11f,
                        enabled = canManage && selected != null
                    )
                    AksaraButton(
                        "Import JSON", onImportSessions,
                        Modifier.fillMaxWidth(), icon = "file-text",
                        height = 43.dp, size = 11f, enabled = canManage
                    )
                    AksaraButton(
                        uiLabel("Export JSON · all sessions","Eksport JSON · semua sesi"), onExportSessions,
                        Modifier.fillMaxWidth(), icon = "file-text",
                        height = 43.dp, size = 11f,
                        enabled = canManage && sessions.isNotEmpty()
                    )
                    AksaraButton(
                        uiLabel("Export JSON · selected session","Eksport JSON · sesi dipilih"), {
                            selected?.let { onExportSession(it.startId) }
                        }, Modifier.fillMaxWidth(), icon = "file-text",
                        height = 43.dp, size = 11f,
                        enabled = canManage && selected != null
                    )
                    AksaraButton(
                        uiLabel("Share selected session","Kongsi sesi dipilih"), {
                            val selectedMessages = selected?.messages.orEmpty()
                            val body = selectedMessages.joinToString("\n\n") { message ->
                                (if (message.role == "user") "Kau" else "Aksara") + ": " + message.text
                            }
                            val intent = Intent(Intent.ACTION_SEND)
                                .setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, body)
                            context.startActivity(Intent.createChooser(intent, "Kongsi perbualan Aksara"))
                        }, Modifier.fillMaxWidth(), icon = "chat",
                        height = 43.dp, size = 11f,
                        enabled = canManage && selected != null
                    )
                    if (confirmDelete && selected != null) {
                        AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 14.dp) {
                            Column(Modifier.fillMaxWidth().padding(11.dp)) {
                                AksaraText(
                                    uiLabel("Permanently delete this session from local storage? This cannot be undone.","Padam sesi ini secara kekal dari storan tempatan? Tindakan ini tidak boleh dibatalkan."),
                                    size = 11f, line = 17f
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AksaraButton(
                                        uiLabel("Cancel","Batal"), { confirmDelete = false },
                                        Modifier.weight(1f), height = 39.dp, size = 11f
                                    )
                                    AksaraButton(
                                        uiLabel("Yes, delete","Ya, padam"), {
                                            val target = selectedSessionId ?: return@AksaraButton
                                            deleting = true
                                            scope.launch {
                                                val success = try {
                                                    onDeleteSession(target)
                                                } catch (_: Exception) { false }
                                                deleting = false
                                                if (success) {
                                                    selectedSessionId = null
                                                    confirmDelete = false
                                                    Toast.makeText(context, "Sesi berjaya dipadam.", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    Toast.makeText(context, "Padam gagal. Arkib asal dikekalkan.", Toast.LENGTH_LONG).show()
                                                }
                                            }
                                        }, Modifier.weight(1f), height = 39.dp, size = 11f,
                                        enabled = canManage
                                    )
                                }
                            }
                        }
                    } else AksaraButton(
                        uiLabel("Delete selected session","Padam sesi dipilih"), { confirmDelete = true },
                        Modifier.fillMaxWidth(), height = 43.dp, size = 11f,
                        enabled = canManage && selected != null
                    )
                    AksaraText(
                        uiLabel("Exports and shared files use plain text. JSON does not include memory notes or API secrets.","Eksport dan perkongsian menggunakan teks biasa. Fail JSON tidak mengandungi nota memori atau rahsia API."),
                        size = 10f, line = 15f, color = AksaraColors.muted
                    )
                    Spacer(Modifier.height(4.dp))
                    AksaraButton(
                        uiLabel("Open all messages","Buka semua mesej"), { onRestore(); onClose() },
                        Modifier.fillMaxWidth(), height = 43.dp, size = 11f,
                        enabled = canManage && sessions.isNotEmpty()
                    )
                }
            }
        }
    }
    }
}

private fun matchingExcerpt(source: String, term: String): String {
    val clean = source.replace(Regex("\\s+"), " ").trim()
    if (term.isEmpty()) return clean.take(180)
    val at = clean.indexOf(term, ignoreCase = true).coerceAtLeast(0)
    val from = (at - 65).coerceAtLeast(0)
    val to = (at + term.length + 95).coerceAtMost(clean.length)
    return (if (from > 0) "…" else "") + clean.substring(from, to) +
        (if (to < clean.length) "…" else "")
}
