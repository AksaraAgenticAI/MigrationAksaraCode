package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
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
import kotlinx.coroutines.withContext
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpIntegrationService
import my.aksara.nativeapp.core.mcp.McpOAuth
import my.aksara.nativeapp.core.mcp.StreamableMcpClient

/** Hub and Attachments share this surface and the existing encrypted MCP registry. */
@Composable
internal fun AksaraConnectorsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val service = remember(context) { McpIntegrationService.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var rows by remember { mutableStateOf(emptyList<McpIntegrationService.ServerSummary>()) }
    var entry by remember { mutableStateOf<McpConnectorCatalog.Entry?>(null) }
    var tools by remember { mutableStateOf(emptyList<StreamableMcpClient.Tool>()) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        rows = withContext(Dispatchers.IO) { runCatching { service.registrations() }.getOrDefault(emptyList()) }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); NativeRuntimeBus.publish("mcp.configuration","idle") }
    }
    LaunchedEffect(busy) { NativeRuntimeBus.publish("mcp.configuration", if (busy) "running" else "idle") }
    fun back() { if (busy) return; if (entry == null) onClose() else { entry = null; tools = emptyList(); chosen = emptySet() } }
    fun runOperation(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_CONNECTION_FAILED) }
            finally { busy = false; refresh++ }
        }
    }
    androidx.activity.compose.BackHandler(enabled = entry != null || busy) { back() }
    AksaraGlassModal(onClose = { back() }, preferredHeight = 520.dp) {
        Column(Modifier.fillMaxWidth().padding(AksaraSpacing.dialogPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader(entry?.name ?: uiLabel("Connectors","Penyambung"), onBack = { back() })
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val selected = entry
                if (selected == null) {
                    McpConnectorCatalog.entries.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { item ->
                                AksaraGlassSurface(Modifier.weight(1f), radius = 14.dp, role = LiquidGlassRole.Row, border = Color.Transparent) {
                                    AksaraButton(item.name, { entry = item; tools = emptyList(); chosen = emptySet() },
                                        Modifier.fillMaxWidth().padding(4.dp), height = 50.dp, size = 12f, enabled = !busy)
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    val registration = rows.firstOrNull { it.id == selected.id }
                    if (registration == null) {
                        if (selected.authorization == McpConnectorCatalog.Authorization.DISCOVERED_PUBLIC_CLIENT) {
                            AksaraButton(uiLabel("Authorize","Benarkan"), {
                                runOperation {
                                    McpOAuth.beginConnector(context, selected.id)
                                    NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_AUTH_REQUIRED)
                                }
                            }, Modifier.fillMaxWidth(), enabled = !busy)
                        } else {
                            AksaraText(uiLabel("Official OAuth configuration required","Konfigurasi OAuth rasmi diperlukan"), size = 12f)
                        }
                    } else {
                        val connected = service.isConnected(selected.id) && registration.allowedTools.isNotEmpty()
                        AksaraText(uiLabel(if (connected) "Connected" else "Authorized · review tools",
                            if (connected) "Disambungkan" else "Dibenarkan · semak alat"), size = 12f)
                        AksaraButton(uiLabel("Discover tools","Temui alat"), {
                            runOperation {
                                val found = service.discoverConnectorTools(selected.id)
                                tools = found
                                chosen = registration.allowedTools.intersect(found.map { it.name }.toSet())
                            }
                        }, Modifier.fillMaxWidth(), enabled = !busy)
                        if (tools.isNotEmpty()) {
                            tools.forEach { tool ->
                                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 10.dp, border = Color.Transparent) {
                                    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        AksaraText(tool.name, size = 12f, weight = 600)
                                        if (tool.description.isNotBlank()) AksaraText(tool.description, size = 10f)
                                        AksaraButton(if (tool.name in chosen) uiLabel("Allowed","Dibenarkan") else uiLabel("Allow tool","Benarkan alat"),
                                            { chosen = if (tool.name in chosen) chosen - tool.name else if (chosen.size < 64) chosen + tool.name else chosen },
                                            Modifier.fillMaxWidth(), height = 34.dp, enabled = !busy)
                                    }
                                }
                            }
                            AksaraButton(uiLabel("Approve & connect","Luluskan & sambung"), {
                                val approved = chosen.toSet()
                                runOperation {
                                    withContext(Dispatchers.IO) { service.approveConnectorTools(selected.id, approved) }
                                    service.connectServer(selected.id)
                                    tools = emptyList(); chosen = emptySet()
                                    NativeRuntimeBus.publishNotice(WorkspaceNoticeKind.MCP_CONNECTED)
                                }
                            }, Modifier.fillMaxWidth(), enabled = !busy && chosen.isNotEmpty())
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
