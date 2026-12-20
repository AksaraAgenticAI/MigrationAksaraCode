"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const root=path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp");
const read=p=>fs.readFileSync(path.join(root,p),"utf8");
test("Resumed Main Chat remains one indexed session",()=>{
 const vm=read("feature/chat/ChatViewModel.kt"), merge=read("feature/chat/SessionMerge.kt");
 const persistence=read("feature/chat/ChatSessionPersistence.kt");
 assert.ok(vm.includes("persistence.persistArchive()"));
 assert.ok(persistence.includes("mergeActiveSessionArchive(snapshot.archive"));
 assert.ok(!vm.includes("|| it.resumedFromHistory"));
 assert.ok(merge.includes("return buildList(archive.size + additions.size)"));
 assert.ok(merge.includes("if (index == insertAt) addAll(additions)"));
 assert.ok(merge.includes("if (insertAt == archive.size) addAll(additions)"));
 assert.ok(persistence.includes("withContext(Dispatchers.Default)"));
 assert.ok(persistence.includes("if (current.archive === snapshot.archive) current.copy(archive = published)"));
 assert.ok(persistence.includes("current.archive.filter { prior[it.id] != it }"));
});
test("Context compaction retains capacity for recent turns",()=>{
 const c=read("feature/chat/ContextPolicy.kt");
 assert.ok(c.includes("val available=minOf(remaining,cap)"));
 // The latest exchange can consume at most two thirds of the total budget.
 // Reserve the remaining capacity for anchors and relevant earlier corrections.
 assert.match(c,/for\(i in rows\.lastIndex downTo \(rows\.size-2\)\.coerceAtLeast\(0\)\)include\(i, budget\/3\)/);
 assert.ok(c.indexOf("for((i,_) in candidates.take")<c.indexOf("for(i in rows.size-3 downTo recentStart)"));
 assert.match(c,/val available=minOf\(remaining,cap\)/);
 assert.match(c,/remaining -= \(compressed\[i\]\?:original\)\.text\.length/);
});
test("Provider status normalizes contradictory evidence",()=>{
 const p=read("feature/chat/ProviderConnectionStatus.kt"),h=read("feature/chat/ProviderHealthSnapshot.kt");
 assert.ok(p.indexOf("http == 429")<p.indexOf('if (value == "online"'));
 assert.ok(h.includes("ProviderConnectionStatus.state(entry.string"));
});
test("Stale foreground stop does not terminate current chat",()=>{
 const s=read("feature/chat/ChatForegroundService.kt");
 assert.ok(s.includes("else if(active==null)stopSelf(startId)"));
 assert.ok(s.includes("if(id==null||id!=active){if(active==null)"));
});
test("Complete response is bounded explicitly and evidence deduplicated",()=>{
 const a=read("core/network/ChatApi.kt");
 const store=read("core/storage/SessionStore.kt");
 assert.match(store,/SESSION_MESSAGE_MAX_CHARS\s*=\s*100_000/);
 assert.ok(a.includes("if (reply.length > SESSION_MESSAGE_MAX_CHARS)"));
 assert.ok(a.includes("if (chars > SESSION_MESSAGE_MAX_CHARS)"));
 assert.ok(store.includes("text.length in 1..SESSION_MESSAGE_MAX_CHARS"));
 assert.ok(a.includes("toolNames,uniqueUrls.size"));
});
test("Explicit attachment filename retains the active attachment",()=>{
 assert.ok(read("feature/chat/AttachmentContinuity.kt").includes("text.contains(name, ignoreCase = true)"));
});

test("Research budgets and evidence handoff remain bounded",()=>{
 const b=read("feature/chat/AksaraNativeSystemBridge.kt"),d=read("feature/chat/AksaraDeepResearch.kt");
 assert.ok(b.includes("NativeToolRouter.Tool.RESEARCH->240_000L"));
 assert.ok(b.includes("withTimeoutOrNull(60_000L){DeepResearchEngine.query"));
 assert.ok(b.includes("withTimeoutOrNull(45_000L){DeepResearchEngine.query"));
 assert.ok(d.includes("check(result.nativeAction==null)"));
});
test("Capability registry covers all known provider IDs",()=>{
 const p=read("feature/chat/P3Intelligence.kt");
 assert.ok(p.includes("if(provider !in ProviderConnectionStatus.expected)continue"));
 assert.ok(p.includes("count<24&&rows.size<240"));
});

test("Agent input and previews use bounded isolated paths and actual engine records",()=>{
 const a=read("feature/chat/AutonomousInlineInput.kt"), p=read("core/storage/ArtifactPreviewWidgets.kt"), c=read("feature/chat/AutonomousCore.kt"), e=read("feature/chat/AutonomousOpenCodeProgress.kt"), i=read("feature/chat/AutonomousArtifactIndex.kt");
 assert.match(a,/InlineInput\(redacted\)/);assert.match(a,/total<=14_400_000/);assert.match(a,/NOFOLLOW_LINKS/);
 assert.match(c,/task.inlineInput.stage\(folder\)/);assert.match(c,/AutonomousInlineInput.clean\(folder\)/);
 assert.match(p,/javaScriptEnabled=false/);assert.match(p,/blockNetworkLoads=true/);assert.match(p,/allowFileAccess=false/);
 assert.match(i,/require\(safeMember\(name\)\)/);assert.match(i,/member.size in 1\.\.limit/);
 assert.match(e,/if\(!ended&&!final\)/);assert.match(e,/"tool_use"/);assert.match(e,/"partial"/);
});

test("provider benchmark uses normalized deduplicated evidence and avoids known cooldowns",()=>{
 const c=read("feature/chat/AutonomousRuntimeCatalog.kt");assert.match(c,/ProviderHealthParser.parse\(health\)/);assert.match(c,/snapshot.providers.associateBy/);assert.match(c,/retryAfterSeconds/);assert.match(c,/gateway reports verified/);assert.match(c,/optInt\("passed",-1\) in 0\.\./);
});


test("Locked UI refinements preserve the exact presentation and report contract",()=>{
 const notification=read("feature/chat/AksaraNotificationSettings.kt");
 assert.match(notification,/notificationChannels/);
 assert.doesNotMatch(notification,/Enabled|Disabled|importanceLabel|\bManage\b|Refresh/);
 const settings=read("feature/chat/AksaraSettings.kt");
 assert.match(settings,/AksaraSettingsRow\(uiLabel\("Notification","Notifikasi"\)/);
 assert.doesNotMatch(settings,/Notification Settings/);

 const report=read("feature/chat/AksaraReportIssue.kt");
 assert.match(report,/Dialog\(/);
 assert.match(report,/if\(submitting\)uiLabel\("Submitting…","Menghantar…"\) else uiLabel\("Submit","Hantar"\)/);
 assert.doesNotMatch(report,/AlertDialog|Review & Submit/);
 assert.match(report,/\.put\("title",title\)/);assert.match(report,/\.put\("description",description\)/);

 const provider=read("feature/chat/ProviderHealthContent.kt");
 assert.match(provider,/id=="ai_horde"/);
 assert.match(provider,/for Image Generation/);
 assert.match(provider,/AksaraIcon\(if\(id=="opencode"\)"opencode" else "hermes-agent",Modifier\.size\(ProviderListIconSize\),directAsset=true,navigationInk=true\)/);
 assert.match(provider,/AksaraIcon\("hermes-agent",Modifier\.size\(ProviderListIconSize\),directAsset=true,navigationInk=true\)/);
 assert.doesNotMatch(provider,/R\.drawable\.humanistic_hermes_agent/);
 assert.match(provider,/agenticStatus/);
 assert.match(provider,/val agentNames=listOf\("Hermes Agent","OpenCode"\)/);
 const termux=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/res/drawable/termux_official_mark.xml"),"utf8");
 assert.match(termux,/android:fillColor="#FF000000"/);
 assert.match(provider,/Modifier\.size\(ProviderListIconSize\)/);
 assert.doesNotMatch(provider,/painterResource\(if\(id=="opencode"\)/);
 const brand=read("feature/chat/ProviderBrandIcon.kt");
 assert.match(brand,/ProviderListIconSize\s*=\s*23\.dp/);
 assert.doesNotMatch(provider,/First Setup|Complete Setup/);

 const studio=read("feature/studio/StudioWorkspace.kt");
 assert.match(studio,/Rawakkan Seed/);
 assert.match(studio,/Modifier\.widthIn\(min=112\.dp\)/);
 assert.doesNotMatch(studio,/AksaraText\("STUDIO ANTARA"|AksaraText\("✦ FLUX"/);

 const today=read("feature/today/TodayScreen.kt");
 assert.match(today,/listOf\("Subuh","Zohor","Asar","Maghrib","Isyak"\)/);
 assert.match(today,/gestureMessage="Refreshing Data"/);

 const about=read("feature/chat/AksaraAboutContent.kt");
 for(const text of ["AKSARA","ANTARA AKSARA DAN CODE","Built for curious minds and endless ideas.","Developed by Shaiful Ridhwan"]) assert.ok(about.includes(text));
 assert.match(about,/AksaraText\("AKSARA",/);
 assert.doesNotMatch(about,/AKSARA A\.I/i);
 assert.match(about,/R\.drawable\.aksara_icon_transparent/);

 const cortex=fs.readFileSync(path.join(__dirname,"../android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt"),"utf8");
 for(const text of ["AKSARA CORTEX","UNIFIED EXECUTION ENGINE","A native Linux environment for autonomous agents, software development and system execution on Android.","Part of the Aksara ecosystem","R.drawable.humanistic_ubuntu"]) assert.ok(cortex.includes(text));
 const aboutCortex=cortex.slice(cortex.indexOf('"About Cortex" -> {'),cortex.indexOf('"Smart Clipboard" -> {'));
 assert.doesNotMatch(aboutCortex,/CortexOrbit|animate|infiniteTransition|Animatable/);
 assert.match(aboutCortex,/painterResource\(R\.drawable\.humanistic_ubuntu\)/);
});


test("Locked Main Chat, Dashboard, Hub and Adaptive AI refinements stay within their UI contracts",()=>{
 const search=read("feature/chat/AksaraSearchHub.kt");
 assert.match(search,/icon="new-message"[^\n]*contentColor=AksaraUnifiedGlass\.primary/);

 const today=read("feature/today/TodayScreen.kt");
 assert.match(today,/clock\.format\(timeFormatter\),size=if\(compact\)25f else 33f/);
 assert.match(today,/String\.format\(Locale\.US,"%.1f°C",value\.celsius\),size=if\(compact\)25f else 33f/);
 assert.match(today,/AksaraText\(dateLabel,Modifier\.weight\(1f\)/);
 assert.match(today,/AksaraText\(\(dashboard\.city\?\.let\{if\(dashboard\.cityStale\)it\+" · "\+uiLabel\("Cached","Cache"\)else it\}\?:uiLabel\("Current location","Lokasi semasa"\)\)\.take\(32\),Modifier\.weight\(1f\)/);
 assert.match(today,/AksaraText\(malaysiaEvent,Modifier\.weight\(1f\)[^\n]*maxLines=2,overflow=androidx\.compose\.ui\.text\.style\.TextOverflow\.Ellipsis/);
 assert.match(today,/nextStateHoliday\(current\.entries,calendarDay\)/);
 assert.match(today,/todayCondition\(value\.code\).*value\.windKmh/);
 assert.doesNotMatch(today,/Android ·|commit\.sha|localIsoTime\(commit\.date\)|apkIdentity/);
 assert.doesNotMatch(today,/AksaraIcon\("activity"/);
 assert.match(today,/"Development Activity"/);
 assert.match(today,/val releaseLabel=when\(commit\.releaseApk\)\{/);
 assert.match(today,/"Lulus"->uiLabel\("Passed","Lulus"\)/);
 assert.match(today,/"Gagal"->uiLabel\("Failed","Gagal"\)/);
 assert.match(today,/"Sedang berjalan"->uiLabel\("Running","Sedang berjalan"\)/);
 assert.match(today,/else->uiStatusLabel\(commit\.releaseApk\)/);
 assert.match(today,/AksaraText\(uiLabel\("Release APK: ","APK keluaran: "\)\+releaseLabel,\s*size=9\.5f,line=13f,color=ciColor\)/);

 const hub=read("feature/chat/AksaraHub.kt");
 for(const label of ["HubDestination(\"Literature\"","HubDestination(\"Image Generation\""]) assert.ok(hub.includes(label));
 const overlay=read("feature/chat/AksaraOverlay.kt");
 assert.doesNotMatch(overlay,/FeatureRow\("Game •/);

 const notification=read("feature/chat/AksaraNotificationSettings.kt");
 assert.match(notification,/NotificationCenteredLabel/);
 assert.match(notification,/textAlign=TextAlign\.Center/);

 const providers=read("feature/chat/ProviderHealthContent.kt");
 assert.match(providers,/val providerDisplayOrder=ProviderConnectionStatus.expected/);
 assert.match(providers,/reasonText!=summary/);
 const chatBubble=read("feature/chat/AksaraScreen.kt");
 assert.match(chatBubble,/identityMinimum=if\(ai\)220\.dp else singleLineIdentityWidth\(/);
 assert.match(chatBubble,/minimum=identityMinimum/);
 assert.match(chatBubble,/maxLines=1,softWrap=false,overflow=androidx\.compose\.ui\.text\.style\.TextOverflow\.Ellipsis/);
 assert.match(chatBubble,/MessageContextAction\("Reuse","repeat"\)/);
 assert.match(providers,/providerDisplayOrder\.forEach/);
 assert.match(providers,/AksaraText\("Agentic Cortex Engine"/);

 const chat=read("feature/chat/AksaraScreen.kt");
 const jumpIndex=chat.indexOf("Jump to latest message");
 const actionsIndex=chat.indexOf("actions={");
 assert.ok(jumpIndex>=0 && jumpIndex<actionsIndex,"Jump to Latest sits in the suggested-question row above composer actions");
 assert.match(chat,/nextJourney!=null \|\| \(!autoFollow && list\.canScrollForward\)/);
 assert.match(chat,/if\(nextJourney!=null\) AksaraButton\(nextJourney/);
 assert.doesNotMatch(chat,/Modifier\.align\(Alignment\.BottomEnd\)[\s\S]{0,180}chat-jump-latest/);

});

test("The Quiet Between Tides is the default and retired wallpapers stay removed",()=>{
 const appearance=read("core/design/AksaraAppearance.kt");
 const customize=read("feature/chat/AksaraCustomize.kt");
 assert.match(appearance,/wallpaper:String="the_quiet_between_tides"/);
 assert.match(appearance,/prefs\.getString\("wallpaper","the_quiet_between_tides"\)/);
 assert.match(appearance,/\?:"the_quiet_between_tides"/);
 assert.doesNotMatch(appearance,/builtInWallpaperIds=setOf\([\s\S]*?"ocean"/);
 assert.match(customize,/private val builtInWallpaperOptions=listOf\(\s*"the_quiet_between_tides" to "The Quiet Between Tides"/);
 assert.match(customize,/"veil_of_clouds" to "Veil of Clouds"/);
 assert.doesNotMatch(appearance,/the_opened_heavens|whisper_over_a_cup/);
 assert.doesNotMatch(customize,/The Opened Heavens|the_opened_heavens|Whisper over a Cup|whisper_over_a_cup/);
 const wallpaper=read("feature/chat/ChatWallpaper.kt");
 assert.match(wallpaper,/else -> R.drawable.the_quiet_between_tides/);
 assert.doesNotMatch(wallpaper,/the_opened_heavens|where_the_ocean_breathes/);
 assert.doesNotMatch(appearance,/where_the_ocean_breathes/);
 assert.doesNotMatch(customize,/where_the_ocean_breathes|Where the Ocean Breathes/);
 assert.match(appearance,/prefs.getString\("wallpaper",null\)!=state.wallpaper/);
 assert.ok(fs.existsSync(path.join(__dirname,"../android-native/app/src/main/res/drawable-nodpi/the_quiet_between_tides.jpg")));
 assert.ok(!fs.existsSync(path.join(__dirname,"../android-native/app/src/main/res/drawable-nodpi/where_the_ocean_breathes.jpg")));
 assert.doesNotMatch(customize,/Twilight Butterfly Meadow|twilight_butterfly_meadow|Where Shadow Meets Light|where_shadow_meets_light/);
 assert.doesNotMatch(appearance,/"twilight_butterfly_meadow"/);
 assert.doesNotMatch(customize,/"ocean" to "Deep Ocean"/);
});


test("MCP is accessible via Attachment and Connectors with explicit per-call approval",()=>{
 const overlay=read("feature/chat/AksaraOverlay.kt");
 const mcp=read("feature/chat/McpAdaptiveContent.kt");
 const service=read("core/mcp/McpIntegrationService.kt");
 const client=read("core/mcp/StreamableMcpClient.kt");
 const screen=read("feature/chat/AksaraScreen.kt");
 assert.doesNotMatch(overlay,/McpAdaptiveContent\(\)/);
 const connectors=read("feature/chat/AksaraConnectorsDialog.kt");
 const attachments=read("feature/chat/AttachmentsPopover.kt");
 assert.match(screen,/AttachmentsPopover\([^\n]*onConnectors=\{open\("connectors"\)\}/);
 assert.match(attachments,/"Connectors" -> onConnectors\(\)/);
 assert.match(screen,/AksaraConnectorsDialog\(onClose=\{dismissOverlay\(\)\},onSkill=\{open\("plugins"\)\},onMcp=\{open\("mcp-plugins"\)\}\)/);
 assert.match(connectors,/AksaraButton\("MCP",onMcp,[^\n]*icon="mcp-plugins"/);
 assert.match(screen,/"plugins","mcp-plugins"->"connectors"/);
 assert.doesNotMatch(attachments,/AttachmentMenuItem\([^\n]*"PluginHub"/);
 assert.match(screen,/McpPluginsDialog\(onClose=/);
 assert.match(mcp,/McpIntegrationService\.get\(context\.applicationContext\)/);
 assert.match(mcp,/service\.enablePublic\(entry\.id\)/);
 assert.match(service,/McpPublicCatalog\.find\(id\)/);
 assert.match(mcp,/McpArgumentSchema\.fromFields/);
 assert.doesNotMatch(mcp,/onDispose\s*\{\s*service\.close\(\)/);
 assert.match(mcp,/service\.connectServer\(row\.id\)/);
 assert.match(mcp,/val approvedServer = serverId/);
 assert.match(mcp,/val approvedTool = selectedTool/);
 assert.match(mcp,/val approvedArguments = arguments/);
 assert.match(mcp,/JSONObject\(approvedArguments\)/);
 assert.match(mcp,/service\.callTool\(approvedServer, approvedTool, parsed, userApproved = true, expectedServer = approvedRegistration,expectedTool=reviewedTool\)/);
 assert.match(service,/connecting\[id\] === client/);
 assert.match(client,/require\(userApproved\)/);
 assert.match(mcp,/Approve & Run/);
 assert.match(client,/require\(userApproved\)/);
 assert.match(client,/require\(name in allowedTools\)/);
});

test("PDF document intelligence stays local and bounded before semantic retrieval",()=>{
 const reader=read("core/platform/AttachmentReader.kt");
 const ocr=read("core/platform/NativeLocalOcr.kt");
 const context=read("feature/chat/UnifiedContextEngine.kt");
 assert.match(reader,/MAX_LOCAL_PDF_BYTES = 22_000_000/);
 assert.match(reader,/NativeLocalOcr\.read\(context,temp\)/);
 assert.match(reader,/file\.mimeType=="application\/pdf"\|\|file\.sizeBytes<=0/);
 assert.match(ocr,/PdfRenderer/);
 assert.match(ocr,/minOf\(total,3\)/);
 assert.match(context,/retrieveDocument\(/);
 assert.match(context,/MAX_CHUNKS = 80/);
});


test("Camera Vision dialog receives the workspace backdrop composition local",()=>{
 const screen=read("feature/chat/AksaraScreen.kt");
 assert.match(screen,/if\(cameraVisionOpen\)\s*\{\s*\/\/ CameraVisionDialog is a sibling of AksaraScreen[\s\S]*?CompositionLocalProvider\(LocalBackdrop provides workspaceBackdrop\)\s*\{\s*CameraVisionDialog/);
});
test("Camera Vision failures can be copied from local diagnostics without ADB",()=>{
 const diagnostics=read("feature/chat/CameraVisionDiagnostics.kt");
 const camera=read("feature/chat/CameraVisionDialog.kt");
 const activity=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/MainActivity.kt"),"utf8");
 assert.match(diagnostics,/setDefaultUncaughtExceptionHandler/);
 assert.ok(diagnostics.includes("last-crash.txt"));
 assert.match(diagnostics,/recordHandled/);
 assert.match(camera,/Salin log diagnostik kamera/);
 assert.ok(camera.includes("CameraVisionDiagnostics.beginSession"));
 assert.ok(activity.includes("CameraVisionDiagnostics.install"));
});

test("R23 shares canonical Brain and keeps personal keys out of gateway inference",()=>{
 const shared=require("../gateway/netlify/functions/aksara-shared-brain.js");
 const asset=JSON.parse(fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/assets/aksara-brain.json"),"utf8"));
 assert.equal(asset.core.map(x=>x.text).join("\n"),shared.CORE);
 const api=read("core/network/ChatApi.kt"), vm=read("feature/chat/ChatViewModel.kt"), wire=read("core/network/PersonalInferenceSession.kt");
 assert.match(api,/NativeInferenceScheduler.runNetwork\{/);
 assert.match(api,/personal.stream\(payload\).collect/);
 assert.match(api,/e.status===402|e.status==402/);
 assert.match(api,/!visible\)personal.billingFallbackPayload\(payload\)/);
 assert.match(wire,/access.billingFallback&&attempts.get\(\)==1/);
 assert.match(vm,/val vault=PersonalProviderVault\(getApplication<Application>\(\)\)/);
 assert.match(vm,/!publicOnly&&!localOnly&&!hasPlugin/);
 assert.match(vm,/vault\.routeWithMediaDiscovery\(routeQuestion,referenceMedia,referenceAudio\)/);
 assert.match(vm,/else vault\.route\(if\(publicOnly\)publicQuestion else routeQuestion,referenceMedia,referenceAudio\)/);
 const transport=read("feature/chat/ChatInferenceTransport.kt");
 assert.match(vm,/publicOnly, personalSession != null, effective/);
 assert.match(transport,/publicOnly&&hasPersonalSession&&api.canSharePublicResearchTopic\(publicQuestion\)&&publicEvidenceEligible\(publicQuestion\)/);
 assert.match(transport,/DeepResearchEngine.collaboratePublic\(api,publicQuestion\)/);
 assert.match(vm,/SemanticNativeActions.personalCandidate\(routeQuestion\)!=null/);
 assert.match(vm,/SemanticNativeActions.personalPlan\(it,routeQuestion\)/);
 assert.match(vm,/contextMaintenance\.review\(api,question,finished,previous,user,assistant,payload,\s*hasPersonalSession\s*=\s*personalSession\s*!=\s*null,isCurrentRequest=current\)/);
 assert.match(read("feature/chat/ChatContextMaintenance.kt"),/!hasPersonalSession&&AdaptivePoolConsent\.allowed\(app\)&&AksaraReflection\.eligible/);
 assert.match(wire,/followRedirects\(false\)\.followSslRedirects\(false\)/);
 assert.doesNotMatch(wire,/BackendRoutes|API_ORIGIN|aksara-native-gateway\.netlify\.app/);
});

test("R24 camera owns bound use cases and requires a real stream before capture",()=>{
 const camera=read("feature/chat/CameraVisionDialog.kt");
 assert.match(camera,/repeatOnLifecycle\(Lifecycle\.State\.STARTED\)/);
 assert.doesNotMatch(camera,/\.unbindAll\(|DisposableEffect\(cameraProvider\)/);
 assert.ok(camera.includes("provider?.unbind(*owned.toTypedArray())"));
 assert.ok(camera.includes("previewStreamState.observe(owner, streamObserver)"));
 assert.ok(camera.includes("cameraProvider?.isBound(boundUseCase) != true"));
 assert.ok(camera.includes("!streaming || busy"));
 assert.ok(camera.includes("previewStreamState?.value != PreviewView.StreamState.STREAMING"));
 assert.ok(camera.includes("UUID.randomUUID()"));
 assert.ok(camera.includes('FileProvider.getUriForFile(context, "${context.packageName}.autonomous.files", file)'));
 assert.ok(!camera.includes('\\${'));
 assert.match(camera,/CameraX stream timeout/);
 const paths=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/res/xml/autonomous_file_paths.xml"),"utf8");
 assert.ok(paths.includes('path="camera-vision/"'));
 assert.ok(camera.includes("session !== token"));
 assert.match(camera,/catch \(cancelled: CancellationException\) \{\s*throw cancelled/);
});

test("MCP approval is bound to the selected registration and cancellable transport",()=>{
 const service=read("core/mcp/McpIntegrationService.kt");
 const client=read("core/mcp/StreamableMcpClient.kt");
 const chat=read("feature/chat/McpChatTools.kt");
 const dialog=read("feature/chat/McpAdaptiveContent.kt");
 const oauth=read("core/mcp/McpOAuth.kt");
 assert.match(service,/expectedServer: ServerSummary/);
 assert.match(service,/registrations\(\)\.firstOrNull\s*\{\s*it\.id == serverId\s*\} == expectedServer/);
 assert.match(chat,/expectedServer = candidate\.server/);
 assert.match(dialog,/expectedServer = approvedRegistration/);
 assert.match(client,/invokeOnCancellation\s*\{\s*call\.cancel\(\)/);
 assert.match(client,/McpSseParser\.readResponse/);
 assert.match(oauth,/expectedAuthorizationEpoch = flow\.authorizationEpoch/);
});


test("media engine uses the selected existing runtime and retains bounded fixed FFmpeg arguments",()=>{
 const e=read("core/linux/AksaraMediaEngine.kt");
 assert.match(e,/val cortex=BuildConfig\.CORTEX_PREVIEW/);
 assert.match(e,/if\(cortex\) CortexAgentRuntime\.installed\(context\) else AksaraLinuxRuntime\.installed\(context\)/);
 assert.match(e,/if\(cortex\) CortexAgentRuntime\.builder\(context,folder,arguments\) else/);
 assert.match(e,/"-protocol_whitelist","file,pipe"/);assert.match(e,/"-format_whitelist"/);
 assert.match(e,/WorkspaceOperations\.copyBounded/);assert.match(e,/waitFor\(120,TimeUnit\.SECONDS\)/);assert.match(e,/destroyForcibly\(\)/);
});

test("Headless OpenCode requires bounded terminal evidence before importing output",()=>{
 const core=read("feature/chat/AutonomousCore.kt"), events=read("feature/chat/AutonomousOpenCodeProgress.kt");
 assert.match(core,/events\?\.drain\(stdout,progress,final=true\)/);
 assert.match(core,/if\(events!=null&&!events\.complete\(\)\)throw if\(observeHermes\)HermesOutcomeUnverified\(\) else OpenCodeOutcomeUnverified\(\)/);
 assert.match(core,/catch\(e:AgentOutcomeUnverified\)\{outcome="unknown"/);
 assert.match(events,/terminal&&!fatal&&pending\.isEmpty\(\)&&approvalNonce\.isEmpty\(\)/);
 assert.match(events,/pending\[call\]=key/);
 assert.match(events,/EngineeringRoutePolicy\.completedOpenCodeStep\(reason\)/);
});

test("Main Chat and Code share finite Hermes stream arguments and verified receipt contract",()=>{
 const core=read("feature/chat/AutonomousCore.kt"), events=read("feature/chat/AutonomousOpenCodeProgress.kt"), policy=read("feature/chat/EngineeringRoutePolicy.kt");
 assert.match(core,/EngineeringRoutePolicy\.hermesStreamArgs\(folder\.absolutePath\)/);
 assert.match(core,/environment\(\)\.remove\("AKSARA_NATIVE_APPROVAL"\)/);
 assert.match(core,/running\.outputStream\.use\{if\(observeHermes\)it\.write/);
 assert.match(events,/hermesResultSeen\|\|identity\?\.accepts\(session\)!=true/);
 assert.match(events,/EngineeringRoutePolicy\.completedHermesResult\(j\.opt\("exit_code"\)\)/);
 assert.match(policy,/exitCode is Int&&exitCode==0/);
});

test("Main Chat and Code share dispatch identity and refuse unrelated bridge receipts",()=>{
 const events=read("feature/chat/AutonomousOpenCodeProgress.kt"), policy=read("feature/chat/EngineeringRoutePolicy.kt");
 assert.match(events,/EngineeringReceiptIdentity\(it,expectedSession\)/);
 assert.match(policy,/fun accepts\(sessionId:String\):Boolean=!invalid&&session\.isNotEmpty\(\)&&admission\.isNotEmpty\(\)&&sessionId==session/);
});

test("Cortex finite OpenCode uses private bridge identity without implicit approval",()=>{
 const core=read("feature/chat/AutonomousCore.kt"),events=read("feature/chat/AutonomousOpenCodeProgress.kt");
 assert.match(core,/environment\(\)\["AKSARA_NATIVE_FINITE"\]="1"/);
 assert.match(core,/AutonomousOpenCodeProgress\(hermesJob,openCodeJob,interactive=approve!=null\)/);
 assert.match(events,/identity\?\.accepts\(job,session,admission\)!=true/);
 assert.match(events,/cortex_opencode_permission_required/);
});
