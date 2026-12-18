const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const read=p=>fs.readFileSync(path.join(__dirname,"..",p),"utf8");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
test("negotiated native status frames reflect actual operation boundaries",()=>{
 const gateway=read("gateway/netlify/functions/aksara-native-chat.js");
 assert.match(gateway,/nativeLifecycleEvents===true/);
 assert.match(gateway,/reportStage\("semantic_intent"\);\s*intentDecision=await resolveIntent/);
 assert.match(gateway,/reportStage\("provider_connecting"\);\s*try/);
 assert.match(read("gateway/netlify/functions/aksara-native-stream.mjs"),/onStage:phase=>emit\(\{type:"stage",phase\}\)/);
 const transport=read(main+"feature/chat/ChatInferenceTransport.kt");
 assert.match(transport,/incoming is ChatEvent.Stage/);
 assert.match(transport,/if\(!sawFirstDelta&&finishedEvent==null\)/);
 assert.match(transport,/responsePhase = "streaming",lastFirstTokenMs=elapsedMs\(\)/);
});
test("scoped UI fixes preserve connector registrations and global typography",()=>{
 const catalog=read(main+"core/mcp/McpConnectorCatalog.kt");
 assert.match(catalog,/offeredGoogleEntries get\(\) = googleEntries.filterNot/);
 for(const id of ["drive","tasks","chat","contacts"])assert.match(catalog,new RegExp("connector-"+id));
 assert.match(read(main+"feature/chat/AksaraConnectorsDialog.kt"),/offeredGoogleEntries.forEach/);
 assert.match(read(main+"feature/chat/AdaptiveMenuContent.kt"),/weight=AksaraTypeRole.STATUS.weight,color=statusColour/);
 assert.match(read(main+"feature/chat/PersonalProviderContent.kt"),/color=aiModelStatusInk\(thinkingModeLabel\(state.mode\)\)/);
});

test("physical verification hotfix preserves manual Sara and data/voice boundaries",()=>{
 const owner=read(main+"feature/chat/SaraCharacterOwner.kt");
 const free=owner.split("val free=")[1].split("\n")[0];
 assert.match(free,/anchorInteractionEnabled/);
 assert.doesNotMatch(free,/\bmotion\b|idleBlocked|anchorTap/);
 assert.match(owner,/detectDragGesturesAfterLongPress/);
 const crypto=read(main+"feature/today/TodayDetailWindows.kt");
 assert.ok(crypto.indexOf('Cached prices')<crypto.indexOf('private fun CryptoDetail('));
 assert.equal((crypto.match(/Cached prices/g)||[]).length,1);
 const voice=read(main+"feature/chat/VoiceModelsContent.kt");
 assert.doesNotMatch(voice.split("fun VoiceSpeechDiagnostics")[0],/SpeechModelReadiness\.query|AksaraText\(c\.tier/);
 assert.match(voice,/SpeechModelReadiness\.query\(app,"en-US"\)/);
 assert.match(read(main+"feature/chat/LocalConversationTranslation.kt"),/if\(listen.activeId=="translation"\)"stop" else "audio-play"/);
 const screen=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
 assert.match(screen,/cortexTelemetryInk\(metrics\?\.memory,metrics\?\.lowMemory==true\)/);
 assert.match(screen,/Your Engineering Workspace/);
});

test("Live Execution uses shared clock and real owner scheduling, not synthetic waiting",()=>{
 const live=read(main+"feature/chat/LiveExecution.kt");
 const card=live.slice(live.indexOf("fun LiveExecutionCard("),live.indexOf("fun LiveExecutionFeedback("));
 const owner=read(main+"feature/chat/ChatViewModel.kt");
 const island=read(main+"feature/chat/AksaraWorkspaceNavigation.kt");
 assert.match(card,/workspaceElapsedTimer\(state.operationStartedElapsedMs,state.busy,clockNow\)/);
 assert.match(island,/workspaceElapsedTimer\(display.startedAtElapsedMs,active,clockNow\)/);
 assert.doesNotMatch(card,/Strategy:|Effort:/);
 assert.match(live,/"", "idle"->null/);
 assert.match(owner,/pendingOwnerSynthesis!=null&&activeRequestId==requestId.*dreamingExecutionStatus="queued"/);
 assert.match(owner,/contextMaintenance\.prepareDeferredMemory\(archive,/);
 assert.match(owner,/if\(state\.value\.busy\|\|archiveMutation\|\|requestJob\?\.isActive==true\)return@launch/);
 assert.doesNotMatch(owner,/contextMaintenance\.synthesizeOwnerFact\(synthesisInput/);
 assert.match(owner,/busy=false,responsePhase="idle",executionTools=emptyMap\(\),executionToolNames=emptyMap\(\),dreamingExecutionStatus=null/);
 const modal=island.slice(island.indexOf("fun WorkspaceExecutionDialog("),island.indexOf("fun WorkspaceStopControl("));
 assert.ok(modal.indexOf("LiveExecutionDreamingRow(chat)")>modal.indexOf("operations.filterNot"));
 assert.match(live,/fun LiveExecutionDreamingRow\(state:ChatState\)/);
 const inspector=read(main+"feature/chat/NativeRequestTrace.kt");
 assert.match(inspector,/label\("Effort","Usaha"\) to effort/);
 assert.match(inspector,/label\("Strategy","Strategi"\) to reasoning/);
});
