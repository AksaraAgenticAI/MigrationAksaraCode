"use strict";
const { test } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const canonicalBrain = require("../contracts/aksara-brain.json");

const vmPath = path.join(__dirname, "../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/ChatViewModel.kt");
test("Beyond the Code is retired and its asset and route do not return",()=>{
 const main=path.join(__dirname,"../android-native/app/src/main");
 assert.ok(!fs.existsSync(path.join(main,"assets/journey.json")));
 const catalog=fs.readFileSync(path.join(path.dirname(vmPath),"LocalJourneyCatalog.kt"),"utf8");
 assert.doesNotMatch(catalog,/loadJourneyChapters/);
 assert.doesNotMatch(fs.readFileSync(path.join(path.dirname(vmPath),"AksaraScreen.kt"),"utf8"),/beyond-the-code/);
 assert.doesNotMatch(fs.readFileSync(vmPath,"utf8"),/nextJourney|fun journey\(|LocalJourneyMatcher|LocalKnowledgeEngine/);
});
test("Main Chat keeps gateway watchdogs and direct stream inactivity distinct",()=>{
 const vm=fs.readFileSync(vmPath,"utf8");
 const api=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/core/network/ChatApi.kt"),"utf8");
 assert.match(vm,/fun restoreSession\(startId: String\)[\s\S]{0,240}groupSessions\(state\.value\.archive, state\.value\.sessionStarts\)\s*\.firstOrNull \{ it\.startId == startId \}/);
 assert.doesNotMatch(vm,/messages\s*=\s*it\.archive/);
 const transport=fs.readFileSync(path.join(path.dirname(vmPath),"ChatInferenceTransport.kt"),"utf8");
 assert.match(vm,/inferenceTransport\.collect\(route\.api,route\.bridge,payload/);
 // A direct turn may stream for longer than the gateway watchdog; its sockets bound inactivity instead.
 assert.match(transport,/if\(hasPersonalSession&&!collaborate\|\|!hasPersonalSession&&api\.usesPublicInference\(\)\)events\.collect\{deferOrConsume\(it\)\}\s*else withTimeout\(if\(hasPersonalSession\)ChatTransportBudget\.DIRECT_COLLECTION_TIMEOUT_MS else ChatTransportBudget\.gatewayCollectionTimeoutMs\(api\.origin\)\)\{\s*events\.collect \{ deferOrConsume\(it\) \}/);
 const core=path.join(path.dirname(vmPath),"../../core/network");
 const personal=fs.readFileSync(path.join(core,"PersonalInferenceSession.kt"),"utf8");
 assert.match(personal,/readTimeout\(165,TimeUnit.SECONDS\)/);
 assert.match(personal,/streamClient=client\.newBuilder\(\)\.callTimeout\(0,TimeUnit.SECONDS\)/);
 assert.match(personal,/val call=streamClient\.newCall\(request\)/);
 assert.match(personal,/val call=\(if\(longInference\)inferenceClient else client\)\.newCall\(request\)/);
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
  assert.doesNotMatch(overview,/Installed|Ujian langsung dihadkan/);
  assert.match(overview,/ProviderConnectionStatus\.expected\.forEach/);
   assert.doesNotMatch(overview,/providerDisplayOrder\.chunked\(2\)/);
  assert.doesNotMatch(overview,/"kilo"|"ai_horde"/);
  const brandIcons=readUi(chat+"ProviderBrandIcon.kt");
  assert.match(provider,/ProviderBrandIcon\(expandedId,Modifier\.size\(ProviderListIconSize\)/);
  assert.match(readUi(chat+"AdaptiveProviderGlyph.kt"),/ProviderBrandIcon\(id,Modifier\.align\(Alignment\.Center\)\.size\(ProviderListIconSize\)/);
  const appGradle=fs.readFileSync(path.join(__dirname,"../android-native/app/build.gradle.kts"),"utf8");
  const artwork=readUi("main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt");
  for(const [id,asset] of Object.entries({gemini:"gemini",groq:"groq",workers_ai:"workers-ai",openrouter:"openrouter",sealion:"sealion",crowllm:"crowllm",apisfreellm:"apisfreellm",ai_horde:"ai-horde",nararouter:"nararouter"})){
    assert.equal(id.replace(/_/g,"-"),asset);
    assert.ok(artwork.includes('"'+asset+'" to R.drawable.humanistic_'+asset.replace(/-/g,"_")));
  }
  assert.match(brandIcons,/AdaptiveProviders\.all\.associate \{ it\.id to it\.artwork \}/);
  assert.match(appGradle,/bundleHumanisticArtwork/);
  assert.match(appGradle,/res\.srcDir\(humanisticArtworkOutput\.get\(\)\.asFile\)/);
  assert.doesNotMatch(appGradle,/bundleProviderFavicons/);
  assert.doesNotMatch(brandIcons,/HttpURLConnection|URL\(/);
  assert.match(brandIcons,/AksaraIcon\(ProviderIdentity\.of\(id\)\?\.icon \?\: "network", modifier, fallbackColor, navigationInk = navigationInk\)/);

  // Agent runtimes are managed in Cortex, not in the AI Models directory.
  assert.doesNotMatch(provider,/opencode/i);
  assert.doesNotMatch(provider,/uiLabel\("Refresh"/);
  assert.match(readUi(chat+"AdaptiveMenuContent.kt"),/AdaptiveMenuRoutes\.FREE->\{\{if\(!state\.providerRefreshing\)onProviders\(\)\}\}/);
  const settings=readUi(chat+"AksaraSettings.kt");
  assert.doesNotMatch(settings,/intelligencePage|intelligenceDetail|SettingsGroup\("Aksara Intelligence"/);
  assert.doesNotMatch(settings,/AksaraSettingsRow\(uiLabel\("Aksara Skills"|AksaraSettingsRow\(uiLabel\("Aksara Memory"|AksaraSettingsRow\(uiLabel\("Aksara Engineering"/);
  assert.doesNotMatch(settings,/AksaraSkillContent\(state\)/);
  assert.match(settings,/AksaraMemoryContent\(state,memoryPage,\{memoryPage=it\},onMemory\)/);
  assert.match(settings,/AksaraSettingsLine\(uiLabel\("Session","Sesi"\),"history",null,Modifier\.aksaraBouncyClick\(enabled=canEdit,onClick=onSessions\),canEdit\)/);
  const search=readUi(chat+"AksaraSessionManager.kt");
  assert.doesNotMatch(search,/Aksara Skills|Aksara Memory|Aksara Engineering|Manage Memory & Session|Buka tetapan Memori dan Privasi/);
  assert.match(search,/fun AksaraSessionManager\(/);
  assert.match(search,/uiLabel\("Session","Sesi"\)/);
  const overlay=readUi(chat+"AksaraOverlay.kt");
  assert.match(overlay,/kind=="memory-session-manager"/);
  assert.match(overlay,/kind=="memory-session-manager"[\s\S]{0,120}AksaraSessionManager\(/);
  assert.match(settings,/JSON eksport ialah teks biasa/);
  const voice=readUi("main/java/my/aksara/nativeapp/feature/voice/VoiceScreen.kt");
  assert.doesNotMatch(voice,/AksaraText\("MIC ·|AksaraText\("SUARA ·|AksaraButton\("Pilih"/);
  // The settings of a voice conversation rise from its bar (owner decision 2027-01-02).
  const panel=readUi("main/java/my/aksara/nativeapp/feature/voice/VoiceSettingsPanel.kt");
  assert.match(panel,/\(listOf\(automatic to null\)\+devices\)\.forEach\{\(name,id\)->/);
  assert.match(panel,/aksaraMotionClick\(selected=chosen\)\{onRoute\(id\)\}/);
  assert.match(panel,/onMode\(thinkingModeIds\[modeLabels\.indexOf\(it\)\]\)/);
  assert.match(panel,/AksaraDialogHeader\(uiLabel\("Audio Device","Peranti Audio"\)/);
  assert.match(panel,/uiLabel\("Audio Diagnostics","Diagnostik Audio"\)/);
  for(const source of [voice,panel,readUi("main/java/my/aksara/nativeapp/feature/voice/VoiceBar.kt")])assert.doesNotMatch(source,/chevron|arrow-right|"›"|">"/);
  assert.match(voice,/AksaraDialogHeader\(/);
  assert.match(voice,/onBack=\{closeDialog\(\)\}/);
  assert.match(voice,/var voiceDialog by remember/);
  assert.doesNotMatch(voice,/var (modePicker|stylePicker|routePicker|captionEditor) by remember/);
  assert.doesNotMatch(voice,/AksaraButton\("×",\{modePicker=false\}/);
  const cortex=require("./lib/ui-source.cjs").cortexWorkspace();
  assert.doesNotMatch(cortex,/Interactive PTY \/ IME|CPU aplikasi Aksara sahaja/);
  // Presence without a run is Not Tested, never a pass (CortexDoctorHealth).
  assert.match(cortex,/CortexDoctorHealth\.Status\.NOT_TESTED\.label/);
  assert.doesNotMatch(cortex,/CortexTriNode\(slot,health/);
  const agent=readUi("cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt");
  assert.doesNotMatch(agent,/Tool Results & Test Evidence/);
  assert.match(agent,/s.toolEvidence.forEach/);
  assert.match(agent,/controller.cancel\(slot\)/);
});


test("Main Chat and OpenCode bubbles use shared optical material or fixed 3dp fallback without IME override",()=>{
 const design=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/core/design/AksaraDesign.kt"),"utf8");
 const chat=fs.readFileSync(path.join(__dirname,"../android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraScreen.kt"),"utf8");
 const cortex=fs.readFileSync(path.join(__dirname,"../android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt"),"utf8");
 assert.match(design,/val samplesBackdrop = optical \|\| material == LiquidGlassRole\.Bubble/);
 assert.match(design,/val bubbleBlur = 3\.dp/);
 assert.match(design,/material == LiquidGlassRole\.Bubble -> AksaraGlassTokens\.bubbleBlur[\s\S]*?optical && AksaraThemeState\.isDefault -> AksaraGlassTokens\.wallpaperOpticalBlur[\s\S]*?ime -> 2\.dp[\s\S]*?optical -> 6\.dp/);
 assert.doesNotMatch(design,/material == LiquidGlassRole\.Bubble -> 3\.dp/);
 assert.doesNotMatch(cortex,/blur=3\.dp/);
 assert.match(design,/if\(samplesBackdrop\)[\s\S]*?liquidGlassBackdrop[\s\S]*?hazeBlur\(HazeInput\.Sources\(haze\),effectStyle,HazePerformanceMode\.Quality\)/);
 assert.match(chat,/role=LiquidGlassRole\.Bubble/);
 assert.match(cortex,/role=LiquidGlassRole\.Bubble/);
 assert.match(cortex,/bubbleTint=AksaraUnifiedGlass\.chatBubble/);
 assert.doesNotMatch(cortex,/\.background\(if\(fromUser\)AksaraUnifiedGlass\.userBubble/);
});

test("Shared Brain matches the live Adaptive AI roster and merged P2.5 capabilities",()=>{
 const B=require("../gateway/netlify/functions/aksara-shared-brain");
 const all=B.CORE+"\n"+B.SECTIONS.map(x=>x.text).join("\n");
 assert.equal(B.REVISION,canonicalBrain.revision);
 assert.ok(B.CORE.includes(`AKSARA SHARED BRAIN V${canonicalBrain.revision}`));
 assert.deepEqual([...require("../gateway/netlify/functions/aksara-adaptive-mesh").CHAT_PROVIDERS],
  ["gemini","groq","workers_ai","openrouter","sealion","crowllm","apisfreellm","nararouter","ilmu"]);
 for(const fact of ["ILMU TTS","AI Horde","OCR Latin","E5-Small","Knowledge Graph","22 MiB","MCP","Intelligence Inspector"])
  assert.ok(all.includes(fact),fact);
 assert.match(all,/Kilo digunakan oleh Adaptive dalam Chat, bukan oleh agent Cortex/);
 // The Chat skill registry was retired; the brain must not advertise it.
 for(const gone of ["100 core playbook","Skill (dahulu Skill Plugins)","Connector (Skill dan MCP)"])assert.ok(!all.includes(gone),gone);
});

test("ILMU Voice Chat uses one canonical Brain and transport-only voice policy",()=>{
 const assets=path.join(__dirname,"../android-native/app/src/main/assets");
 const script=fs.readFileSync(path.join(__dirname,"../scripts/sync-android-voice-brain.cjs"),"utf8");
 const brain=fs.readFileSync(path.join(assets,"aksara-brain.json"),"utf8");
 const voice=fs.readFileSync(path.join(assets,"voice-adaptive-policy.txt"),"utf8");
 const content=fs.readFileSync(path.join(path.dirname(vmPath),"../voice/VoiceContent.kt"),"utf8");
 assert.match(script,/voice-adaptive-policy/);
 assert.deepEqual(JSON.parse(brain),canonicalBrain);
 assert.ok(brain.includes(`AKSARA SHARED BRAIN V${canonicalBrain.revision}`));
 assert.match(brain,/Identiti tunggal aplikasi/);
 assert.match(voice,/VOICE CAPABILITIES/);
 assert.match(voice,/Jangan mendakwa membuka lampiran/);
 assert.doesNotMatch(voice,/MOD CAHAYA|MOD GELAP|AKSARA SHARED BRAIN/);
 const gatewayVoice=require("../gateway/netlify/functions/lib/voice-adaptive-policy.generated.json");
 assert.equal(gatewayVoice,voice);
 assert.match(voice,/Shared Brain/);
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
  assert.match(effect,/liveActivity\.all\{it\.background\}/);
  assert.match(effect,/if\(!ambientEligible\)/);
  assert.match(effect,/keyboardOpen/);
  assert.match(effect,/workspaceChatOverlay\.value==null/);
  assert.match(effect,/!todayDialogVisible&&!linuxDialogVisible/);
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
  assert.match(screen,/val modalActive=.*workspaceChatOverlay\.value!=null\|\|overlayVisible/);
  assert.match(screen,/allowInteraction=!modalActive/);
  assert.match(island,/val ambient=LocalWorkspaceAmbient\.current[^\n]*takeIf\{allowInteraction\}/);
  assert.match(island,/if\(hideAmbientExit\)return@AnimatedVisibility/);
  assert.match(island,/else if\(!allowInteraction&&lastPrimary\?\.label=="Ambient"\)lastPrimary=null/);
  assert.match(island,/islandOccupiesSpace=active\|\|\(!hideAmbientExit && lastPrimary!=null/);
  assert.match(island,/aksaraBouncyClick\(enabled=interactive\|\|toVoice\|\|display.label=="Recovery"&&allowInteraction&&recovery!=null\)/);
  assert.match(island,/if\(display.label=="Recovery"&&recovery!=null&&allowInteraction\)/);
  assert.match(vm,/val question=rawQuestion\n/);
  assert.match(vm,/val user=Message\(UUID\.randomUUID\(\)\.toString\(\),"user",\(displayQuestion\?\.takeIf\{it\.isNotBlank\(\)\}\?:question\)\+ChatTurnAttachments\.note\(input\),\s*provider=privateModel\?\.let\{"aksara_local"\},model=privateModel,routingMode=mode\)/);
  assert.match(vm,/val acceptedAmbient=if\(!localOnly&&!publicOnly/);
  const payload=fs.readFileSync(path.join(src,"ChatInferencePayloadBuilder.kt"),"utf8");
  assert.match(vm,/inferencePayload\.build\([\s\S]*?isolated,route\.ambientReply,context\.history/);
  assert.match(payload,/val ambientReply=if\(!isolatedContext\)acceptedAmbient else ""/);
  assert.match(payload,/ambientReply=ambientReply/);
  assert.match(vm,/ambient\.rememberReply\(user\.id,acceptedAmbient\)/);
  assert.match(vm,/ambient\.replyForRetry\(userId\)/);
  const bridge=fs.readFileSync(path.join(src,"ChatPayload.kt"),"utf8");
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
  const consent=fs.readFileSync(path.join(src,"AdaptiveContextSharing.kt"),"utf8");
  const vm=fs.readFileSync(vmPath,"utf8");
  const screen=fs.readFileSync(path.join(src,"AksaraScreen.kt"),"utf8");
  const privacy=fs.readFileSync(path.join(src,"AksaraPrivacyDataControl.kt"),"utf8");
  const payload=fs.readFileSync(path.join(src,"ChatInferencePayloadBuilder.kt"),"utf8");
  assert.match(consent,/getBoolean\(KEY,true\)/);
  assert.doesNotMatch(screen,/proposal\.adaptivePool/);
  // All eleven providers are eligible from the start. Nothing asks, records or reads a provider choice.
  const main=path.join(__dirname,"../android-native/app/src");
  const sources=["main","cortex"].flatMap(set=>fs.readdirSync(path.join(main,set,"java"),{recursive:true}).filter(name=>name.endsWith(".kt")).map(name=>path.join(main,set,"java",name)));
  for(const file of sources)
    assert.doesNotMatch(fs.readFileSync(file,"utf8"),/AdaptivePool(?:Consent|Confirmation|Review)|approvedIds|previouslyApproved|adaptive_recipients_|direct_public_pool|Review Provider Access|Allow All 13|Keep Original/,file);
  assert.match(privacy,/AksaraCompactSelector\(uiLabel\("Context Sharing","Perkongsian Konteks"\)/);
  assert.match(privacy,/Mode\.AUTOMATIC->uiLabel\("On","Hidup"\)/);
  assert.match(payload,/val ordinaryQuestionOnly=personalRoute==null&&!adaptiveContextAllowed/);
  assert.match(payload,/if\(ordinaryQuestionOnly\)\{[\s\S]*?payload\.put\("memoryNotes",""\)/);
  const recall=fs.readFileSync(path.join(src,"ChatContextRecall.kt"),"utf8");
  assert.match(recall,/!AdaptiveContextSharing\.allowed\(host\.app\)[\s\S]{0,120}return emptyList\(\)[\s\S]*NativeSemanticRetrieval\.rank\(/);
});


test("context sharing governs cloud maintenance and no shared notes reach a request",()=>{
 const src=path.dirname(vmPath);
 const maintenance=fs.readFileSync(path.join(src,"ChatContextMaintenance.kt"),"utf8");
 const payload=fs.readFileSync(path.join(src,"ChatInferencePayloadBuilder.kt"),"utf8");
 const recall=fs.readFileSync(path.join(src,"ChatContextRecall.kt"),"utf8");
 assert.match(fs.readFileSync(vmPath,"utf8"),/ChatContextMaintenance\(\{ AdaptiveContextSharing\.allowed\(app\) \}, /);
 assert.match(maintenance,/if\(!savedContext\.memoryEnabled\|\|!sharingAllowed\(\)\|\|!isCurrentRequest\(\)\)return/);
 assert.match(maintenance,/!hasPersonalSession&&sharingAllowed\(\)&&AksaraReflection\.eligible/);
 assert.doesNotMatch(payload,/payload\.put\("contextFallback",false\)/);
 // Shared notes went with Device Link: nothing but this phone's own memory reaches a request.
 assert.doesNotMatch(payload,/deviceLink|Nota bersama/);
 assert.match(recall,/turn\.question\.length !in 4\.\.1000 \|\| !savedContext\.memoryEnabled/);
});
