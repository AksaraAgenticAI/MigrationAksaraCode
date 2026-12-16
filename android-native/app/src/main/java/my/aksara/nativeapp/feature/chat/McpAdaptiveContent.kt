package my.aksara.nativeapp.feature.chat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import my.aksara.nativeapp.R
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
import my.aksara.nativeapp.core.mcp.McpPublicCatalog
import my.aksara.nativeapp.core.mcp.McpConnectorCatalog
import my.aksara.nativeapp.core.mcp.McpArgumentSchema
import my.aksara.nativeapp.core.mcp.McpOAuth
import my.aksara.nativeapp.core.mcp.McpHttpFailure
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Attachment entry point; MCP execution retains explicit per-call approval. */
@Composable
internal fun McpPluginsDialog(onClose: () -> Unit) {
    var customOpen by remember { mutableStateOf(false) }
    val back: () -> Unit = { if (customOpen) customOpen = false else onClose() }
    androidx.activity.compose.BackHandler(enabled = customOpen) { customOpen = false }
    AksaraGlassModal(onClose = back, preferredHeight = if(customOpen) 520.dp else androidx.compose.ui.unit.Dp.Unspecified) {
        Column(Modifier.fillMaxWidth().then(if(customOpen) Modifier.fillMaxHeight() else Modifier)
            .padding(AksaraSpacing.dialogPadding), verticalArrangement = Arrangement.spacedBy(AksaraSpacing.modalContentGap)) {
            AksaraDialogHeader(if (customOpen) uiLabel("Custom MCP","MCP tersuai") else uiLabel("MCP Plugins","Plugin MCP"), onBack = back)
            BoxWithConstraints(Modifier.fillMaxWidth().then(if(customOpen) Modifier.weight(1f) else Modifier)) {
                val count=McpPublicCatalog.entries.count { it.id != "public-huggingface" }.coerceAtLeast(1)
                val rowHeight = ((maxHeight - 36.dp - 4.dp*count) / count).coerceIn(34.dp, 44.dp)
                Column(Modifier.fillMaxWidth().then(if (customOpen) Modifier.fillMaxHeight().verticalScroll(rememberScrollState()) else Modifier)) {
                    McpAdaptiveContent(customOpen, { customOpen = true }, rowHeight)
                }
            }
        }
    }
}

@Composable
internal fun McpAdaptiveContent(customOpen: Boolean, onCustomOpen: () -> Unit, rowHeight: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    val service = remember(context) { McpIntegrationService.get(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var savedServers by remember { mutableStateOf(runCatching { service.registrations() }.getOrDefault(emptyList())) }
    var name by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var allowlist by remember { mutableStateOf("") }
    var oauthOpen by remember { mutableStateOf(false) }
    var oauthClientId by remember { mutableStateOf("") }
    var serverId by remember { mutableStateOf("") }
    var serverName by remember { mutableStateOf("") }
    var tools by remember { mutableStateOf<List<my.aksara.nativeapp.core.mcp.StreamableMcpClient.Tool>>(emptyList()) }
    var selectedTool by remember { mutableStateOf("") }
    var arguments by remember { mutableStateOf("{}") }
    var output by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var authRequired by remember { mutableStateOf(setOf<String>()) }
    LaunchedEffect(busy){NativeRuntimeBus.publish("mcp.configuration",if(busy)"running" else "idle")}
    DisposableEffect(Unit){onDispose{NativeRuntimeBus.publish("mcp.configuration","idle")}}
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, service) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) savedServers = runCatching { service.registrations() }.getOrDefault(emptyList())
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var diagnosticsOpen by remember { mutableStateOf(false) }

    // The fixed directory and scrollable setup are exclusive pages.
    Column(Modifier.fillMaxWidth().aksaraMotionEntrance(customOpen, enabled = !busy), verticalArrangement = Arrangement.spacedBy(if (customOpen) 8.dp else 4.dp)) {
        if (!customOpen) {
        McpPublicCatalog.entries.filterNot { it.id == "public-huggingface" }.forEach { entry ->
            val saved = savedServers.any { it.id == entry.id }
            Row(Modifier.fillMaxWidth().height(rowHeight).padding(horizontal = 6.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                McpProviderMark(entry, Modifier.size(ProviderListIconSize))
                Column(Modifier.weight(1f)) {
                    AksaraText(entry.name, size = 13f, weight = 500, color = AksaraUnifiedGlass.primary)
                    if (saved) AksaraText(uiStatusLabel(if (service.isConnected(entry.id)) "Connected" else "Enabled"), size = 10f, color = AksaraUnifiedGlass.secondary)
                }
                if (saved) {
                    AksaraButton(uiLabel("Disconnect","Putuskan sambungan"), {
                        service.removeServer(entry.id)
                        savedServers = service.registrations()
                        if (serverId == entry.id) { serverId = ""; serverName = ""; tools = emptyList(); selectedTool = ""; output = "" }
                        status = ""
                    }, height = 34.dp, size = 10f, enabled = !busy)
                } else {
                    AksaraButton(if (entry.id in authRequired) uiLabel("Authorize","Benarkan") else uiLabel("Connect","Sambung"), {
                        busy = true; status = ""; output = ""
                        scope.launch {
                            try {
                                if (entry.id in authRequired) {
                                    McpOAuth.begin(context, entry.name, entry.endpoint, entry.allowedTools, catalogId = entry.id)
                                    status = "Authorize in browser"
                                    return@launch
                                }
                                val found = service.enablePublic(entry.id)
                                savedServers = service.registrations()
                                serverId = entry.id; serverName = entry.name; tools = found
                                selectedTool = found.firstOrNull()?.name.orEmpty(); arguments = "{}"
                                status = "Connected"
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) {
                                if (failure is McpHttpFailure && (failure.status == 401 || (failure.status == 403 && entry.id in setOf("public-exa", "public-cloudflare-docs")))) {
                                    authRequired = authRequired + entry.id
                                    status = "Keyless access denied. Authorize or retry."
                                } else if (failure is McpHttpFailure && failure.status == 403) {
                                    status = "Provider access denied (403). Retry on an allowed connection."
                                } else status = failure.message?.take(180) ?: "Connection failed"
                                if (entry.id in authRequired && failure !is McpHttpFailure) authRequired = authRequired - entry.id
                            }
                            finally { busy = false }
                        }
                    }, height = 34.dp, size = 10f, enabled = !busy)
                    if (entry.id in authRequired) AksaraButton(uiLabel("Retry","Cuba semula"), { authRequired = authRequired - entry.id; status = "" }, height = 34.dp, size = 10f, enabled = !busy)
                }
            }
        }
        AksaraButton(uiLabel("Custom MCP","MCP tersuai"), { status = ""; output = ""; onCustomOpen() }, Modifier.fillMaxWidth(), height = 36.dp, enabled = !busy)
        } else {
        McpInput(uiLabel("Server name","Nama pelayan"), name, { name = it })
        McpInput(uiLabel("HTTPS endpoint","Endpoint HTTPS"), endpoint, { endpoint = it })
        McpInput(uiLabel("Bearer token · optional","Token bearer · pilihan"), token, { token = it }, secret = true)
        McpInput(uiLabel("Allowed tool names · comma separated","Nama alat dibenarkan · pisahkan dengan koma"), allowlist, { allowlist = it })
        AksaraButton("OAuth", { oauthOpen = !oauthOpen }, Modifier.fillMaxWidth(), height = 36.dp, enabled = !busy)
        if (oauthOpen) {
            McpInput(uiLabel("Public client ID (optional)","ID klien awam (pilihan)"), oauthClientId, { oauthClientId = it })
            AksaraButton(uiLabel("Authorize","Benarkan"), {
                busy = true
                scope.launch {
                    try {
                        val allowed = allowlist.split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()
                        McpOAuth.begin(context, name, endpoint.trim(), allowed, oauthClientId)
                        token = ""
                        status = "Complete authorization in browser"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { status = "OAuth discovery or authorization failed" }
                    finally { busy = false }
                }
            }, Modifier.fillMaxWidth(), height = 36.dp, enabled = !busy && name.isNotBlank() && endpoint.isNotBlank() && allowlist.isNotBlank())
            AksaraButton(uiLabel("Refresh","Segarkan"), {
                savedServers = runCatching { service.registrations() }.getOrDefault(emptyList())
            }, Modifier.fillMaxWidth(), height = 32.dp, enabled = !busy)
        }
        if (savedServers.any { !McpPublicCatalog.isReserved(it.id) && !McpConnectorCatalog.isReserved(it.id) }) {
            AksaraText(uiLabel("Registered servers","Pelayan berdaftar"), size = 10.5f, weight = 600)
            savedServers.filterNot { McpPublicCatalog.isReserved(it.id) || McpConnectorCatalog.isReserved(it.id) }.forEach { server ->
                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 10.dp) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            AksaraText(server.name, size = 10.5f, weight = 600)
                            AksaraText(server.endpoint, size = 8.5f, color = AksaraColors.muted)
                        }
                        AksaraButton(uiLabel("Connect","Sambung"), {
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
                                    } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) {
                                        status = failure.message?.take(180) ?: "MCP connection failed"
                                    } finally { busy = false }
                                }
                            }
                        }, height = 30.dp, size = 9f, enabled = !busy)
                        AksaraButton(uiLabel("Remove","Buang"), {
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
        AksaraButton(if (busy) uiLabel("Connecting…","Menyambung…") else uiLabel("Register & Connect","Daftar & sambung"), {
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
                } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) {
                    status = failure.message?.take(180) ?: "MCP connection failed"
                } finally { busy = false }
            }
        }, Modifier.fillMaxWidth(), height = 36.dp, size = 10.5f, enabled = !busy && name.isNotBlank() && endpoint.isNotBlank() && allowlist.isNotBlank())
        }

        if (diagnosticsOpen) {
        savedServers.forEach { row ->
            AksaraButton(row.name, {
                busy = true; status = ""; output = ""
                scope.launch {
                    try {
                        val found = if (service.isConnected(row.id)) service.connectedTools(row.id) else service.connectServer(row.id)
                        serverId = row.id; serverName = row.name; tools = found
                        selectedTool = found.firstOrNull()?.name.orEmpty(); arguments = "{}"
                        status = "Connected"
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { status = failure.message?.take(180) ?: "Connection failed" }
                    finally { busy = false }
                }
            }, Modifier.fillMaxWidth(), height = 32.dp, enabled = !busy)
        }
        if (serverId.isNotBlank()) {
            AksaraText(serverName, size = 11f, weight = 600)
            tools.forEach { tool ->
                AksaraGlassSurface(Modifier.fillMaxWidth(), radius = 11.dp) {
                    Column(Modifier.fillMaxWidth().padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        AksaraText(tool.name, size = 11f, weight = 650)
                        if (tool.description.isNotBlank()) AksaraText(tool.description.take(240), size = 9.5f, color = AksaraColors.muted)
                        AksaraButton(if (selectedTool == tool.name) uiLabel("Selected","Dipilih") else uiLabel("Select tool","Pilih alat"), {
                            selectedTool = tool.name
                            arguments = "{}"
                            output = ""
                        }, Modifier.fillMaxWidth(), height = 30.dp, size = 9.5f, enabled = !busy)
                    }
                }
            }
            if (selectedTool.isNotBlank()) {
                AksaraText(uiLabel("Arguments · JSON","Argumen · JSON"), size = 10.5f, weight = 600)
                val schema = tools.firstOrNull { it.name == selectedTool }?.inputSchema
                if (schema != null) {
                    val fields = schema.optJSONObject("properties") ?: JSONObject()
                    val required = schema.optJSONArray("required")
                    val requiredNames = if (required == null) emptySet() else (0 until required.length()).map { required.getString(it) }.toSet()
                    val values = remember(serverId, selectedTool) { mutableStateMapOf<String, String>() }
                    fields.keys().asSequence().toList().sorted().forEach { key ->
                        val type = fields.getJSONObject(key).optString("type")
                        McpInput(key + if (key in requiredNames) uiLabel(" (required)"," (wajib)") else "", values[key].orEmpty(), { value ->
                            values[key] = value
                            arguments = runCatching { McpArgumentSchema.fromFields(schema, values).toString() }.getOrElse { "" }
                        }, multiline = type == "array" || type == "object")
                    }
                }
                McpInput("JSON", arguments, { arguments = it }, multiline = true)
                AksaraButton(if (busy) uiLabel("Running…","Sedang berjalan…") else uiLabel("Approve & Run $selectedTool","Luluskan & jalankan $selectedTool"), {
                    if (busy) return@AksaraButton
                    val approvedServer = serverId
                    val approvedTool = selectedTool
                    val approvedArguments = arguments
                    val approvedRegistration = savedServers.firstOrNull { it.id == approvedServer } ?: return@AksaraButton
                    busy = true
                    scope.launch {
                        try {
                            val parsed = JSONObject(approvedArguments)
                            val reviewedTool=tools.firstOrNull{it.name==approvedTool}?:error("Review the tool again.")
                            val result = service.callTool(approvedServer, approvedTool, parsed, userApproved = true, expectedServer = approvedRegistration,expectedTool=reviewedTool)
                            output = result.content.toString().take(5000)
                            status = if (result.isError) "Tool returned an error" else "Tool completed"
                        } catch (cancelled: CancellationException) { throw cancelled }
                                    catch (failure: Exception) {
                            status = failure.message?.take(180) ?: "Tool call failed"
                        } finally { busy = false }
                    }
                }, Modifier.fillMaxWidth(), height = 36.dp, size = 10f, enabled = !busy)
            }
            AksaraButton(uiLabel("Remove MCP server","Buang pelayan MCP"), {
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
        }
        if(customOpen&&status.isNotBlank()&&status!="Connected") AksaraText(uiStatusLabel(status),size=10f,color=AksaraUnifiedGlass.primary)
        LaunchedEffect(status,customOpen){
            if(!customOpen&&status.isNotBlank()){
                // Do not place provider error text, tool arguments or secrets in the process bus.
                val kind=when{
                    status=="Connected"->WorkspaceNoticeKind.MCP_CONNECTED
                    status=="Authorize in browser"||status.startsWith("Keyless access denied")->WorkspaceNoticeKind.MCP_AUTH_REQUIRED
                    else->WorkspaceNoticeKind.MCP_CONNECTION_FAILED
                }
                NativeRuntimeBus.publishNotice(kind)
            }
        }
        if (output.isNotBlank()) {
            AksaraText(uiLabel("Tool result","Hasil alat"), size = 10.5f, weight = 650)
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
    ProtectSensitiveCapture(secret&&value.isNotBlank())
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

@Composable
private fun McpProviderMark(entry: McpPublicCatalog.Entry, modifier: Modifier) {
    val drawable = when (entry.id) {
        "public-exa" -> R.drawable.humanistic_mcp_exa
        "public-context7" -> R.drawable.humanistic_mcp_context7
        "public-deepwiki" -> R.drawable.humanistic_mcp_deepwiki
        "public-aws-knowledge" -> R.drawable.humanistic_mcp_aws
        "public-mslearn" -> R.drawable.humanistic_mcp_microsoft_learn
        "public-openai-docs" -> R.drawable.humanistic_mcp_openai_docs
        "public-huggingface" -> R.drawable.humanistic_mcp_hugging_face
        "public-cloudflare-docs" -> R.drawable.humanistic_mcp_cloudflare_docs
        else -> error("Unknown MCP catalog brand")
    }
    Image(painterResource(drawable), contentDescription = null, modifier = modifier, contentScale = androidx.compose.ui.layout.ContentScale.Fit)
}
