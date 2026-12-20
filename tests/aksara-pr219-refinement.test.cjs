"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const base=path.join(__dirname,"../android-native/app/src");
const read=p=>fs.readFileSync(path.join(base,p),"utf8");
const chat="main/java/my/aksara/nativeapp/feature/chat/";
const sara=read(chat+"SaraHomeDialog.kt");
const vectors=read("main/java/my/aksara/nativeapp/core/design/AksaraVectorIcons.kt");
const privacy=read(chat+"AksaraPrivacyDataControl.kt");
const cortex=read("cortex/java/my/aksara/nativeapp/core/linux/CortexPreviewScreen.kt");
test("four Tell Me groups retain every original topic, with registered distinct icons",()=>{
 const groups=[...sara.matchAll(/SaraTellGroup\("([^"]+)","([^"]+)","([^"]+)","([^"]+)",listOf\(([^)]+)\)\)/g)];
 assert.equal(groups.length,4);
 assert.equal(new Set(groups.map(g=>g[4])).size,4);
 for(const g of groups) assert.ok(vectors.includes('"'+g[4]+'" to listOf('),g[4]);
 const actual=groups.flatMap(g=>[...g[5].matchAll(/"([^"]+)"/g)].map(m=>m[1])).sort();
 const catalogue=JSON.parse(read("main/assets/sara/05_tell_me.json")).content.topics.map(x=>x.id).sort();
 assert.deepEqual(actual,catalogue);
 assert.ok(sara.includes("saraTellGroups.chunked(2)"));
 const footer=sara.slice(sara.indexOf('AksaraText(uiLabel("Your memories, your control."'),sara.indexOf('}else{',sara.indexOf('AksaraText(uiLabel("Your memories, your control."')));
 assert.ok(footer.includes("onClick=review"));
 assert.ok(footer.includes("textAlign=TextAlign.Center"));
 assert.doesNotMatch(footer,/AksaraIcon|Manage Memory|chevron/);
 assert.ok(sara.includes('SaraDiscoverySection(tell,id,english'));
});
test("privacy keeps controls and expandable disclosures",()=>{
 assert.ok(privacy.includes("You control your personal data, memories and connected services."));
 assert.ok(privacy.includes("Read full policy"));
 for(const term of ["Context Sharing","Access Lock","Voice Data","Data Sharing","Delete Local Chat Data","ML Kit OCR","remote deletion"]) assert.ok(privacy.includes(term),term);
 assert.ok(privacy.includes('if(details)PrivacySection(uiLabel("Data Privacy"'));
});
test("Cortex gates unavailable local agents and uses existing consent owner",()=>{
 assert.ok(cortex.includes('slot!=CortexSlot.MAIN&&status!="Ready"'));
 assert.ok(cortex.includes('ViewRow(uiLabel("Tasks","Tugasan"),"terminal",automatic||selectedSlot!=CortexSlot.MAIN,runtimeReady,onAutomatic)'));
 assert.ok(cortex.includes('Modifier.semantics{disabled()}'));
 assert.ok(cortex.includes('onAgree={vm.submit("agree")}'));
 assert.ok(cortex.includes('status=="Setup" && (text.trim().equals("setuju", true)||text.trim().equals("agree", true))'));
 assert.ok(cortex.includes('"Setup"->uiLabel("Install Ubuntu"'));
 assert.ok(cortex.includes('"Error"->uiLabel("Repair Runtime"'));
 assert.ok(!cortex.includes("Initialize Ubuntu first."));
 assert.ok(!cortex.includes("Runtime is not ready."));
});
test("Sara support entry does not depend on loaded catalogue or inferred emotion",()=>{
 assert.ok(sara.includes('if(page=="home")AksaraButton(uiLabel("Support & Helplines"'));
 assert.ok(sara.includes('if(page=="support"){'));
 assert.ok(sara.includes('testTag="sara-support-entry"'));
});

test("owner-selected support directory uses explicit dialer only and a registered phone glyph",()=>{
 const rows=[...sara.matchAll(/SaraHelpline\("([^"]+)","([^"]+)","([^"]+)","([^"]+)","([^"]+)"/g)];
 assert.deepEqual(rows.map(r=>[r[1],r[4],r[5]]),[
  ["befrienders","03-7627 2929","0376272929"],["kasih","15999","15999"],
  ["heal","15555","15555"],["emergency","999","999"]
 ]);
 assert.ok(sara.includes('Intent(Intent.ACTION_DIAL,Uri.fromParts("tel",helpline.dial,null))'));
 assert.doesNotMatch(sara,/Intent\.ACTION_CALL/);
 assert.ok(sara.includes("{dial(helpline)}"));
 assert.ok(sara.includes('AksaraButton(uiLabel("Call","Panggil"'));
 assert.ok(vectors.includes('"sara-support-phone" to listOf('));
 assert.ok(sara.includes('if(helpline.emergency)AksaraSemanticColour.error'));
 assert.ok(sara.includes('Phone app unavailable.'));
});


test("refinement keeps explicit consent and uses neutral SSH progress",()=>{
 const ssh=read("cortex/java/my/aksara/nativeapp/core/linux/CortexSshManager.kt");
 assert.ok(cortex.includes('if(basic) AksaraText(uiLabel("Base RootFS","RootFS Asas")'));
 assert.ok(!cortex.includes('if(basic) uiLabel("Download","Muat turun") else uiLabel("Bundled","Disertakan")'));
 assert.ok(ssh.includes('if(manager.checking)LinearProgressIndicator(Modifier.fillMaxWidth(),color=if(AksaraThemeState.isLight)AksaraVisualPolicy.lightPrimary else Color.White,trackColor='));
});
test("model tap validates through existing owner and diagnostic does not activate",()=>{
 const gpt=read(chat+"ChatGptPlanContent.kt");
 const activation=gpt.slice(gpt.indexOf("fun select(model:String)"),gpt.indexOf("fun test()"));
 const diagnostic=gpt.slice(gpt.indexOf("fun test()"),gpt.indexOf("fun deactivate()"));
 assert.ok(activation.includes("validateAndActivate(current(),model)"));
 assert.ok(activation.includes("model==chosen&&enabled"));
 assert.ok(diagnostic.includes("ChatGptPlanTrial.test(current(),model)"));
 assert.ok(!diagnostic.includes("validateAndActivate"));
 assert.equal((gpt.match(/AksaraButton\(uiLabel\("Test Connection"/g)||[]).length,1);
});


test("Sara Assistant is a shared presentation preference with a recovery route, not a capability switch",()=>{
 const appearance=read("main/java/my/aksara/nativeapp/core/design/AksaraAppearance.kt");
 const settings=read(chat+"AksaraSettings.kt"),account=read(chat+"AksaraLocalAccount.kt"),nav=read(chat+"AksaraWorkspaceNavigation.kt"),screen=read(chat+"AksaraScreen.kt");
 assert.ok(appearance.includes('saraMascotVisibility:SaraMascotVisibility=SaraMascotVisibility.HIDDEN'));
 assert.ok(appearance.includes('SaraMascotVisibility.restore(prefs.getString("sara_mascot_visibility",null))'));
 assert.ok(appearance.includes('.putString("sara_mascot_visibility",value.saraMascotVisibility.persistedValue)'));
 assert.ok(vectors.includes('"sara-assistant" to listOf('));
 assert.ok(account.includes('AksaraSettingsRow("Sara Assistant","sara-assistant",open,navigationInk=true)'));
 assert.ok(settings.includes('expanded=="sara-assistant"->expanded="account"'));
 assert.ok(settings.includes('SaraAssistantSettingsContent(showMascot=showMascot,onOpenSara='));
 assert.ok(sara.includes('SaraAssistantSettingsContent(onOpenSara={page="home"},showMascot=showMascot)'));
 assert.ok(sara.includes('AksaraDialogHeader("",::back,closeModal=false,onSettings={page="settings"})'));
 assert.ok(nav.includes('mascotVisibility!=SaraMascotVisibility.HIDDEN'));
 assert.ok(nav.includes('if(minimized)34.dp else 68.dp'));
 assert.ok(nav.includes('islandOccupiesSpace||(workspaceCharacter&&showSaraAnchor'));
 assert.ok(nav.includes('val playfulSpeechEnabled=idleEnabled&&workspaceCharacter'));
 assert.ok(nav.includes('remember(playfulSpeechEnabled){mutableStateOf<String?>(null)}'));
 assert.ok(nav.includes('LaunchedEffect(playfulSpeechEnabled)'));
 assert.ok(nav.includes('if(playfulSpeechEnabled)while(true)'));
 assert.ok(nav.includes('val visibleIdle=idlePhrase.takeIf{playfulSpeechEnabled}'));
 assert.ok(nav.includes('if(playfulSpeechEnabled&&!sharedCharacter)AnimatedVisibility'));
 assert.ok(!nav.includes('standaloneIdle'));
 assert.ok(nav.includes('LaunchedEffect(idleEnabled,motion)'));
 assert.ok(nav.includes('if(showCharacter&&saraShortcutsOpen)SaraHomeDialog'));
 assert.ok(nav.includes('if(saraOpenRequested&&allowInteraction&&showCharacter&&showSaraAnchor)'));
 assert.ok(screen.includes('LocalSaraOpenRequest provides {saraOpenRequested=true}'));
});


test("main AI Models and detail use honest Agentic status and shared status typography",()=>{
 const menu=read(chat+"AdaptiveMenuContent.kt"),health=read(chat+"ProviderHealthContent.kt"),gpt=read(chat+"ChatGptPlanContent.kt");
 assert.ok(menu.includes('installed==2->"Installed";installed==1->"Partially Ready · 1/2"'));
 assert.ok(health.includes('agenticReadyCount==2 -> "Installed"'));
 assert.ok(gpt.includes('modelStatus?.let{AksaraText(it,size=AksaraTypeRole.STATUS.size,line=14f,weight=AksaraTypeRole.STATUS.weight'));
});
test("support header does not repeat the old greeting or footer; dialer failure remains visible",()=>{
 const content=sara.slice(sara.indexOf("fun SaraSupportHelplines()"),sara.indexOf("fun SaraAssistantSettingsContent("));
 assert.ok(!content.includes("Support services in Malaysia."));
 assert.ok(!content.includes("You don't have to go through everything alone."));
 assert.ok(!content.includes("I'm here for you."));
 assert.ok(content.includes("Phone app unavailable."));
});
test("Cortex Material progress calls specify their tracks instead of inheriting purple defaults",()=>{
 for(const name of ["CortexArtifacts.kt","CortexNativeAgentPanel.kt","CortexPreviewScreen.kt","CortexSshManager.kt"]){
  const content=read("cortex/java/my/aksara/nativeapp/core/linux/"+name);
  const calls=content.split("\n").filter(line=>line.includes("LinearProgressIndicator("));
  assert.ok(calls.length>0,name);
  calls.forEach(line=>assert.ok(line.includes("trackColor="),name+": "+line));
 }
});
