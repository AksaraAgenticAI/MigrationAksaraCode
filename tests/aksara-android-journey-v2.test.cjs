"use strict";
const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

const jsonPath = path.join(__dirname, "../android-native/app/src/main/assets/journey.json");
const vmPath = path.join(__dirname, "../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt");
const chapterQuestions = [
  "Siapa Aku?",
  "Apa Boleh Aksara Buat?",
  "Apa Matlamat Aksara?",
  "Apa Itu BYOK?",
  "Apa Itu Hybrid AI?",
  "Apa Itu Camera Vision?",
  "Apa Itu Aksara Browser?",
  "Apa Itu Aksara Media Suite?",
  "Apa Itu Skill Plugins?",
  "Apa Prinsip Pembangunan Aksara?",
  "Apa Itu Bilik Antara?",
  "Macam Mana Otak Aksara Berfungsi?",
  "Apa Itu Adaptive AI Native?",
  "Apa Jadi Bila Gemini Gagal?",
  "Apa Beza Mod Cahaya dan Gelap?",
  "Macam Mana Aksara Local Berfungsi?",
  "Apa Itu Aksara Memory?",
  "Macam Mana Memori Aksara Kekal?",
  "Apa Itu Agentic AI?",
  "Apa Beza OpenCode dan Hermes?",
  "Apa Itu Aksara Kali Linux?",
  "Apa Boleh Buat Dalam Terminal?",
  "Macam Mana Native Bridge Berfungsi?",
  "Apa Itu Aksara Intelligence V9?",
  "Macam Mana Skill Dipilih?",
  "Aksara Boleh Belajar Skill Baru?",
  "Apa Beza Core Skill Dengan Learned Skill?",
  "Macam Mana Nak Semak Otak Aksara?",
  "Apa Fungsi Studio dan Deep Research?",
  "Tentang Ekosistem Aksara"
];
// Precision Refinement: reviewed brand-only and emoji-only changes against development.
const chapterFingerprint = "03cf53d3";
const cortexChapterFingerprint = "0919913e";
const fingerprint = str => {
  let hash = 0x811c9dc5;
  for(let index=0;index<str.length;index++) {
    hash = Math.imul((hash ^ str.charCodeAt(index)) >>> 0, 0x01000193) >>> 0;
  }
  return hash.toString(16).padStart(8,"0");
};

test("Android Journey retains Shared Brain V14 30 chapter titles, revised maturity answers and ten native-only extras", () => {
  const rows = JSON.parse(fs.readFileSync(jsonPath,"utf8"));
  assert.equal(rows.length,40);
  assert.deepEqual(rows.slice(0,30).map(row=>row.question),chapterQuestions);
  assert.equal(fingerprint(JSON.stringify(rows.slice(2,30).map(row=>row.answer))),chapterFingerprint);
  for(const row of rows) assert.ok(typeof row.answer === "string" && row.answer.length > 250, row.question);
  assert.match(rows[0].answer,/Android/);
  assert.match(rows[1].answer,/Camera Vision/);
  assert.match(rows[1].answer,/belum disahkan pada peranti/);
  assert.match(rows[12].answer,/Aksara Fallback/);
  assert.match(rows[3].answer,/Android Keystore/);
  assert.match(rows[4].answer,/Tiada fallback berbayar/);
  assert.match(rows[23].answer,/150 entri skill\/playbook/);
  assert.match(rows[23].answer,/40 adaptasi NVIDIA/);
  assert.match(rows[23].answer,/10 adaptasi Hermes/);
  assert.ok(rows[29].answer.includes("Tamat · Tentang Ekosistem Aksara (30/30)"));
  assert.equal(rows[30].question,"Apa Itu Aksara Local?");
  assert.equal(new Set(rows.map(row=>row.question.toLowerCase())).size,40);
  assert.match(rows[16].answer,/Aksara Memory/);
  assert.match(rows[17].answer,/Memory OFF/);
  assert.match(rows[18].answer,/OpenCode.*Hermes Agent/);
  assert.doesNotMatch(JSON.stringify(rows),/OpenClaw|Redmi 4X|Twister Kernel|\bawan\b/i);
  assert.match(rows[6].answer,/aksara-browser/);
  assert.ok(rows[0].answer.includes("Shaiful Ridhwan"));
  assert.doesNotMatch(JSON.stringify(rows.slice(1)),/Shaiful|The Coder Poet/i);
  for(const name of ["Quick Thinking","Autonomous","Deep Reasoning"]) assert.ok(rows[14].answer.includes(name),name);
  assert.match(rows[14].answer,/nama lama mod pemikiran/);
  assert.match(rows[28].answer,/Web Reader/);
  assert.match(rows[28].answer,/Crawler/);
  assert.match(rows[28].answer,/AI Horde queue/);
  assert.match(rows[11].answer,/Knowledge Graph/);
  assert.match(rows[11].answer,/E5-Small/);
  assert.match(rows[12].answer,/Gemini Live/);
  assert.match(rows[27].answer,/Evaluation & Benchmark/);
  assert.match(rows[27].answer,/MCP/);
  assert.match(rows[28].answer,/22 MiB/);
  assert.match(rows[28].answer,/OCR Latin/);
  assert.doesNotMatch(JSON.stringify(rows),/Advanced Settings/);
  for (const provider of ["Gemini","Groq","Cloudflare Workers AI","OpenRouter","APIsFreeLLM","Kilo Gateway","SEA-LION","CrowLLM","AI Horde"]) assert.ok(rows[12].answer.includes(provider),provider);
  assert.match(rows[0].answer,/Adaptive, BYOK dan Hybrid/);
  assert.equal(rows[39].question,"Macam Mana Aksara Ingat Pilihan Lama?");
});

test("The 30-chapter next button ends at chapter 30 without deleting additional Android local answers",() => {
  const vm = fs.readFileSync(vmPath,"utf8");
  const catalog=fs.readFileSync(path.join(path.dirname(vmPath),"LocalJourneyCatalog.kt"),"utf8");
  assert.match(vm,/nextJourney=i\?\.let \{ localJourneyNext\(rows,it\) \}/);
  assert.match(catalog,/if\(i<30\)"identity" else "legacy"/);
  assert.match(catalog,/if\(current.group=="legacy"\)return null/);
  assert.match(catalog,/rows.getOrNull\(index\+1\)\?\.takeIf\{it.group==current.group\}/);
  assert.match(catalog,/read\(if\(cortex\)"cortex-journey.json" else "journey.json"\)/);
});

test("Cortex has 40 build-specific journey answers and no stale active Kali claim",()=>{
 const rows=JSON.parse(fs.readFileSync(path.join(__dirname,"../android-native/app/src/cortex/assets/cortex-journey.json"),"utf8"));
 assert.equal(rows.length,40);
 assert.equal(rows[20].question,"Apa Itu Cortex Engine?");
 assert.equal(fingerprint(JSON.stringify(rows.slice(2,30).map(row=>row.answer))),cortexChapterFingerprint);
 assert.match(rows[20].answer,/Native ELF Loader/);
 assert.match(rows[18].answer,/OpenCode.*Hermes Agent/);
 assert.doesNotMatch(JSON.stringify(rows),/Pemasangan pertama Kali|dalam Kali|Aksara Kali Linux/i);
 assert.doesNotMatch(JSON.stringify(rows.slice(1)),/Shaiful|The Coder Poet/i);
});


test("Main Chat restore keeps inference scoped to one session and watchdog covers the HTTP budget",()=>{
 const vm=fs.readFileSync(vmPath,"utf8");
 const api=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/core/network/ChatApi.kt"),"utf8");
 assert.match(vm,/groupSessions\(current\.archive, current\.sessionStarts\)\.maxByOrNull/);
 assert.doesNotMatch(vm,/messages\s*=\s*it\.archive/);
 const transport=fs.readFileSync(path.join(path.dirname(vmPath),"ChatInferenceTransport.kt"),"utf8");
 assert.match(vm,/inferenceTransport\.collect\(api, nativeBridge, payload/);
 assert.match(transport,/withTimeout\(ChatTransportBudget\.COLLECTION_TIMEOUT_MS\)\{\s*events\.collect/);
 assert.match(api,/callTimeout\(ChatTransportBudget\.CALL_TIMEOUT_SECONDS, TimeUnit\.SECONDS\)/);
 assert.match(api,/COLLECTION_TIMEOUT_MS = \(CALL_TIMEOUT_SECONDS \+ 20L\) \* 1000L/);
});


test("locked minimal UI retains functionality without obsolete overview and settings entries",()=>{
  const base=path.join(__dirname,"../android-native/app/src");
  const readUi=(file)=>fs.readFileSync(path.join(base,file),"utf8");
  const chat="main/java/my/aksara/nativeapp/feature/chat/";
  const provider=readUi(chat+"ProviderHealthContent.kt");
  const overview=provider.split('if(expandedId.isBlank()){')[1].split('}else if(expandedId=="opencode")')[0];
  assert.doesNotMatch(overview,/AdaptiveNeuralOverview\(state,/);
  assert.doesNotMatch(overview,/OpenCode · Hermes Agent|Installed|Ujian langsung dihadkan/);
  assert.match(overview,/\(providerDisplayOrder \+ "ai_horde"\)\.forEach/);
   assert.doesNotMatch(overview,/providerDisplayOrder\.chunked\(2\)/);
  assert.match(provider,/val crow=indexOf\("crowllm"\)[\s\S]*?val kilo=indexOf\("kilo"\)[\s\S]*?this\[crow\]=this\[kilo\][\s\S]*?this\[kilo\]=current/);
  const brandIcons=readUi(chat+"ProviderBrandIcon.kt");
  assert.match(provider,/ProviderBrandIcon\(expandedId,Modifier\.size\(ProviderListIconSize\)/);
  assert.match(readUi(chat+"AdaptiveNeuralMotion.kt"),/ProviderBrandIcon\(id,Modifier\.align\(Alignment\.Center\)\.size\(ProviderListIconSize\)/);
  const faviconBundler=fs.readFileSync(path.join(__dirname,"../android-native/tools/bundle_provider_favicons.py"),"utf8");
  const appGradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
  for(const id of ["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","kilo","ai_horde"]){
    assert.match(faviconBundler,new RegExp('"'+id+'"\\s*:\\s*"https://'));
    assert.match(brandIcons,new RegExp('provider_'+id));
  }
  assert.match(appGradle,/bundleProviderFavicons/);
  assert.match(appGradle,/res\.srcDir\(providerFaviconsOutput\)/);
  assert.doesNotMatch(brandIcons,/HttpURLConnection|URL\(/);
  assert.match(brandIcons,/AksaraIcon\(ProviderIdentity\.of\(id\)\?\.icon \?\: "network", modifier, fallbackColor\)/);

  assert.match(overview,/onExpandedChange\("opencode"\)/);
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
  assert.match(cortex,/presenceOnly->"Present"/);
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
 assert.match(design,/material == LiquidGlassRole\.Bubble -> AksaraGlassTokens\.bubbleBlur[\s\S]*?ime -> 2\.dp[\s\S]*?!useShader && optical -> 6\.dp/);
 assert.doesNotMatch(design,/material == LiquidGlassRole\.Bubble -> 3\.dp/);
 assert.doesNotMatch(cortex,/blur=3\.dp/);
 assert.match(design,/if\(samplesBackdrop\)[\s\S]*?hazeEffect\(haze,effectStyle\)/);
 assert.match(chat,/role=LiquidGlassRole\.Bubble/);
 assert.match(cortex,/role=LiquidGlassRole\.Bubble/);
 assert.match(cortex,/bubbleTint=AksaraUnifiedGlass\.chatBubble/);
 assert.doesNotMatch(cortex,/\.background\(if\(fromUser\)AksaraUnifiedGlass\.userBubble/);
});

test("Shared Brain V14 matches the live Adaptive AI roster and merged P2.5 capabilities",()=>{
 const brain=fs.readFileSync(path.join(__dirname,"../gateway/netlify/functions/aksara-shared-brain.js"),"utf8");
 const mesh=fs.readFileSync(path.join(__dirname,"../gateway/netlify/functions/aksara-adaptive-mesh.js"),"utf8");
 assert.match(brain,/const REVISION=14/);
 const roster=mesh.match(/CHAT_PROVIDERS=Object\.freeze\(\[([^\]]+)\]\)/);
 assert.ok(roster,"Adaptive AI chat provider registry exists");
 assert.deepEqual([...roster[1].matchAll(/"([^"]+)"/g)].map(x=>x[1]),
  ["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","kilo"]);
 for(const fact of ["Gemini Live","AI Horde","OCR Latin","100 core playbook","40 adaptasi NVIDIA","10 adaptasi Hermes","E5-Small","Knowledge Graph","22 MiB","MCP","Evaluation & Benchmark"])
  assert.ok(brain.includes(fact),fact);
 assert.match(brain,/bukan sebahagian daripada CHAT_PROVIDERS semasa/);
});

test("Gemini Live voice assets inherit Shared Brain V14 without inheriting chat tool permissions",()=>{
 const script=fs.readFileSync(path.join(__dirname,"../scripts/sync-android-voice-brain.cjs"),"utf8");
 assert.match(script,/aksara-shared-brain/);
 for(const mode of ["cahaya","gelap"]){
  const voice=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/assets/voice-web-brain-"+mode+".txt"),"utf8");
  assert.match(voice,/AKSARA SHARED BRAIN V14/);
  assert.match(voice,/BATAS VOICE GEMINI LIVE/);
  assert.match(voice,/Jangan dakwa boleh membuka Documents attachment/);
 }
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
  assert.match(screen,/AmbientProfile\.derive\(state\)/);
  const island=fs.readFileSync(path.join(src,"AksaraWorkspaceNavigation.kt"),"utf8");
  assert.doesNotMatch(ambient,/ChatApi|api\.post|SessionStore|indexCompletedTurn|rebuildIndex/);
  assert.doesNotMatch(screen,/ambientEnabled=true,ambientOpening=/);
  assert.doesNotMatch(screen,/AksaraChatBubble\(Message\("welcome/);
  assert.doesNotMatch(screen,/AmbientBubbles\(/);
  assert.match(screen,/vm\.ambient\.nextIsland\(ambientEpoch,latestAmbientProfile\)/);
  assert.doesNotMatch(screen,/opening\?\.replyContext\(/);
  const effect=screen.slice(screen.indexOf("LaunchedEffect(ambientEpoch,state.loaded"),screen.indexOf("val motionLifecycle="));
  assert.match(effect,/repeatOnLifecycle\(androidx\.lifecycle\.Lifecycle\.State\.RESUMED\)[\s\S]*vm\.ambient\.nextIsland\(/);
  assert.match(effect,/liveActivity\.isNotEmpty\(\)\)return@LaunchedEffect/);
  assert.match(effect,/keyboardOpen/);
  assert.match(screen,/LocalWorkspaceAmbientDisplayed provides \{vm\.ambient\.markIslandDisplayed\(ambientEpoch\)\}/);
  assert.match(island,/LaunchedEffect\(ambient\)/);
  assert.match(effect,/AmbientReadingDuration\.millis\(message\)/);
  assert.match(ambient,/elapsed-it>=300_000L/);
  assert.match(ambient,/seconds in 1\.\.1800/);
  assert.match(ambient,/rainNext3Hours/);
  assert.match(screen,/LocalWorkspaceAmbient provides ambientIsland/);
  assert.match(island,/LocalWorkspaceAmbient\.current\?\.takeIf\{operations\.isEmpty\(\)\}/);
  assert.match(island,/aksaraBouncyClick\(enabled=interactive\)/);
  assert.match(vm,/val user = Message\(UUID\.randomUUID\(\)\.toString\(\), "user", question\+note,\s*provider=if\(privateModel!=null\)"aksara_local" else null,model=privateModel\)/);
  assert.match(vm,/val acceptedAmbient=if\(!localOnly&&!publicOnly/);
  const payload=fs.readFileSync(path.join(src,"ChatInferencePayloadBuilder.kt"),"utf8");
  assert.match(vm,/inferencePayload\.build\([\s\S]*?isolatedContext, acceptedAmbient, inferenceHistory/);
  assert.match(payload,/val ambientReply=if\(!isolatedContext\)acceptedAmbient else ""/);
  assert.match(payload,/ambientReply=ambientReply/);
  assert.match(vm,/ambient\.rememberReply\(user\.id,acceptedAmbient\)/);
  assert.match(vm,/ambient\.replyForRetry\(userId\)/);
  const bridge=fs.readFileSync(path.join(src,"WebBrainBridge.kt"),"utf8");
  assert.match(bridge,/ambientHistory\(recent,ambientReply,/);
  assert.match(bridge,/\.put\("history", safeHistory\(transportHistory\)\)/);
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
