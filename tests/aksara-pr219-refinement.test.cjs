"use strict";
const {test}=require("node:test");
const assert=require("node:assert/strict");
const fs=require("node:fs");
const path=require("node:path");
const base=path.join(__dirname,"../android-native/app/src");
const read=p=>fs.readFileSync(path.join(base,p),"utf8");
const chat="main/java/my/aksara/nativeapp/feature/chat/";
const vectors=read("main/java/my/aksara/nativeapp/core/design/AksaraVectorIcons.kt");
const privacy=read(chat+"AksaraPrivacyDataControl.kt");
const cortex=require("./lib/ui-source.cjs").cortexWorkspace();
test("privacy keeps controls and expandable disclosures",()=>{
 assert.ok(privacy.includes("You control your personal data, memories and connected services."));
 assert.ok(privacy.includes("Read full policy"));
 for(const term of ["Context Sharing","Access Lock","Voice Data","Data Sharing","Delete Local Chat Data","OCR (Tesseract)","remote deletion"]) assert.ok(privacy.includes(term),term);
 assert.ok(/if\(details\)Column\([\s\S]*?PrivacyNote\(uiLabel\("You control your personal data/.test(privacy));
});
test("Cortex gates unavailable local agents and uses existing consent owner",()=>{
 assert.ok(cortex.includes('slot!=CortexSlot.MAIN&&status!="Ready"'));
 assert.ok(cortex.includes('status!="Ready"||busy||agentLaunchJob?.isActive==true||raw(slot)||rawActive(slot)||nativeAgents.activeSlots().isNotEmpty()'));
 assert.ok(cortex.includes('onAgree={vm.submit("agree")}'));
 assert.ok(cortex.includes('status=="Setup" && (text.trim().equals("setuju", true)||text.trim().equals("agree", true))'));
 assert.ok(cortex.includes('"Setup"->uiLabel("Install Ubuntu"'));
 assert.ok(cortex.includes('"Error"->uiLabel("Repair Runtime"'));
 assert.ok(!cortex.includes("Initialize Ubuntu first."));
 assert.ok(!cortex.includes("Runtime is not ready."));
});
test("refinement keeps explicit consent and uses neutral SSH progress",()=>{
 const ssh=read("cortex/java/my/aksara/nativeapp/core/linux/CortexSshManager.kt");
 // A bundled payload is reported truthfully as a completed, bundled download stage.
 assert.ok(cortex.includes('" · "+uiLabel("bundled","disertakan")'));
 assert.ok(!cortex.includes('uiLabel("Base RootFS","RootFS Asas")'));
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


test("main AI Models shows five rows; their statuses are on their own pages and share one typography",()=>{
 const menu=read(chat+"AdaptiveMenuContent.kt"),health=read(chat+"ProviderHealthContent.kt"),gpt=read(chat+"ChatGptPlanContent.kt");
 assert.ok(menu.includes("val groups=listOf(ALIBABA,CHATGPT,FREE,DREAMING,THINKING)"));
 for(const source of [menu,health])assert.doesNotMatch(source,/Agentic|Cortex Engine/);
 assert.doesNotMatch(menu.slice(menu.indexOf("fun AdaptiveMenuContent"),menu.indexOf("internal fun ProviderRow")),/uiStatusLabel|ProviderStatusPalette|chatGptSyncStatus|\| /);
 assert.ok(health.includes("ProviderStatusPalette.overview(state.providerHealth)"));assert.ok(gpt.includes("AksaraText(uiStatusLabel(chatGptSyncStatus(trial.status)),size=12f,line=17f"));
 const page=menu.slice(menu.indexOf("fun AskesisMemoryContent"));
 assert.ok(page.indexOf('AskesisStateRow("askesis"')>page.indexOf('AskesisStateRow("memory"'),"Askesis comes last on its page");
 assert.ok(gpt.includes('modelStatus?.let{AksaraText(it,size=AksaraTypeRole.STATUS.size,line=14f,weight=AksaraTypeRole.STATUS.weight'));
});
test("Cortex Material progress calls specify their tracks instead of inheriting purple defaults",()=>{
 for(const name of ["CortexArtifacts.kt","CortexNativeAgentPanel.kt","CortexInitialization.kt","CortexControls.kt","CortexSshManager.kt"]){
  const content=read("cortex/java/my/aksara/nativeapp/core/linux/"+name);
  const calls=content.split("\n").filter(line=>line.includes("LinearProgressIndicator("));
  assert.ok(calls.length>0,name);
  calls.forEach(line=>assert.ok(line.includes("trackColor="),name+": "+line));
 }
});
