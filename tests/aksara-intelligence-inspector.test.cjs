"use strict";
// Settings names, status-free navigation rows and the one Intelligence Inspector.
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path");
const app=path.join(__dirname,"../android-native/app/src"),chat="main/java/my/aksara/nativeapp/feature/chat/",cortex="cortex/java/my/aksara/nativeapp/core/linux/";
const read=p=>fs.readFileSync(path.join(app,p),"utf8");
const between=(s,from,to)=>{const i=s.indexOf(from),j=s.indexOf(to,i+from.length);assert.ok(i>=0&&j>i,from+" … "+to);return s.slice(i,j);};
const settings=read(chat+"AksaraSettings.kt"),overlay=read(chat+"AksaraOverlay.kt"),inspector=read(chat+"AksaraIntelligenceInspector.kt");
const directory=between(settings,"} else if(expanded.isBlank()) {","when(expanded) {");
const sources=()=>["main","cortex"].flatMap(set=>fs.readdirSync(path.join(app,set,"java"),{recursive:true}).filter(f=>f.endsWith(".kt")).map(f=>read(set+"/java/"+f)));

test("only message Details opens the inspector",()=>{
 // Settings holds settings; tools and other screens have their own way in.
 for(const elsewhere of ["Intelligence Inspector","Cortex","Shared Workspace"])assert.ok(!directory.includes('"'+elsewhere+'"'),elsewhere);
 assert.match(read(chat+"AttachmentsPopover.kt"),/"SharedWorkspace" -> onSharedWorkspace\(\)/);
 assert.match(read(chat+"AksaraScreen.kt"),/onSharedWorkspace=\{open\("explorer"\)\}/);
 assert.match(overlay,/"response-details" -> AksaraIntelligenceInspector\(state,selectedAnswer\)/);
 assert.match(read(chat+"AksaraScreen.kt"),/selectedResponseId=message\.id\s*open\("response-details"\)/);
 const all=sources();
 assert.equal(all.filter(s=>/fun ColumnScope\.AksaraIntelligenceInspector\(/.test(s)).length,1);
 for(const gone of ["Evaluation & Benchmark","evaluationPage","AksaraEvaluationBenchmark","Native Intelligence Inspector"])assert.ok(!all.some(s=>s.includes(gone)),gone);
});

test("the three sections say what they describe and keep their state",()=>{
 assert.match(inspector,/INSPECTOR\("Inspector"\),EVALUATION\("Evaluation"\),BENCHMARK\("Benchmark"\)/);
 assert.match(inspector,/AksaraGlobalSelector\(InspectorSection\.entries/);
 assert.match(inspector,/var section by rememberSaveable\{mutableStateOf\(InspectorSection\.INSPECTOR\)\}/);
 assert.match(inspector,/InspectorSection\.entries\.associateWith\{rememberScrollState\(\)\}/);
 assert.match(inspector,/uiLabel\("Whole app","Seluruh aplikasi"\)/);
 assert.match(inspector,/uiLabel\("This message","Mesej ini"\)/);
 assert.match(inspector,/uiLabel\("No message selected\./);
 // The page scrolls below the selector, so its host must not add a second scroll around it.
 assert.doesNotMatch(overlay,/enabled=kind in setOf\([^)]*"response-details"/);
});

test("opening or changing section only reads what was recorded",()=>{
 const code=inspector.replace(/\/\*[\s\S]*?\*\//g,"");
 assert.doesNotMatch(code,/LaunchedEffect|SideEffect|DisposableEffect|rememberCoroutineScope|launch\s*[({]|suspend|ChatApi|BackendRoutes|onRefresh|onAsk|\.run\(|benchmarkReport\(|\.compare\(|NativeLearningQuality|localChecks/);
 assert.deepEqual([...new Set(code.match(/Native(?:ThinkingBenchmark|QualityFeedback)\(context\)\.\w+\(/g))].sort(),["NativeQualityFeedback(context).rows(","NativeThinkingBenchmark(context).rows("]);
 assert.match(code,/\{label->section=InspectorSection\.entries\.first\{it\.label==label\}\}/);
 // The explicit owner commands remain the only way to start one.
 const commands=read(chat+"ChatOwnerCommands.kt");
 for(const command of ["benchmark thinking","benchmark model"])assert.ok(commands.includes('question.equals("'+command+'", true)'),command);
 assert.equal(sources().filter(s=>/NativeThinkingBenchmark\([^)]*\)\.run\(/.test(s)).length,1);
});

test("every former inspection, evaluation and benchmark value is still reachable",()=>{
 const message=between(inspector,"fun InspectedMessage(","private fun notMeasured()");
 for(const field of ["Role","Timestamp","Provider","Model","Research Status","Source Level","Tools Used","Routing Mode","Thinking Target","First Token","Duration","Fallback","Response state",
  "Echoed context markers (not external evidence)","Routing eligibility","Intent preflight","Gateway routing","Input tokens","Output tokens","Total tokens","Reasoning tokens","Cached input tokens"])
  assert.ok(message.includes('uiLabel("'+field+'"'),field);
 const evaluation=between(inspector,"fun EvaluationContent(","fun BenchmarkContent(");
 for(const value of ["lastProvider","lastModel","lastEvidenceLevel","healthRoundTripMs","lastRequestMs","lastFirstTokenMs","completedRequests","failedRequests","nativeTrace?.rows(",
  "memoryEnabled","lastRetrievalMs","lastSemanticMatches","lastGraphMatches","memoryNotes","lastDocumentChunks","lastDocumentSelectedChunks","lastDocumentRetrievalMs"])
  assert.ok(evaluation.includes("state."+value),value);
 assert.match(evaluation,/feedbackRows\.size[\s\S]*feedbackRows\.count\{it\.good\}/);
 const benchmark=inspector.slice(inspector.indexOf("fun BenchmarkContent("));
 for(const value of ["rows.size","it.status==\"LULUS\"","latencyPercentile(latencies,.50)","latencyPercentile(latencies,.95)","rows.takeLast(4)","local.modelName","llama.cpp","local.status","local.availableRamMiB",
  "local.modelLoadPssDeltaMiB","local.peakSampledPssMiB","local.loadingMs","local.prefillMs","local.firstTokenMs","local.generationMs","local.contextTokens","local.promptTokens","local.outputTokens",
  "local.thermal","Debug.getPss()","NativeResourceGovernor.allowExtraWork(context)"])assert.ok(benchmark.includes(value),value);
});

test("Audio and Chat are the names in both languages while stored section ids stay valid",()=>{
 assert.match(directory,/AksaraSettingsRow\("Audio","headphones",\{notice="";expanded="Voice & Audio"\}/);
 assert.match(directory,/AksaraSettingsRow\("Chat","chat-module",\{notice="";expanded="Chat & Lampiran"\}/);
 assert.match(settings,/"Voice & Audio"->"Audio"/);
 assert.match(settings,/"Chat & Lampiran"->"Chat"/);
 assert.match(settings,/"Dreaming Memory"->MemoryPages\.title\(memoryPage\)/);
 for(const old of ["Suara & Audio","Chat & Attachments"])assert.ok(!sources().some(s=>s.includes(old)),old);
 // Sessions returns to the Chat page through the unchanged id; a saved state restores the same page.
 assert.ok(read(chat+"AksaraScreen.kt").includes('"settings:Chat & Lampiran"'));
 for(const id of ["Chat & Lampiran","Voice & Audio"])assert.ok(settings.includes('"'+id+'" -> {'),id);
});

test("Settings navigation rows carry no status and the detail pages do",()=>{
 const row=read(chat+"ReactiveControls.kt"),account=read(chat+"AksaraLocalAccount.kt"),customize=read(chat+"AksaraCustomize.kt");
 assert.doesNotMatch(directory,/value=|uiStatusLabel|showStatus/);
 assert.doesNotMatch(row,/fun AdaptiveEntryRow/);
 const models=read(chat+"AdaptiveMenuContent.kt");
 assert.doesNotMatch(models.slice(models.indexOf("fun AdaptiveMenuContent"),models.indexOf("internal fun ProviderRow")),/ProviderConnectionStatus|stateDescription/);
 // Owner, 26 December: the first card of Settings shows whose Aksara it is, and nothing else about the account.
 assert.doesNotMatch(account.slice(account.indexOf("fun AksaraAccountCard")),/value=|Status/);
 assert.match(between(account,"fun LocalAccountSettings","fun AksaraAccountCard"),/AksaraText\(account\.name/);
 const provider=read(chat+"ProviderHealthContent.kt");
 // Owner, 28 December: each provider says its own status, and no line above them repeats it.
 assert.match(provider,/ProviderRow\(label,listOf\(providerAccessLabel\(id\),providerHealthLabel\(normalized\)\)/);
 for(const page of ["themes","language","wallpaper"])assert.match(customize,new RegExp('AksaraSettingsRow\\(AksaraCustomizeTitle\\("'+page+'"\\),"\\w+",\\{onPage\\("'+page+'"\\)\\}\\)\\n'),page);
 for(const chosen of ['ThemeCard(id,title,appearance.theme==id,','AksaraSettingsChoice("English","language",appearance.language=="en",'])assert.ok(customize.includes(chosen),chosen);
 assert.match(customize,/WallpaperCard\(id,title,appearance\.wallpaper==id/);
 for(const title of ["Keyboard","System Monitor"])assert.ok(directory.includes('AksaraSettingsRow("'+title+'"'),title);
 for(const title of ["Ubuntu","OpenCode"])assert.ok(!directory.includes('AksaraSettingsRow("'+title+'"'),title);
 assert.doesNotMatch(directory,/value=|Status|arrow|chevron/i);
 assert.match(settings,/GlobalCortexKeyboardSettings\(\)/);
 assert.match(settings,/CortexMonitorSettings\(CortexSessionOwner\.peek\(\)\)/);
});
