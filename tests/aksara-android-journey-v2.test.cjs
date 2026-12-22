"use strict";
const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const jsonPath = path.join(__dirname, "../android-native/app/src/main/assets/journey.json");
const vmPath = path.join(__dirname, "../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt");
const chapterQuestions = [
  "Siapa sebenarnya kau?",
  "Siapa di sebalik Aksara?",
  "Kenapa semuanya dalam satu aplikasi?",
  "Apa sebenarnya kau boleh buat?",
  "Kenapa kau guna banyak model AI?",
  "BYOK dan Hybrid AI tu apa?",
  "Macam mana sambungan ChatGPT berfungsi?",
  "Apa gunanya Free Fallback?",
  "Boleh kau jawab tanpa Internet?",
  "Apa beza tiga Thinking Mode?",
  "Macam mana kau ingat konteks chat?",
  "Apa yang kau simpan dalam Memory?",
  "Dreaming Memory tu macam mana?",
  "Apa itu Knowledge Graph dan embedding?",
  "Boleh aku kawal apa yang kau ingat?",
  "Apa sebenarnya Cortex?",
  "Apa beza Chat dengan Code?",
  "OpenCode dan Hermes Agent tu apa?",
  "Ubuntu dalam telefon boleh buat apa?",
  "Macam mana kau buat kerja coding?",
  "Apa itu Native System Bridge?",
  "Skill, MCP dan Connector beza apa?",
  "Macam mana kau guna web dan dokumen?",
  "Boleh kau buat gambar, video dan media?",
  "Macam mana aku tahu kerja dah selesai?",
  "Apa beza Microphone dan Voice Chat?",
  "Siapa yang menjawab bila aku guna Voice Chat?",
  "Kenapa design kau macam ni?",
  "Kenapa ada puisi dan falsafah dalam aplikasi AI?",
  "Ke mana kau akan pergi selepas ini?"
];
const creator = "Shaiful Ridhwan. Dia meminati teknologi, sains, psikologi dan agama purba. Dalam dunia falsafah pula, dia lebih tertarik dengan falsafah Yunani kuno.\n\nDia suka menulis puisi gaya bebas kerana baginya, pemikiran dan perasaan tak perlu terikat dengan rima, ritma atau struktur tertentu.\n\nMinatnya terhadap puisi dan coding membuatkan aku menggelarkan dia **The Coder Poet**.\n\nJadi jangan pelik kalau sekejap aku bercakap tentang Socrates, sekejap lagi pasal Linux. Aku pun ikut kepala dia. 😂";
test("Beyond the Code has exactly 30 distinct chapters from one asset shared by both Android variants",()=>{
 const main=JSON.parse(fs.readFileSync(jsonPath,"utf8"));
 const cortex=path.join(__dirname,"../android-native/app/src/cortex/assets/cortex-journey.json");
 for(const rows of [main]){
  assert.equal(rows.length,30);
  assert.deepEqual(rows.map(row=>row.question),chapterQuestions);
  assert.equal(new Set(rows.map(row=>row.question.toLowerCase())).size,30);
  assert.equal(rows[1].answer,creator);
  assert.match(rows[0].answer,/Android native/);
  assert.doesNotMatch(JSON.stringify(rows.filter((_,i)=>i!==1)),/Shaiful Ridhwan|The Coder Poet/);
  assert.doesNotMatch(JSON.stringify(rows),/Aksara A\.I|laluan inferens|enjin inferens/i);
  for(const row of rows){assert.ok(row.answer.length>100,row.question);assert.ok(row.answer.includes("\n\n"),row.question);}
  for(const term of ["Native ELF Loader","E5-Small","Knowledge Graph","Android Keystore","Gemini Live","OpenCode","Hermes Agent","Forge","Memory Summary","MCP"])assert.ok(JSON.stringify(rows).includes(term),term);
 }
 assert.ok(!fs.existsSync(cortex),"a second copy can only drift");
 // Chapters describe the current product: retired or superseded claims must not return.
 assert.doesNotMatch(JSON.stringify(main),/Qwen|Play Station|Tiga slot|Skill Plugins/);
 assert.match(main[23].answer,/pemain muzik, radio dan editor video[^.]*\. Ketiga-tiganya dah dilepaskan/);
 assert.match(main[15].answer,/satu bahagian daripada aku, bukan keseluruhan aku/);
});
test("Journey navigation respects the chapter boundary and separate libraries",()=>{
 const vm=fs.readFileSync(vmPath,"utf8");
 const catalog=fs.readFileSync(path.join(path.dirname(vmPath),"LocalJourneyCatalog.kt"),"utf8");
 assert.doesNotMatch(vm,/nextJourney|fun journey\(|LocalJourneyMatcher|LocalKnowledgeEngine/);
 assert.match(catalog,/if\(i<30\)"identity" else "legacy"/);
 assert.match(catalog,/assets\.open\("journey\.json"\)/);
 assert.match(catalog,/loadIdentityJourneys\(context\)\.toMutableList\(\)/);
});
test("Main Chat keeps gateway watchdogs and direct stream inactivity distinct",()=>{
 const vm=fs.readFileSync(vmPath,"utf8");
 const api=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/core/network/ChatApi.kt"),"utf8");
 assert.match(vm,/groupSessions\(current\.archive, current\.sessionStarts\)\.maxByOrNull/);
 assert.doesNotMatch(vm,/messages\s*=\s*it\.archive/);
 const transport=fs.readFileSync(path.join(path.dirname(vmPath),"ChatInferenceTransport.kt"),"utf8");
 assert.match(vm,/inferenceTransport\.collect\(api, nativeBridge, payload/);
 // A direct turn may stream for longer than the gateway watchdog; its sockets bound inactivity instead.
 assert.match(transport,/if\(hasPersonalSession&&!collaborate\|\|!hasPersonalSession&&api\.usesPublicInference\(\)\)events\.collect\{deferOrConsume\(it\)\}\s*else withTimeout\(if\(hasPersonalSession\)ChatTransportBudget\.DIRECT_COLLECTION_TIMEOUT_MS else ChatTransportBudget\.COLLECTION_TIMEOUT_MS\)\{\s*events\.collect \{ deferOrConsume\(it\) \}/);
 const core=path.join(path.dirname(vmPath),"../../core/network");
 const personal=fs.readFileSync(path.join(core,"PersonalInferenceSession.kt"),"utf8");
 const plan=fs.readFileSync(path.join(core,"ChatGptPlanTrial.kt"),"utf8");
 assert.match(personal,/readTimeout\(165,TimeUnit.SECONDS\)/);
 assert.match(personal,/streamClient=client\.newBuilder\(\)\.callTimeout\(0,TimeUnit.SECONDS\)/);
 assert.match(personal,/val call=streamClient\.newCall\(request\)/);
 assert.match(personal,/val call=\(if\(longInference\)inferenceClient else client\)\.newCall\(request\)/);
 assert.match(plan,/readTimeout\(120,TimeUnit.SECONDS\)/);
 assert.match(plan,/streamHttp=http\.newBuilder\(\)\.callTimeout\(0,TimeUnit.SECONDS\)/);
 assert.match(plan,/val call=\(if\(inference\)streamHttp else http\)\.newCall\(request\)/);
 assert.match(api,/DIRECT_INFERENCE_TIMEOUT_SECONDS = 35L \* 60L/);
 assert.match(api,/DIRECT_COLLECTION_TIMEOUT_MS = \(DIRECT_INFERENCE_TIMEOUT_SECONDS \+ 20L\) \* 1000L/);
 assert.match(api,/callTimeout\(ChatTransportBudget\.CALL_TIMEOUT_SECONDS, TimeUnit\.SECONDS\)/);
 assert.match(api,/COLLECTION_TIMEOUT_MS = \(CALL_TIMEOUT_SECONDS \+ 20L\) \* 1000L/);
});


test("locked minimal UI retains functionality without obsolete overview and settings entries",()=>{
  const base=path.join(__dirname,"../android-native/app/src");
  const readUi=(file)=>fs.readFileSync(path.join(base,file),"utf8");
  const chat="main/java/my/aksara/nativeapp/feature/chat/";
  const provider=readUi(chat+"ProviderHealthContent.kt");
  const overview=provider.split('if(expandedId.isBlank()){')[1].split('}else{')[0];
  assert.doesNotMatch(overview,/AdaptiveNeuralOverview\(state,/);
  assert.doesNotMatch(overview,/OpenCode · Hermes Agent|Installed|Ujian langsung dihadkan/);
  assert.match(overview,/ProviderConnectionStatus\.expected\.forEach/);
   assert.doesNotMatch(overview,/providerDisplayOrder\.chunked\(2\)/);
  assert.doesNotMatch(overview,/"kilo"|"ai_horde"/);
  const brandIcons=readUi(chat+"ProviderBrandIcon.kt");
  assert.match(provider,/ProviderBrandIcon\(expandedId,Modifier\.size\(ProviderListIconSize\)/);
  assert.match(readUi(chat+"AdaptiveProviderGlyph.kt"),/ProviderBrandIcon\(id,Modifier\.align\(Alignment\.Center\)\.size\(ProviderListIconSize\)/);
  const appGradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
  const artwork=readUi("main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt");
  for(const [id,asset] of Object.entries({gemini:"gemini",groq:"groq",workers_ai:"workers-ai",openrouter:"openrouter",sealion:"sealion",crowllm:"crowllm",apisfreellm:"apisfreellm",ai_horde:"ai-horde",nararouter:"nararouter"})){
    assert.ok(brandIcons.includes('"'+id+'" to "'+asset+'"'));
    assert.ok(artwork.includes('"'+asset+'" to R.drawable.humanistic_'+asset.replace(/-/g,"_")));
  }
  const identity=readUi(chat+"ProviderIdentity.kt");
  assert.match(identity,/"nararouter" to ProviderVisual\("nararouter", "Nara Router", "nararouter"\)/);
  assert.match(readUi(chat+"ProviderConnectionStatus.kt"),/listOf\("nararouter", "openrouter", "groq", "gemini", "sealion", "workers_ai", "crowllm", "apisfreellm",\s*"llmfaucet", "kilo", "ai_horde", "ovhcloud", "blockrun"\)/);
  assert.match(appGradle,/bundleHumanisticArtwork/);
  assert.match(appGradle,/res\.srcDir\(humanisticArtworkOutput\)/);
  assert.doesNotMatch(appGradle,/bundleProviderFavicons/);
  assert.doesNotMatch(brandIcons,/HttpURLConnection|URL\(/);
  assert.match(brandIcons,/AksaraIcon\(ProviderIdentity\.of\(id\)\?\.icon \?\: "network", modifier, fallbackColor, navigationInk = navigationInk\)/);

  // Agent runtimes are managed in Cortex, not in the AI Models directory.
  assert.doesNotMatch(provider,/opencode|hermes/i);
  assert.match(provider,/onRefresh,Modifier.fillMaxWidth\(\)/);
  const settings=readUi(chat+"AksaraSettings.kt");
  assert.doesNotMatch(settings,/intelligencePage|intelligenceDetail|SettingsGroup\("Aksara Intelligence"/);
  assert.doesNotMatch(settings,/AksaraSettingsRow\(uiLabel\("Aksara Skills"|AksaraSettingsRow\(uiLabel\("Aksara Memory"|AksaraSettingsRow\(uiLabel\("Aksara Engineering"/);
  assert.doesNotMatch(settings,/AksaraSkillContent\(state\)/);
  assert.match(settings,/AksaraMemoryContent\(state,onMemory\)/);
  assert.match(settings,/MemoryNavigationRow\(uiLabel\("Session","Sesi"\),onSessions,enabled=canEdit\)/);
  const search=readUi(chat+"AksaraSearchHub.kt");
  assert.doesNotMatch(search,/Aksara Skills|Aksara Memory|Aksara Engineering|Manage Memory & Session|Buka tetapan Memori dan Privasi/);
  assert.match(search,/initialManagement:Boolean=false/);
  assert.match(search,/uiLabel\("Session","Sesi"\)/);
  const overlay=readUi(chat+"AksaraOverlay.kt");
  assert.match(overlay,/kind=="memory-session-manager"/);
  assert.match(overlay,/initialManagement=kind=="memory-session-manager"/);
  assert.match(settings,/JSON eksport ialah teks biasa/);
  const voice=readUi("main/java/my/aksara/nativeapp/feature/voice/VoiceScreen.kt");
  assert.doesNotMatch(voice,/AksaraText\("MIC ·|AksaraText\("SUARA ·|AksaraButton\("Pilih"/);
  assert.match(voice,/AksaraGlobalSelector\(labels,selected,vertical=true\)/);
  assert.match(voice,/onAudioRoute\(devices.firstOrNull\{it.first==choice\}\?\.second\)/);
  assert.match(voice,/ThinkingModeSelector\(mode,onMode=onMode\)/);
  assert.match(voice,/AksaraDialogHeader\(/);
  assert.match(voice,/onBack=\{voiceDialog=null\}/);
  assert.match(voice,/var voiceDialog by remember/);
  assert.doesNotMatch(voice,/var (modePicker|stylePicker|routePicker|captionEditor) by remember/);
  assert.doesNotMatch(voice,/AksaraButton\("×",\{modePicker=false\}/);
  const cortex=readUi("cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
  assert.doesNotMatch(cortex,/Interactive PTY \/ IME|CPU aplikasi Aksara sahaja/);
  // Presence without a run is Not Tested, never a pass (CortexDoctorHealth).
  assert.match(cortex,/CortexDoctorHealth\.Status\.NOT_TESTED\.label/);
  assert.doesNotMatch(cortex,/CortexTriNode\(slot,health/);
  const agent=readUi("cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt");
  assert.doesNotMatch(agent,/Tool Results & Test Evidence/);
  assert.match(agent,/s.toolEvidence.forEach/);
  assert.match(agent,/controller.cancel\(slot\)/);
});


test("Main Chat, OpenCode and Hermes bubbles use a fixed 3dp backdrop blur with no IME override",()=>{
 const design=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt"),"utf8");
 const chat=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt"),"utf8");
 const cortex=fs.readFileSync(path.join(__dirname,"../android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt"),"utf8");
 assert.match(design,/val samplesBackdrop = optical \|\| material == LiquidGlassRole\.Bubble/);
 assert.match(design,/val bubbleBlur = 3\.dp/);
 assert.match(design,/material == LiquidGlassRole\.Bubble -> AksaraGlassTokens\.bubbleBlur[\s\S]*?optical && AksaraThemeState\.isDefault -> AksaraGlassTokens\.wallpaperOpticalBlur[\s\S]*?ime -> 2\.dp[\s\S]*?optical -> 6\.dp/);
 assert.doesNotMatch(design,/material == LiquidGlassRole\.Bubble -> 3\.dp/);
 assert.doesNotMatch(cortex,/blur=3\.dp/);
 assert.match(design,/if\(samplesBackdrop\)[\s\S]*?hazeEffect\(haze,effectStyle\)/);
 assert.match(chat,/role=LiquidGlassRole\.Bubble/);
 assert.match(cortex,/role=LiquidGlassRole\.Bubble/);
 assert.match(cortex,/bubbleTint=AksaraUnifiedGlass\.chatBubble/);
 assert.doesNotMatch(cortex,/\.background\(if\(fromUser\)AksaraUnifiedGlass\.userBubble/);
});

test("Shared Brain matches the live Adaptive AI roster and merged P2.5 capabilities",()=>{
 const B=require("../gateway/netlify/functions/aksara-shared-brain");
 const mesh=fs.readFileSync(path.join(__dirname,"../gateway/netlify/functions/aksara-adaptive-mesh.js"),"utf8");
 const all=B.CORE+"\n"+B.SECTIONS.map(x=>x.text).join("\n");
 assert.equal(B.REVISION,20);
 const roster=mesh.match(/CHAT_PROVIDERS=Object\.freeze\(\[([^\]]+)\]\)/);
 assert.ok(roster,"Adaptive AI chat provider registry exists");
 assert.deepEqual([...roster[1].matchAll(/"([^"]+)"/g)].map(x=>x[1]),
  ["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter"]);
 for(const fact of ["Gemini Live","AI Horde","OCR Latin","E5-Small","Knowledge Graph","22 MiB","MCP","Evaluation & Benchmark"])
  assert.ok(all.includes(fact),fact);
 assert.match(all,/Kilo digunakan oleh Adaptive dalam Chat; Hermes dalam Cortex mempunyai laluan Kilo sendiri/);
 // The Chat skill registry was retired; the brain must not advertise it.
 for(const gone of ["100 core playbook","Skill (dahulu Skill Plugins)","Connector (Skill dan MCP)"])assert.ok(!all.includes(gone),gone);
});

test("Gemini Live uses one canonical Android Brain and transport-only voice policy",()=>{
 const assets=path.join(__dirname,"../android-native/app/src/main/assets");
 const script=fs.readFileSync(path.join(__dirname,"../scripts/sync-android-voice-brain.cjs"),"utf8");
 const brain=fs.readFileSync(path.join(assets,"aksara-brain.json"),"utf8");
 const voice=fs.readFileSync(path.join(assets,"voice-adaptive-policy.txt"),"utf8");
 const content=fs.readFileSync(path.join(path.dirname(vmPath),"../voice/VoiceContent.kt"),"utf8");
 assert.match(script,/voice-adaptive-policy/);
 assert.match(brain,/AKSARA SHARED BRAIN V20/);
 assert.match(brain,/Identiti tunggal aplikasi/);
 assert.match(voice,/BATAS VOICE GEMINI LIVE/);
 assert.match(voice,/Jangan dakwa boleh membuka Documents attachment/);
 assert.doesNotMatch(voice,/MOD CAHAYA|MOD GELAP|AKSARA SHARED BRAIN/);
 assert.match(content,/AksaraBrain.load\(context\).core/);
 assert.match(content,/assets.open\("voice-adaptive-policy.txt"\)/);
 assert.doesNotMatch(content,/voice-native-brain-|voice-web-brain-|Mod aktif:/);
 for(const prefix of ["voice-native-brain-","voice-web-brain-"])
  for(const mode of ["cahaya","gelap"])assert.equal(fs.existsSync(path.join(assets,prefix+mode+".txt")),false);

});

test("Ambient library is local, exactly 3000 unique utterances in the locked categories",()=>{
  const file=path.join(__dirname,"../android-native/app/src/main/assets/ambient/sentences-ms.tsv");
  const rows=fs.readFileSync(file,"utf8").trimEnd().split("\n").map(line=>line.split("\t"));
  assert.equal(rows.length,3000);
  assert.ok(rows.every(row=>row.length===6&&row[0]&&row[5]&&["Q","S"].includes(row[4])));
  assert.equal(new Set(rows.map(row=>row[0])).size,3000);
  assert.equal(new Set(rows.map(row=>row[5])).size,3000);
  const canonical=s=>s.toLowerCase().normalize("NFKC").replace(/[^\p{L}\p{N}]+/gu," ").trim();
  assert.equal(new Set(rows.map(row=>canonical(row[5]))).size,3000);
  const allowed={temporal:["time"],weather:["weather"],prayer:["prayer"],calendar:["day"],device:["battery"]};
  assert.ok(rows.every(row=>[...row[5].matchAll(/\{([^}]+)\}/g)].every(m=>(allowed[row[1]]||[]).includes(m[1]))));
  assert.ok(rows.every(row=>(row[5].includes("?")?"Q":"S")===row[4]));
  const counts=Object.fromEntries([...new Set(rows.map(row=>row[1]))].map(category=>[category,rows.filter(row=>row[1]===category).length]));
  assert.deepEqual(counts,{temporal:350,philosophy:300,emotional:300,health:250,creative:250,science:250,weather:200,prayer:200,humour:200,memory:150,continuity:150,calendar:150,session:100,device:100,reflection:50});
});
test("Ambient opens on fresh task entry and never enters the persisted transcript",()=>{
  const src=path.dirname(vmPath);
  const ambient=fs.readFileSync(path.join(src,"AmbientIntelligence.kt"),"utf8");
  const screen=fs.readFileSync(path.join(src,"AksaraScreen.kt"),"utf8");
  const vm=fs.readFileSync(vmPath,"utf8");
  assert.match(ambient,/Application\.ActivityLifecycleCallbacks/);
  assert.match(ambient,/entry\.started\(activity is my\.aksara\.nativeapp\.MainActivity\)/);
  assert.match(ambient,/entry\.destroyed\(activity is my\.aksara\.nativeapp\.MainActivity,activity\.isFinishing,activity\.isChangingConfigurations,activity\.isTaskRoot\)/);
  assert.match(ambient,/if\(main&&finishing&&!changingConfigurations&&taskRoot\)opened=false/);
  assert.match(ambient,/override fun onActivityStopped\(activity:Activity\)\{\}/);
  assert.match(ambient,/AmbientController/);
  assert.match(ambient,/"ambient\/sentences-ms\.tsv"/);
  assert.match(ambient,/"ambient\/sentences-en\.tsv"/);
  assert.match(ambient,/app\.assets\.open\(path\)/);
  assert.match(screen,/AmbientProfile\.derive\(state,ambientUsers\)/);
  assert.match(screen,/val ambientUsers=remember\(state.messages\)\{AmbientProfile.activeUsers\(state.messages\)\}/);
  const island=fs.readFileSync(path.join(src,"AksaraWorkspaceNavigation.kt"),"utf8");
  assert.doesNotMatch(ambient,/ChatApi|api\.post|SessionStore|indexCompletedTurn|rebuildIndex/);
  assert.doesNotMatch(screen,/ambientEnabled=true,ambientOpening=/);
  assert.doesNotMatch(screen,/AksaraChatBubble\(Message\("welcome/);
  assert.doesNotMatch(screen,/AmbientBubbles\(/);
  assert.match(screen,/vm\.ambient\.nextIsland\(ambientEpoch,latestAmbientProfile\)/);
  assert.doesNotMatch(screen,/opening\?\.replyContext\(/);
  const effect=screen.slice(screen.indexOf("val ambientEligible"),screen.indexOf("val motionLifecycle="));
  assert.match(effect,/repeatOnLifecycle\(androidx\.lifecycle\.Lifecycle\.State\.RESUMED\)[\s\S]*vm\.ambient\.nextIsland\(/);
  assert.match(effect,/liveActivity\.isEmpty\(\)/);
  assert.match(effect,/if\(!ambientEligible\)/);
  assert.match(effect,/keyboardOpen/);
  assert.match(ambient,/markIslandDisplayed\(epoch\)/);
  assert.match(screen,/LaunchedEffect\(ambientPresentation\)/);
  assert.match(ambient,/now\+AmbientReadingDuration\.millis\(text\)/);
  assert.match(ambient,/if\(lastDashboardAttempt\?\.let\{elapsed-it<300_000L\}==true\)return\s+lastDashboardAttempt=elapsed\s+try\{withTimeoutOrNull\(25_000L\)\{AmbientContextReader\.refresh\(app\)\}\}/);
  assert.match(effect,/vm\.ambient\.refreshDashboardIfDue\(\)/);
  assert.match(ambient,/private val launchSelection=AmbientLaunchSelection\(\)/);
  assert.match(ambient,/seconds in 1\.\.1800/);
  assert.match(ambient,/rainNext3Hours/);
  assert.match(screen,/LocalWorkspaceAmbient provides ambientIsland/);
  assert.match(island,/LocalWorkspaceAmbient\.current\?\.takeIf\{operations\.isEmpty\(\)\}/);
  assert.match(island,/aksaraBouncyClick\(enabled=interactive\|\|display.label=="Recovery"&&allowInteraction&&recovery!=null\)/);
  assert.match(island,/if\(display.label=="Recovery"&&recovery!=null&&allowInteraction\)/);
  assert.match(vm,/val routeQuestion = question/);
  assert.match(vm,/val user = Message\(UUID\.randomUUID\(\)\.toString\(\), "user", \(displayQuestion\?\.takeIf\{it\.isNotBlank\(\)\}\?:question\)\+note,\s*provider=if\(privateModel!=null\)"aksara_local" else null,model=privateModel,\s*routingMode=requestMode\)/);
  assert.match(vm,/val acceptedAmbient=if\(!localOnly&&!publicOnly/);
  const payload=fs.readFileSync(path.join(src,"ChatInferencePayloadBuilder.kt"),"utf8");
  assert.match(vm,/inferencePayload\.build\([\s\S]*?isolatedContext, acceptedAmbient, inferenceHistory/);
  assert.match(payload,/val ambientReply=if\(!isolatedContext\)acceptedAmbient else ""/);
  assert.match(payload,/ambientReply=ambientReply/);
  assert.match(vm,/ambient\.rememberReply\(user\.id,acceptedAmbient\)/);
  assert.match(vm,/ambient\.replyForRetry\(userId\)/);
  const bridge=fs.readFileSync(path.join(src,"WebBrainBridge.kt"),"utf8");
  assert.match(bridge,/ambientHistory\(recent,ambientReply,/);
  assert.match(bridge,/val boundedHistory=personalContextLimits\?\.let\{limit->[\s\S]*?\}\?:transportHistory/);
  assert.match(bridge,/val serializedHistory = safeHistory\(boundedHistory\)/);
  assert.match(bridge,/\.put\("history", serializedHistory\)/);
  assert.match(bridge,/\.put\("question", WritingWorkflow\.forInference\(question\)\)/);
  assert.match(vm,/ambient\.clearLocal\(\)/);
});

test("Ambient English is a separate catalog and profile never echoes memory text",()=>{
  const file=path.join(__dirname,"../android-native/app/src/main/assets/ambient/sentences-en.tsv");
  const rows=fs.readFileSync(file,"utf8").trimEnd().split("\n").map(line=>line.split("\t"));
  assert.equal(rows.length,100);
  assert.equal(new Set(rows.map(row=>row[5])).size,100);
  assert.equal(new Set(rows.map(row=>row[1])).size,15);
  const profile=fs.readFileSync(path.join(path.dirname(vmPath),"AmbientProfile.kt"),"utf8");
  assert.match(profile,/ContextPolicy\.conceptTokens/);
  assert.match(profile,/if\(!state\.memoryEnabled\)return AmbientProfile\(lang\)/);
  assert.match(profile,/NativeSemanticRetrieval\.isPrivate/);
  assert.doesNotMatch(profile,/ChatApi|api\.post|embed\(/);
});

test("wallpaper modal restores optical material while flat themes retain current blur and tint",()=>{
 const design=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt"),"utf8");
 const modal=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraGlassModal.kt"),"utf8");
 const overlay=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraOverlay.kt"),"utf8");
 assert.match(design,/val modalBlur = 8\.dp/);
 assert.match(design,/material == LiquidGlassRole\.Modal && !AksaraThemeState\.isDefault -> AksaraGlassTokens\.modalBlur[\s\S]*?ime -> 2\.dp/);
 assert.match(design,/LiquidGlassRole\.Modal -> if\(AksaraThemeState\.isDefault\)AksaraGlassTokens\.wallpaperOpticalTint/);
 assert.match(modal,/val blur get\(\) = AksaraGlassTokens\.modalBlur/);
 assert.doesNotMatch(modal,/blur = if\(bottomAligned\)|surfaceTint = if\(bottomAligned/);
 assert.doesNotMatch(overlay,/blur=if\(kind=="voice-permission"\)/);
});


test("owner-only defaults enable context and memory without first-use dialog or vendor priority",()=>{
  const src=path.dirname(vmPath);
  const consent=fs.readFileSync(path.join(src,"AdaptivePoolConsent.kt"),"utf8");
  const vm=fs.readFileSync(vmPath,"utf8");
  const screen=fs.readFileSync(path.join(src,"AksaraScreen.kt"),"utf8");
  const privacy=fs.readFileSync(path.join(src,"AksaraPrivacyDataControl.kt"),"utf8");
  const payload=fs.readFileSync(path.join(src,"ChatInferencePayloadBuilder.kt"),"utf8");
  assert.match(consent,/DEFAULT_ENABLED=true/);
  assert.match(consent,/getBoolean\(KEY,DEFAULT_ENABLED\)/);
  assert.doesNotMatch(vm,/AdaptivePoolConsent\.hasChoice|adaptivePool=true/);
  assert.doesNotMatch(screen,/proposal\.adaptivePool/);
  // The approval is opened by the owner, from a provider page or AI Provider Privacy. No screen raises it.
  const callers=fs.readdirSync(src).filter(name=>name.endsWith(".kt")&&/AdaptivePoolConfirmation\s*[({]/.test(fs.readFileSync(path.join(src,name),"utf8")));
  assert.deepEqual(callers,["AdaptivePoolConsent.kt"]);
  assert.match(consent,/if\(asking\)AdaptivePoolConfirmation\{asking=false\}/);
  for(const place of ["ProviderHealthContent.kt","AksaraPrivacyDataControl.kt"])
    assert.match(fs.readFileSync(path.join(src,place),"utf8"),/AdaptivePoolReview\(/);
  assert.match(privacy,/AksaraCompactSelector\(uiLabel\("Context Sharing","Perkongsian Konteks"\)/);
  assert.match(privacy,/Mode\.AUTOMATIC->uiLabel\("On","Hidup"\)/);
  assert.match(payload,/val ordinaryQuestionOnly=personalRoute==null&&!adaptiveContextAllowed/);
  assert.match(payload,/if\(ordinaryQuestionOnly\)\{[\s\S]*?payload\.put\("memoryNotes",""\)/);
  assert.match(vm,/semanticEnabled&&AdaptivePoolConsent\.allowed/);
});


test("context sharing governs cloud maintenance and device notes do not override neutral admission",()=>{
 const src=path.dirname(vmPath);
 const maintenance=fs.readFileSync(path.join(src,"ChatContextMaintenance.kt"),"utf8");
 const payload=fs.readFileSync(path.join(src,"ChatInferencePayloadBuilder.kt"),"utf8");
 const vm=fs.readFileSync(vmPath,"utf8");
 assert.match(maintenance,/if\(!savedContext\.memoryEnabled\|\|!AdaptivePoolConsent\.allowed\(app\)\|\|!isCurrentRequest\(\)\)return/);
 assert.match(maintenance,/!hasPersonalSession&&AdaptivePoolConsent\.allowed\(app\)&&AksaraReflection\.eligible/);
 assert.doesNotMatch(payload,/payload\.put\("contextFallback",false\)/);
 assert.match(payload,/personalRoute==null&&adaptiveContextAllowed&&!isolatedContext&&\s*savedContext\.memoryEnabled/);
 assert.match(vm,/question\.length in 4\.\.1000&&savedContext\.memoryEnabled/);
});
