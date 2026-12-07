package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import my.aksara.nativeapp.core.design.*
import my.aksara.nativeapp.core.mcp.McpIntegrationService
import org.json.JSONObject

/** Attachment entry point; MCP execution retains explicit per-call approval. */
@Composable
internal fun McpPluginsDialog(onClose: () -> Unit) {
    AksaraGlassModal(onClose = onClose, preferredHeight = 520.dp) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AksaraDialogHeader("MCP Plugins", onBack = onClose)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                McpAdaptiveContent()
            }
        }
    }
}

@Composable
internal fun McpAdaptiveContent() {
    val context = LocalContext.current
    val service = remember(context) { McpIntegrationService(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var savedServers by remember { mutableStateOf(runCatching { service.registrations() }.getOrDefault(emptyList())) }
    var name by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var allowlist by remember { mutableStateOf("") }
    var serverId by remember { mutableStateOf("") }
    var serverName by remember { mutableStateOf("") }
    var tools by remember { mutableStateOf<List<my.aksara.nativeapp.core.mcp.StreamableMcpClient.Tool>>(emptyList()) }
    var selectedTool by remember { mutableStateOf("") }
    var arguments by remember { mutableStateOf("{}") }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    DisposableEffect(service) { onDispose { service.close() } }

    // Parent Adaptive modal owns the vertical scroll.
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        McpInput("Server name", name, { name = it })
        McpInput("HTTPS endpoint", endpoint, { endpoint = it })
        McpInput("Bearer token · optional", token, { token = it }, secret = true)
        McpInput("Allowed tool names · comma separated", allowlist, { allowlist = it })
        if (savedServers.isNotEmpty()) {
            AksaraText("Registered servers", size = 10.5f, weight = 600)
            savedServers.forEach { server ->
                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 10.dp) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            AksaraText(server.name, size = 10.5f, weight = 600)
                            AksaraText(server.endpoint, size = 8.5f, color = AksaraColors.muted)
                        }
                        AksaraButton("Connect", {
                            if (!busy) {
                                busy = true
                                scope.launch {
                                    try {
                                        serverId = ""
                                        serverName = ""
                                        selectedTool = ""
                                        tools = emptyList()
                                        output = ""
                                        val discovered = service.connectServer(server.id)
                                        serverId = server.id
                                        serverName = server.name
                                        tools = discovered
                                        selectedTool = tools.firstOrNull()?.name.orEmpty()
                                        status = "Connected · ${tools.size} tools discovered"
                                    } catch (failure: Exception) {
                                        status = failure.message?.take(180) ?: "MCP connection failed"
                                    } finally { busy = false }
                                }
                            }
                        }, height = 30.dp, size = 9f, enabled = !busy)
                        AksaraButton("×", {
                            service.removeServer(server.id)
                            savedServers = runCatching { service.registrations() }.getOrDefault(emptyList())
                            if (serverId == server.id) {
                                serverId = ""
                                serverName = ""
                                tools = emptyList()
                                selectedTool = ""
                            }
                        }, height = 30.dp, size = 9f, enabled = !busy)
                    }
                }
            }
        }
        AksaraButton(if (busy) "Connecting…" else "Register & Connect", {
            if (busy) return@AksaraButton
            busy = true
            status = ""
            output = ""
            scope.launch {
                try {
                    val allowed = allowlist.split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()
                    val row = service.registerServer(
                        name = name.trim(), endpoint = endpoint.trim(),
                        bearerToken = token.takeIf { it.isNotBlank() },
                        allowedTools = allowed
                    )
                    token = ""
                    serverId = ""
                    serverName = ""
                    selectedTool = ""
                    tools = emptyList()
                    savedServers = service.registrations()
                    val discovered = service.connectServer(row.id)
                    serverId = row.id
                    serverName = row.name
                    tools = discovered
                    status = "Connected · ${tools.size} tools discovered"
                    selectedTool = tools.firstOrNull()?.name.orEmpty()
                    token = ""
                } catch (failure: Exception) {
                    status = failure.message?.take(180) ?: "MCP connection failed"
                } finally { busy = false }
            }
        }, Modifier.fillMaxWidth(), height = 36.dp, size = 10.5f, enabled = !busy && name.isNotBlank() && endpoint.isNotBlank() && allowlist.isNotBlank())
        if (serverId.isNotBlank()) {
            AksaraText("Connected server · $serverName", size = 11f, weight = 600)
            tools.forEach { tool ->
                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 11.dp) {
                    Column(Modifier.fillMaxWidth().padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AksaraText(tool.name, size = 11f, weight = 650)
                        if (tool.description.isNotBlank()) AksaraText(tool.description.take(240), size = 9.5f, color = AksaraColors.muted)
                        AksaraButton(if (selectedTool == tool.name) "Selected" else "Select tool", {
                            selectedTool = tool.name
                            output = ""
                        }, Modifier.fillMaxWidth(), height = 30.dp, size = 9.5f, enabled = !busy)
                    }
                }
            }
            if (selectedTool.isNotBlank()) {
                AksaraText("Arguments · JSON", size = 10.5f, weight = 600)
                McpInput("{}", arguments, { arguments = it }, multiline = true)
                AksaraButton(if (busy) "Running…" else "Approve & Run $selectedTool", {
                    if (busy) return@AksaraButton
                    val approvedServer = serverId
                    val approvedTool = selectedTool
                    val approvedArguments = arguments
                    busy = true
                    scope.launch {
                        try {
                            val parsed = JSONObject(approvedArguments)
                            val result = service.callTool(approvedServer, approvedTool, parsed, userApproved = true)
                            output = result.content.toString().take(5000)
                            status = if (result.isError) "Tool returned an error" else "Tool completed"
                        } catch (failure: Exception) {
                            status = failure.message?.take(180) ?: "Tool call failed"
                        } finally { busy = false }
                    }
                }, Modifier.fillMaxWidth(), height = 36.dp, size = 10f, enabled = !busy)
            }
            AksaraButton("Remove MCP server", {
                service.removeServer(serverId)
                savedServers = service.registrations()
                serverId = ""
                serverName = ""
                tools = emptyList()
                selectedTool = ""
                output = ""
                status = "Server removed"
            }, Modifier.fillMaxWidth(), height = 32.dp, size = 9.5f, enabled = !busy)
        }
        if (status.isNotBlank()) AksaraText(status, size = 10f, color = AksaraUnifiedGlass.primary)
        if (output.isNotBlank()) {
            AksaraText("Tool result", size = 10.5f, weight = 650)
            AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 10.dp) {
                AksaraText(output, Modifier.fillMaxWidth().padding(9.dp), size = 9.5f, line = 14f)
            }
        }
    }
}

@Composable
private fun McpInput(
    label: String,
    value: String,
    onValue: (String) -> Unit,
    secret: Boolean = false,
    multiline: Boolean = false
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        AksaraText(label, size = 9.5f, color = AksaraColors.muted)
        AksaraGlassSurface(Modifier.fillMaxWidth().heightIn(min = if (multiline) 64.dp else 38.dp, max = if (multiline) 112.dp else 54.dp), radius = 10.dp) {
            BasicTextField(
                value = value,
                onValueChange = { onValue(it.take(if (secret) 4096 else 12000)) },
                modifier = Modifier.fillMaxWidth().padding(9.dp),
                singleLine = !multiline,
                visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                textStyle = androidx.compose.ui.text.TextStyle(color = AksaraUnifiedGlass.primary, fontSize = 11.sp)
            )
        }
    }
}
