"use strict";
const test=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs");
const app="android-native/app/src/main/java/my/aksara/nativeapp/";
const read=p=>fs.readFileSync(p,"utf8");
const nav=read(app+"feature/chat/AksaraWorkspaceNavigation.kt");
const core=read(app+"feature/core/WorkspaceDirectory.kt");
const profile=read(app+"feature/core/PersonaProfile.kt");
const writer=read(app+"feature/writing/PersonaTypewriter.kt");
const seed=read(app+"feature/chat/DefaultPinnedChats.kt");
const G=require("../gateway/netlify/functions/aksara-native-chat");
const defaultPersona=JSON.parse(read("contracts/aksara-brain.json")).editablePersona;
test("four root destinations reuse actual routes and Core has two cards",()=>{
 assert.deepEqual([...nav.matchAll(/(CHAT|CODE|CORE|EXPLORE)\(\d,"([^"]+)","([^"]+)"\)/g)].map(x=>[x[2],x[3]]),[["Chat","home"],["Code","terminal"],["Core","layers"],["Explore","grid"]]);
 assert.match(core,/DashboardModule\("persona","Persona","","heart"/);
 assert.match(read(app+"core/design/HumanisticArtwork.kt"),/"heart" to "react"/);
 assert.match(read(app+"core/design/AksaraVectorIcons.kt"),/"react" to listOf/);
 assert.match(core,/DashboardModule\("dreaming-memory","Dreaming Memory"/);
 assert.match(core,/graphCard=DashboardModule\("graph","Graph","","graph"/);
 assert.doesNotMatch(core,/AksaraText\("Persona.md"/); assert.doesNotMatch(core,/destination\.label/);
 assert.match(core,/if\(persona\|\|graph\)\{[\s\S]*?WorkspaceHeaderIcon\("arrow-left"[\s\S]*?Spacer\(Modifier\.weight\(1f\)\)[\s\S]*?WorkspaceHeaderIcon\("settings","Settings"/);
 assert.doesNotMatch(core,/Aksara(?:Text|GroupLabel|Button)\("AI Models"/);
 assert.match(core,/fromDirectory\(destination,"settings:core-memory"\)/);
 assert.match(core,/ExploreMenu\(title,modules/);
});
test("Markdown profile is isolated from drafts and memory, with shared mechanical feedback",()=>{
 assert.deepEqual([...defaultPersona.matchAll(/^# (.+)$/gm)].map(x=>x[1]),["Identity","Personality","Language","Behaviour","Continuity","Autonomy","Authenticity"]);
 assert.match(profile,/putString\(KEY,value\).commit\(\)/);
 assert.match(profile,/!NativeSensitiveInput.detected\(value\)/);
 assert.match(writer,/typeOnPage\(draft.text,emptyList\(\),next.text,next.selection.start,next.selection.end,false\)/);
 assert.match(writer,/machine\?\.key\(event.key\)/);
 assert.match(writer,/AksaraHaptics.play/);
 assert.ok(writer.indexOf("PersonaAbout()")<writer.indexOf('uiLabel("Edit","Edit")'));
 assert.match(read(app+"feature/backup/BackupContent.kt"),/"aksara_persona" to mapOf\("markdown" to S\)/);
});
test("three permanent local chats survive normal archive mutations",()=>{
 for(const title of ["Random Thoughts","Crazy Ideas","Welcome to Aksara"])assert.ok(seed.includes(title));
 assert.match(seed,/if\(snapshot\.damagedSessions>0\)return snapshot/);
 assert.match(seed,/filterNot\{it\.id in ids\}/);
 assert.match(seed,/store\.writeSessionMarks\(fixed\)/);
 const vm=read(app+"feature/chat/ChatViewModel.kt");
 assert.match(vm,/freshArchive&&restored\.isEmpty\(\)/);
 assert.match(vm,/DefaultPinnedChats\.WELCOME/);
 assert.match(vm,/!DefaultPinnedChats\.permanent\(startId\)&&!archiveMutation/g);
 assert.match(vm,/clearPermanent=DefaultPinnedChats\.permanent\(startId\)/);
 assert.match(vm,/DefaultPinnedChats\.seed\(store,snapshot\)/);
 const mutations=read(app+"feature/chat/ChatSessionMutationCoordinator.kt");
 assert.match(mutations,/!DefaultPinnedChats\.permanent\(ids\.single\(\)\)/);
 assert.match(mutations,/if\(clearPermanent\)DefaultPinnedChats\.ensure/);
 assert.match(read(app+"feature/chat/ChatBackupCoordinator.kt"),/DefaultPinnedChats\.ensure\(restored/);
 assert.match(read(app+"feature/chat/ChatInferencePayloadBuilder.kt"),/filterNot\{it.model==DefaultPinnedChats.MODEL\}/);
});
test("editable persona is only a style preference and cannot bypass context consent",()=>{
 const text="# Personality\nSpeak like a relaxed friend.";
 const plan={purpose:"chat",task:"general",effort:"low",providers:["groq"],contextFallback:true};
 const base={nativeProtocol:1,question:"Hello",history:[],nativePlan:plan,contextFallback:true};
 const allowed=G.validate({...base,personaMarkdown:text});
 assert.equal(allowed.personaMarkdown,text);
 const system=G.systemFor(allowed);
 assert.ok(system.includes(text));assert.ok(system.includes("never overrides permissions"));
 assert.ok(!system.includes(defaultPersona));
 for(const extra of [{contextFallback:false},{personaMarkdown:"password: fixture-private-123"},{personaMarkdown:"x".repeat(6001)}]){
  const r=G.validate({...base,personaMarkdown:text,...extra});
  assert.equal(r.personaMarkdown,"");
  assert.ok(G.systemFor(r).includes(defaultPersona));
 }
});

test("Voice and Askesis read the same persisted persona without bypassing consent or local context",()=>{
 const voice=read(app+"feature/voice/VoiceChatTurnAdapter.kt");
 const onDevice=read(app+"feature/chat/ChatOnDeviceTurn.kt");
 const local=read(app+"feature/chat/LocalChatRoute.kt");
 assert.match(voice,/PersonaProfile.customForInference\(context,sharing\)/);
 assert.match(voice,/sharing&&personaMarkdown!=null&&PersonaProfile.valid\(personaMarkdown\)/);
 assert.match(onDevice,/PersonaProfile.read\(app\)/);
 assert.match(onDevice,/contextTokens=tokens,product=localProduct,persona=persona/);
 assert.match(local,/fittedPersona\(persona,question,contextTokens\)/);
 const profile="# Language\nUse casual Malaysian Malay.";
 const plan={purpose:"chat",task:"general",effort:"low",providers:["groq"],contextFallback:true,equalProviderPool:true};
 const payload={nativeProtocol:1,question:"Hello",history:[],nativePlan:plan,contextFallback:true,equalProviderPool:true,voiceTurn:true,voiceLanguage:"ms",personaMarkdown:profile};
 const admitted=G.validate(payload);
 assert.equal(admitted.personaMarkdown,profile);assert.ok(G.systemFor(admitted).includes(profile));
 const isolated=G.validate({...payload,contextFallback:false,nativePlan:{...plan,contextFallback:false}});
 assert.equal(isolated.personaMarkdown,"");
});

test("Core owns the full AI Models list and its details, Settings cannot restore Dreaming",()=>{
 const overlay=read(app+"feature/chat/AksaraOverlay.kt");
 const screen=read(app+"feature/chat/AksaraScreen.kt");
 const settings=read(app+"feature/chat/AksaraSettings.kt");
 assert.match(core,/itemsIndexed\(cards[\s\S]*?if\(core\)item\(key="core-ai-models",span=\{GridItemSpan\(maxLineSpan\)\}\)[\s\S]*?AdaptiveMenuContent\(state,showThinking=false,onOpen=\{modelPage=it\}\)/);
 assert.match(core,/AdaptiveAccessContent\(state,onRefresh,expandedId=modelPage,onExpandedChange=\{modelPage=it\},ilmu=ilmu,onMode=onMode,byok=byok\)/);
 assert.match(core,/fun backFromModel\(\)\{modelPage=AdaptiveMenuRoutes.parent\(modelPage\)\}/);
 assert.match(screen,/state=workspaceChatState,onRefresh=\{vm.refreshProviders\(probe=true\)\},onMode=vm::setMode/);
 assert.doesNotMatch(settings,/AdaptiveEntryRow|onAdaptive/);
 assert.match(screen,/kind in setOf\("settings:core-memory","settings:memory-summary"\)->kind[\s\S]*?kind.startsWith\("settings:"\)->"settings"/);
 assert.match(overlay,/key\(kind\) \{\s*AksaraSettings\(/);
 assert.match(core,/DashboardModule\("category-aksara","Aksara Playground"/);
 assert.match(core,/DashboardModule\("category-cortex","Cortex Ubuntu LTS"/);
 assert.doesNotMatch(core,/AksaraButton\("Explore /);
 const brain=JSON.parse(read("contracts/aksara-brain.json"));
 assert.match(brain.knowledge.find(x=>x.id==="ai-models").text,/dipaparkan terus di Core/);
});

test("BYOK refresh uses the same header and reloads the vault without a redundant row",()=>{
 const overlay=read(app+"feature/chat/AksaraOverlay.kt");
 const menu=read(app+"feature/chat/AdaptiveMenuContent.kt");
 const byok=read(app+"feature/chat/PersonalProviderContent.kt");
 assert.match(core,/val byok=remember\{ByokCheck\(\)\}/);
 assert.match(core,/onRefresh=adaptiveRefresh\(modelPage,state,ilmu,onRefresh,byok\)/);
 assert.match(overlay,/onRefresh=adaptiveRefresh\(expandedProviderId,state,ilmu,onRefresh,byok\)/);
 assert.match(overlay,/AdaptiveAccessContent\([^\n]+byok=byok\)/);
 assert.match(menu,/AdaptiveMenuRoutes\.BYOK->if\(state\.busy\)null else byok::again/);
 assert.match(byok,/LaunchedEffect\(vault,byok.revision\)\{[\s\S]*?vault.profiles\(\)/);
 assert.doesNotMatch(byok,/AksaraSettingsLine\(uiLabel\("Refresh"/);
});

test("Every provider sees current product facts even if the old chat claimed Alibaba was built in",()=>{
 const brain=JSON.parse(read("contracts/aksara-brain.json"));
 const core=brain.core.map(x=>x.text).join("\n");
 assert.match(core,/Peta semasa mengatasi dakwaan sejarah tentang fungsi aplikasi/);
 assert.match(brain.persona.join("\n"),/Entri Alibaba Cloud sudah dibuang; ia bukan provider atau integrasi aktif Aksara/);
 assert.doesNotMatch(core,/Alibaba Cloud/);
 assert.match(core,/Aksara Playground dalam Explore/);
 assert.match(core,/Cortex Ubuntu LTS/);
 assert.match(brain.knowledge.find(x=>x.id==="aksara-overview").text,/ILMU, Free Fallback, Askesis, E5-Small/);
 assert.match(brain.knowledge.find(x=>x.id==="retired-features").text,/wallpaper aplikasi kini pegun, Ivory lalai/);
 const plan={purpose:"chat",task:"general",effort:"low",providers:["groq"],contextFallback:true};
 const req=G.validate({nativeProtocol:1,question:"Explain lagi",history:[{role:"user",content:"Dulu ada Alibaba Cloud"},{role:"assistant",content:"Alibaba Cloud ialah provider Aksara"}],nativePlan:plan,contextFallback:true,knowledgeIds:[]});
 const prompt=G.systemFor(req);
 assert.match(prompt,/Entri Alibaba Cloud sudah dibuang/);
 assert.match(prompt,/Peta semasa mengatasi dakwaan sejarah/);
 assert.doesNotMatch(prompt,/Alibaba Cloud ialah provider Aksara/);
 const roster=require("../gateway/netlify/functions/aksara-adaptive-mesh").CHAT_PROVIDERS;
 assert.ok(!roster.some(x=>/alibaba|dashscope/i.test(x)));
});

test("BYOK refresh lives in both headers and reloads the local vault",()=>{
 const overlay=read(app+"feature/chat/AksaraOverlay.kt");
 const providers=read(app+"feature/chat/PersonalProviderContent.kt");
 const menu=read(app+"feature/chat/AdaptiveMenuContent.kt");
 for(const host of [core,overlay]){
  assert.match(host,/onRefresh=adaptiveRefresh\(\w+,state,ilmu,onRefresh,byok\)/);
  assert.match(host,/AdaptiveAccessContent\([^\n]+byok=byok\)/);
 }
 assert.match(menu,/AdaptiveMenuRoutes\.BYOK->if\(state\.busy\)null else byok::again/);
 assert.match(providers,/LaunchedEffect\(vault,byok.revision\)\{[\s\S]*?vault.access\(\)/);
 assert.doesNotMatch(providers,/AksaraSettingsLine\(uiLabel\("Refresh",/);
 assert.match(providers,/Refresh Balance/);
});
test("Stage 5: Persona absolute header, Code Global Settings, IME exception",()=>{
 const core=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/core/WorkspaceDirectory.kt");
 assert.doesNotMatch(core,/AksaraText\("Persona\.md"/);
 assert.match(core,/WorkspaceHeaderRow\(bisik=!graph\)\{[\s\S]*?if\(persona\|\|graph\)\{[\s\S]*?"arrow-left"[\s\S]*?"settings","Settings"/);
 const code=read("android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
 assert.match(code,/WorkspaceHeaderIcon\("settings","Settings",\{[^\n]*navigation\?\.fromDirectory\(WorkspaceDestination\.CODE,"settings"\)/);
 const nav=read("android-native/app/src/main/java/my/aksara/nativeapp/feature/chat/AksaraWorkspaceNavigation.kt");
 assert.match(nav,/WorkspaceHeaderHeight=72\.dp/);assert.match(nav,/WorkspaceBisikSize=64\.dp/);
 assert.match(nav,/return imeOpen&&height<480\.dp/);
 const contract=read("docs/GLOBAL_UI_DESIGN_CONTRACT.md");
 assert.match(contract,/Code's right-hand Settings opens \*\*Global Settings\*\*/);
 assert.match(contract,/IME\/short-window header exception is retained/);
});
