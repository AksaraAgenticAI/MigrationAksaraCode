const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const read=p=>fs.readFileSync(path.join(__dirname,"..",p),"utf8");
const main="android-native/app/src/main/java/my/aksara/nativeapp/";
test("negotiated native status frames reflect actual operation boundaries",()=>{
 const gateway=read("gateway/netlify/functions/aksara-native-chat.js");
 assert.match(gateway,/nativeLifecycleEvents===true/);
 assert.match(gateway,/reportStage\("semantic_intent"\);\s*intentDecision=await resolveIntent/);
 assert.match(gateway,/reportStage\("provider_connecting"\);\s*try/);
 assert.match(read("gateway/netlify/functions/aksara-native-stream.mjs"),/onStage:phase=>\{[^\n]*emit\(\{type:"stage",phase\}\)/);
 const transport=read(main+"feature/chat/ChatInferenceTransport.kt");
 assert.match(transport,/incoming is ChatEvent.Stage/);
 assert.match(transport,/if\(!sawFirstDelta&&finishedEvent==null\)/);
 // Correlated transport diagnostics are metadata, not a synthetic execution stage.
 assert.match(transport,/if\(incoming.audit.isNotEmpty\(\)\)mutable.update\{state->state.copy\(nativeTrace=/);
 assert.match(transport,/if\(!sawFirstDelta&&finishedEvent==null\)\{\s*if\(incoming.phase.isNotEmpty\(\)\)mutable.update/);
 assert.match(transport,/responsePhase = "streaming",lastFirstTokenMs=elapsedMs\(\)/);
});
test("scoped UI fixes preserve connector registrations and global typography",()=>{
 const catalog=read(main+"core/mcp/McpConnectorCatalog.kt");
 for(const id of ["github","netlify","sentry","notion"])assert.match(catalog,new RegExp("connector-"+id));
 assert.match(read(main+"feature/chat/AksaraConnectorsDialog.kt"),/McpConnectorCatalog\.entries\.chunked/);
 assert.match(read(main+"feature/chat/AdaptiveMenuContent.kt"),/uiStatusLabel\(status\),aiModelStatusInk\(status\)/);
 assert.match(read(main+"feature/chat/AdaptiveMenuContent.kt"),/if\(id==AdaptiveMenuRoutes\.THINKING\)thinkingModeLabel\(state\.mode\) else detail/);
});

test("physical verification hotfix preserves data/voice boundaries",()=>{
 // Old prices are named as old, with their time, where they are read.
 assert.match(read(main+"feature/crypto/CryptoExperience.kt"),/staleSince\?\.let\{AksaraText\(uiLabel\("Prices from "/);
 const voice=read(main+"feature/chat/VoiceModelsContent.kt");
 assert.doesNotMatch(voice.split("fun VoiceSpeechDiagnostics")[0],/SpeechModelReadiness\.query|AksaraText\(c\.tier/);
 assert.match(voice,/SpeechModelReadiness\.query\(app,"en-US"\)/);
 assert.match(read(main+"feature/chat/LocalConversationTranslation.kt"),/if\(listen.activeId=="translation"\)"stop" else "audio-play"/);
 const screen=require("./lib/ui-source.cjs").cortexWorkspace();
 assert.doesNotMatch(screen,/cortexTelemetryInk|cortexTelemetryLevel/);
 assert.match(screen,/"Ubuntu 26\.04 ARM64 · Native ELF Loader"/);
});

test("Live Execution uses shared clock and real owner scheduling, not synthetic waiting",()=>{
 const live=read(main+"feature/chat/LiveExecution.kt");
 const card=live.slice(live.indexOf("fun ExecutionStepList("),live.indexOf("fun LiveExecutionDreamingRow("));
 const owner=read(main+"feature/chat/ChatViewModel.kt");
 const island=read(main+"feature/chat/AksaraWorkspaceNavigation.kt");
 // Steps are measured on the same monotonic clock and recorded from the published state, never scripted.
 assert.match(card,/ExecutionStepList\(state\.executionSteps,active=true,clockNow=clockNow\)/);
 assert.match(card,/clockNow:\(\)->Long=\{AksaraMonotonicClock\.nowMillis\(\)\}/);
 assert.match(owner,/mutable:MutableStateFlow<ChatState> = ChatStateFlow\(MutableStateFlow\(ChatState\(/);
 assert.match(island,/workspaceElapsedTimer\(display.startedAtElapsedMs,active,clockNow\)/);
 assert.doesNotMatch(card,/Strategy:|Effort:/);
 assert.match(live,/"", "idle"->null/);
 assert.match(owner,/capture\.synthesis!=null&&turn\.isCurrent.*dreamingExecutionStatus="queued"/);
 assert.match(owner,/contextMaintenance\.prepareDeferredMemory\(archive,/);
 assert.match(owner,/if\(state\.value\.busy\|\|archiveMutation\|\|requestJob\?\.isActive==true\)return@launch/);
 assert.doesNotMatch(owner,/contextMaintenance\.synthesizeOwnerFact\(synthesisInput/);
 assert.match(owner,/busy=false,responsePhase="idle",executionTools=emptyMap\(\),executionToolNames=emptyMap\(\),dreamingExecutionStatus=null/);
 const modal=island.slice(island.indexOf("fun WorkspaceIslandDetails("),island.indexOf("fun WorkspaceStopControl("));
 assert.ok(modal.indexOf("LiveExecutionDreamingRow(busy)")>modal.indexOf("operations.filterNot"));
 assert.match(live,/fun LiveExecutionDreamingRow\(state:ChatState\)/);
 const inspector=read(main+"feature/chat/NativeRequestTrace.kt");
 assert.match(inspector,/label\("Effort","Usaha"\) to effort/);
 assert.match(inspector,/label\("Strategy","Strategi"\) to reasoning/);
});
