package my.aksara.nativeapp.feature.chat

import my.aksara.nativeapp.core.runCatchingCancellable
import androidx.compose.foundation.layout.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpIntegrationService
import my.aksara.nativeapp.core.mcp.McpOAuth
import my.aksara.nativeapp.core.mcp.GoogleConnectorAuthorization
import my.aksara.nativeapp.core.mcp.StreamableMcpClient

/** Hub and Attachments share this surface and the existing encrypted MCP registry. */
@Composable
internal fun AksaraConnectorsDialog(onClose: () -> Unit,onSkill:()->Unit,onMcp:()->Unit) {
    val context = LocalContext.current
    val service = remember(context) { McpIntegrationService.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var rows by remember { mutableStateOf(emptyList<McpIntegrationService.ServerSummary>()) }
    var workspaceAccount by remember { mutableStateOf<String?>(null) }
    var entryId by rememberSaveable { mutableStateOf<String?>(null) }
    var workspaceOpen by rememberSaveable { mutableStateOf(false) }
    val entry=entryId?.let(McpConnectorCatalog::find)
    var tools by remember { mutableStateOf(emptyList<StreamableMcpClient.Tool>()) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var operation by remember { mutableStateOf<Job?>(null) }
    var githubFlow by remember { mutableStateOf<McpOAuth.GitHubDeviceGrant?>(null) }
    // Only an opaque transaction ticket enters saved-instance state; account metadata stays encrypted.
    var googleFlow by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(entry?.id) {
        if(entry?.id=="connector-github"&&githubFlow==null)
            githubFlow=try{McpOAuth.resumeGitHubDevice(context)}catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    LaunchedEffect(refresh) {
        rows = withContext(Dispatchers.IO) { runCatching { service.registrations() }.getOrDefault(emptyList()) }
        workspaceAccount=withContext(Dispatchers.IO){runCatching{service.googleAccount()?.email}.getOrNull()}
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); NativeRuntimeBus.publish("connector.configuration","idle") }
    }
    LaunchedEffect(busy,googleFlow,githubFlow) {
        NativeRuntimeBus.publish("connector.configuration",when {
            googleFlow!=null||githubFlow!=null -> "authorizing"
            busy -> "running"
            else -> "idle"
        })
    }
    fun back() {
        if (busy) { operation?.cancel(); return }
        githubFlow?.let{flow->scope.launch(start=CoroutineStart.UNDISPATCHED){
            withContext(NonCancellable){runCatchingCancellable{McpOAuth.cancelGitHubDevice(context,flow)}}
        }}
        googleFlow?.let{ticket->scope.launch(start=CoroutineStart.UNDISPATCHED){
            withContext(NonCancellable){runCatchingCancellable{GoogleConnectorAuthorization.cancelResolution(context,ticket)}}
        }}
        githubFlow = null; googleFlow = null
        when {
            entry != null -> { entryId = null; tools = emptyList(); chosen = emptySet() }
            workspaceOpen -> workspaceOpen = false
            else -> onClose()
        }
    }
    fun runOperation(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        operation = scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_CONNECTION_FAILED) }
            finally { busy = false; operation = null; refresh++ }
        }
    }
    val googleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val ticket=googleFlow
        googleFlow=null
        if(ticket!=null){
            runOperation{
                val data=result.data.takeIf{result.resultCode==android.app.Activity.RESULT_OK}
                GoogleConnectorAuthorization.completeResolution(context,ticket,data)
                if(data!=null)NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_AUTH_REQUIRED)
            }
        }
    }
    fun authorizeGoogle(id: String, write: Boolean) {
        runOperation {
            val consent = GoogleConnectorAuthorization.consent(context, id, write)
            val result = GoogleConnectorAuthorization.request(context, consent)
            if (result.hasResolution()) {
                val pending=requireNotNull(result.pendingIntent)
                val ticket=GoogleConnectorAuthorization.stageResolution(context,consent)
                googleFlow=ticket
                try{googleLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())}
                catch(e:Exception){googleFlow=null;GoogleConnectorAuthorization.cancelResolution(context,ticket);throw e}
            } else {
                GoogleConnectorAuthorization.persist(context, consent, result)
                NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_AUTH_REQUIRED)
            }
        }
    }
    androidx.activity.compose.BackHandler(enabled = entry != null || workspaceOpen || busy) { back() }
    val detail = workspaceOpen || entry != null
    AksaraGlassModal(onClose = { back() }, preferredHeight = if(detail) 520.dp else androidx.compose.ui.unit.Dp.Unspecified) {
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader(entry?.name ?: if (workspaceOpen) "Google Workspace" else uiLabel("Connectors","Penyambung"), onBack = { back() })
            Column(Modifier.fillMaxWidth().then(if(detail) Modifier.weight(1f, fill = false) else Modifier).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val selected = entry
                if (selected == null) {
                    if (workspaceOpen) {
                        workspaceAccount?.let { AksaraText(it,size=12f,weight=550) }
                        if(rows.any{row->McpConnectorCatalog.googleEntries.any{it.id==row.id}}){
                            AksaraButton(uiLabel("Disconnect Workspace","Putuskan Workspace"),{
                                runOperation { withContext(Dispatchers.IO){service.disconnectGoogleWorkspace()};tools=emptyList();chosen=emptySet() }
                            },Modifier.fillMaxWidth(),height=34.dp,enabled=!busy)
                        }
                        McpConnectorCatalog.offeredGoogleEntries.forEach { item ->
                            AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 14.dp, role = LiquidGlassRole.Row, border = Color.Transparent) {
                                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    AksaraIcon(item.id, Modifier.size(ProviderListIconSize),navigationInk=true)
                                    Column(Modifier.weight(1f)) {
                                        AksaraText(item.name, size = 13f, weight = 550)
                                        if (rows.any { it.id == item.id }) AksaraText(uiLabel("Authorized","Dibenarkan"), size = 10f, color = AksaraUnifiedGlass.secondary)
                                    }
                                    AksaraButton(uiLabel("Manage","Urus"), { entryId = item.id; tools = emptyList(); chosen = emptySet() }, height = 34.dp, size = 10f, enabled = !busy)
                                }
                            }
                        }
                    } else {
                    McpConnectorCatalog.standaloneEntries.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { item ->
                                AksaraButton(item.name, { entryId = item.id; tools = emptyList(); chosen = emptySet() },
                                        Modifier.weight(1f), icon = item.id, iconSize = ProviderListIconSize, height = 50.dp, size = 12f, enabled = !busy, navigationInk = true)
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        AksaraButton(uiLabel("Skill","Kemahiran"),onSkill,Modifier.weight(1f),icon="skills",iconSize=ProviderListIconSize,height=50.dp,size=12f,enabled=!busy,navigationInk=true)
                        AksaraButton("MCP",onMcp,Modifier.weight(1f),icon="mcp-plugins",iconSize=ProviderListIconSize,height=50.dp,size=12f,enabled=!busy,navigationInk=true)
                    }
                    AksaraButton("Google Workspace", { workspaceOpen = true; tools = emptyList(); chosen = emptySet() },
                            Modifier.fillMaxWidth(), icon = "connector-workspace", iconSize = ProviderListIconSize, height = 50.dp, size = 12f, enabled = !busy, navigationInk = true)
                    }
                } else {
                    val registration = rows.firstOrNull { it.id == selected.id }
                    if (selected.authorization == McpConnectorCatalog.Authorization.REGISTERED_GITHUB_APP) {
                        if (my.aksara.nativeapp.BuildConfig.GITHUB_MCP_CLIENT_ID.isBlank()) {
                            AksaraText(uiLabel("Official GitHub App configuration required","Konfigurasi GitHub App rasmi diperlukan"), size = 12f)
                            AksaraText(uiLabel("Register an Aksara-owned GitHub App, enable Device Flow and configure its public Client ID for the release build. Do not enter a password or private key.",
                                "Daftar GitHub App milik Aksara, aktifkan Device Flow dan konfigurasi Client ID awam untuk binaan release. Jangan masukkan kata laluan atau kunci peribadi."), size = 11f)
                            AksaraButton(uiLabel("GitHub App settings","Tetapan GitHub App"), {
                                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://github.com/settings/apps"))) }
                            }, Modifier.fillMaxWidth(), enabled = !busy)
                        } else {
                            val flow = githubFlow
                            if (flow == null) {
                                AksaraButton(uiLabel(if (registration == null) "Authorize GitHub" else "Reauthorize GitHub", "Benarkan GitHub"), {
                                    runOperation { githubFlow = McpOAuth.beginGitHubDevice(context) }
                                }, Modifier.fillMaxWidth(), enabled = !busy)
                            } else {
                                AksaraText(flow.userCode, size = 18f, weight = 650)
                                AksaraButton(uiLabel("Open GitHub & authorize","Buka GitHub & benarkan"), {
                                    runOperation {
                                        try {
                                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                                android.net.Uri.parse("https://github.com/login/device")))
                                            McpOAuth.finishGitHubDevice(context, flow)
                                            tools = emptyList(); chosen = emptySet()
                                            NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_AUTH_REQUIRED)
                                            githubFlow=null
                                        } catch(e:CancellationException){throw e}
                                        catch(e:Exception){
                                            githubFlow=McpOAuth.resumeGitHubDevice(context)
                                            throw e
                                        }
                                    }
                                }, Modifier.fillMaxWidth(), enabled = !busy)
                                AksaraButton(uiLabel("Cancel","Batal"), {
                                    operation?.cancel()
                                    githubFlow=null
                                    scope.launch(start=CoroutineStart.UNDISPATCHED){
                                        withContext(NonCancellable){runCatchingCancellable{McpOAuth.cancelGitHubDevice(context,flow)}}
                                    }
                                }, Modifier.fillMaxWidth())
                            }
                        }
                    } else if (selected.authorization == McpConnectorCatalog.Authorization.GOOGLE_WORKSPACE_CLIENT) {
                        if (my.aksara.nativeapp.BuildConfig.GOOGLE_MCP_ANDROID_CLIENT_ID.isBlank()) {
                            AksaraText(uiLabel("Official Google OAuth configuration required","Konfigurasi OAuth Google rasmi diperlukan"), size = 12f)
                        } else {
                            AksaraText(uiLabel("Includes Google account identity to keep all services on the same account.","Termasuk identiti akaun Google untuk memastikan semua servis menggunakan akaun yang sama."),size=10f,color=AksaraUnifiedGlass.secondary)
                            AksaraButton(uiLabel("Authorize read access","Benarkan akses baca"), { authorizeGoogle(selected.id, false) },
                                Modifier.fillMaxWidth(), enabled = !busy && googleFlow == null)
                            if (GoogleConnectorAuthorization.supportsWrite(selected.id)) {
                                AksaraButton(uiLabel("Authorize read & write","Benarkan baca & tulis"), { authorizeGoogle(selected.id, true) },
                                    Modifier.fillMaxWidth(), enabled = !busy && googleFlow == null)
                            }
                        }
                    } else if (selected.authorization == McpConnectorCatalog.Authorization.DISCOVERED_PUBLIC_CLIENT) {
                            AksaraButton(if(registration==null)uiLabel("Authorize","Benarkan") else uiLabel("Reauthorize","Benarkan semula"), {
                                runOperation {
                                    McpOAuth.beginConnector(context, selected.id)
                                    NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_AUTH_REQUIRED)
                                }
                            }, Modifier.fillMaxWidth(), enabled = !busy)
                    }
                    if (registration != null) {
                        val connected = service.isConnected(selected.id) && registration.allowedTools.isNotEmpty()
                        val inventory=service.discoveryReport(selected.id)
                        val status=when{
                            connected->"Connected"
                            registration.allowedTools.isEmpty()->"Authorized · review tools"
                            else->"Authorized · disconnected"
                        }
                        val statusMs=when{
                            connected->"Disambungkan"
                            registration.allowedTools.isEmpty()->"Dibenarkan · semak alat"
                            else->"Dibenarkan · terputus"
                        }
                        AksaraText(uiLabel(status,statusMs), size = 12f)
                        inventory?.let{report->
                            AksaraText(uiLabel("${report.advertised} advertised · ${report.compatible} compatible · ${report.unsupported} incompatible",
                                "${report.advertised} ditawarkan · ${report.compatible} serasi · ${report.unsupported} tidak serasi"),size=11f)
                            if(report.changed>0)AksaraText(uiLabel("${report.changed} changed tools need review","${report.changed} alat berubah perlu disemak"),size=11f)
                        }
                        AksaraButton(uiLabel("Discover tools","Temui alat"), {
                            runOperation {
                                val found = service.discoverConnectorTools(selected.id)
                                tools = found
                                chosen = registration.allowedTools.intersect(found.map { it.name }.toSet())
                            }
                        }, Modifier.fillMaxWidth(), enabled = !busy)
                        if (tools.isNotEmpty()) {
                            AksaraText(uiLabel("${chosen.size} of ${tools.size} tools selected","${chosen.size} daripada ${tools.size} alat dipilih"),size=12f)
                            AksaraButton(uiLabel("Allow all","Benarkan semua"),{
                                chosen=tools.map{it.name}.toSet()
                            },Modifier.fillMaxWidth(),enabled=!busy&&chosen.size<tools.size)
                            AksaraText(uiLabel("Review the tools below, then approve your selection to connect.","Semak alat di bawah, kemudian luluskan pilihan untuk menyambung."),size=11f,color=AksaraUnifiedGlass.secondary)
                            AksaraButton(uiLabel("Approve & connect","Luluskan & sambung"), {
                                val approved = chosen.toSet()
                                runOperation {
                                    withContext(Dispatchers.IO) { service.approveConnectorTools(selected.id, approved) }
                                    service.connectServer(selected.id)
                                    tools = emptyList(); chosen = emptySet()
                                    NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_CONNECTED)
                                }
                            }, Modifier.fillMaxWidth(), enabled = !busy && chosen.isNotEmpty())
                            tools.forEach { tool ->
                                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 10.dp, border = Color.Transparent) {
                                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            AksaraText(tool.name, size = 12f, weight = 600)
                                            if (tool.description.isNotBlank()) AksaraText(tool.description, size = 10f)
                                        }
                                        AksaraButton(if (tool.name in chosen) uiLabel("Allowed","Dibenarkan") else uiLabel("Allow","Benarkan"),
                                            { chosen = if (tool.name in chosen) chosen - tool.name else chosen + tool.name },
                                            Modifier.widthIn(min = 76.dp), height = 34.dp, enabled = !busy)
                                    }
                                }
                            }
                        }
                        if (registration.allowedTools.isNotEmpty() && !connected) {
                            AksaraButton(uiLabel("Reconnect","Sambung semula"), {
                                runOperation { service.connectServer(selected.id); NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_CONNECTED) }
                            }, Modifier.fillMaxWidth(), enabled = !busy)
                        }
                        AksaraButton(uiLabel("Disconnect","Putuskan sambungan"), {
                            runOperation {
                                withContext(Dispatchers.IO) { service.removeServer(selected.id) }
                                tools = emptyList(); chosen = emptySet()
                            }
                        }, Modifier.fillMaxWidth(), enabled = !busy)
                    }
                }
            }
        }
    }
}
