const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/';
const main=root+'main/java/my/aksara/nativeapp/';
const cortex=root+'cortex/java/my/aksara/nativeapp/core/linux/';
const read=p=>fs.readFileSync(p,'utf8');
test('Cortex settings uses shared navigation and account, extra keys opt-in',()=>{
 const c=require("./lib/ui-source.cjs").cortexWorkspace();
 assert.ok(c.includes('AksaraAccountEntry { dialog="Settings:Account" }'));
 for(const title of ['Keyboard','Ubuntu','OpenCode','Hermes','System Monitor'])assert.ok(c.includes('AksaraSettingsRow("'+title+'"'),title);
 assert.ok(c.includes('AksaraSettingsRow(uiLabel("About","Tentang"),"info"'));
 assert.ok(c.includes('"Cortex HUB" -> AksaraSettingsCluster'));
 for(const title of ['GitHub','Packages','Doctor','Storage'])assert.ok(c.includes('AksaraSettingsRow("'+title+'"'),title);
 assert.ok(c.includes('getBoolean("extra_keys",false)'));
 // Post-build #754: Cortex and the legacy terminal share one virtual-keyboard dispatch (TerminalExtraKeys).
 const keys=read(main+'core/linux/TerminalModifierLatch.kt');
 assert.ok(c.includes('TerminalExtraKeys.dispatch(view,code,modifiers.takeMeta())'));
 assert.ok(keys.includes('fun event(action: Int) = KeyEvent('));
 assert.ok(keys.includes('KeyCharacterMap.VIRTUAL_KEYBOARD'));
 assert.ok(keys.includes('InputDevice.SOURCE_KEYBOARD'));
 assert.ok(keys.includes('view.dispatchKeyEvent(event(KeyEvent.ACTION_DOWN))'));
 assert.ok(keys.includes('view.dispatchKeyEvent(event(KeyEvent.ACTION_UP))'));
 assert.ok(c.includes('"Account" -> LocalAccountSettings()'));
 assert.ok(c.includes('"System Monitor","Settings","About Cortex" -> Modifier.fillMaxWidth()'));
 assert.ok(c.includes('val compact=runtimeEmpty || title in setOf("Settings","System Monitor","About Cortex")'));
 assert.ok(c.includes('runtimeEmpty=vm.status=="Setup"&&dialog.substringAfter("Settings:") in setOf("Ubuntu","OpenCode","Hermes","Packages","GitHub","SSH","Doctor")'));
 assert.ok(c.includes('val preferred = if(runtimeEmpty) androidx.compose.ui.unit.Dp.Unspecified'));
 assert.ok(c.includes('"Settings","System Monitor","About Cortex" -> androidx.compose.ui.unit.Dp.Unspecified'));
 assert.ok(c.includes('"Cortex HUB" -> Modifier.weight(1f,fill=false)'));
 assert.ok(c.includes('"Tutorial Library" -> Modifier.weight(1f).fillMaxWidth()'));
 assert.ok(c.includes('else -> Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())'));
 const shared=read(main+'feature/chat/SmartClipboardContent.kt');
 const history=read(main+'core/linux/CortexClipboardHistory.kt');
 assert.ok(c.includes('SmartClipboardContent(clipboardItems,selectedSlot.label'));
 assert.ok(shared.includes('items.forEachIndexed{index,item->'));
 assert.ok(c.includes('setInput(item);closeDialog()'));
 assert.ok(history.includes('remove("clipboard_history")'));
});
test('Journey capsules and source assets retain intended scope',()=>{
 const s=read(main+'feature/chat/AksaraScreen.kt');
 for(const label of ['Beyond the Code','Words of Wisdom','Puisi Gaya Bebas'])assert.ok(s.includes('"'+label+'"'));
 const poems=JSON.parse(read(root+'main/assets/karya-index.json'));
 assert.equal(poems.filter(p=>p.title!=='ANTARA CAHAYA DAN GELAP').length,33);
 const c=read(cortex+'CortexNativeAgentPanel.kt');
 assert.ok(c.includes('radius=22.dp,\n                role=LiquidGlassRole.Bubble'));
 assert.ok(c.includes('LocalAccountAvatar(Modifier.size(13.dp))'));
});

test('new session invalidates an in-flight quote and keeps the continuation capsule',()=>{
 const vm=read(main+'feature/chat/ChatViewModel.kt');
 const clear=vm.split('fun clearScreen():Boolean')[1].split('fun refreshProviders')[0];
 assert.match(clear,/journeyGeneration\+\+/);
 assert.match(vm,/generation!=journeyGeneration/);
 const s=read(main+'feature/chat/AksaraScreen.kt');
 assert.ok(s.includes('quoteContinuation || (!autoFollow && list.canScrollForward)'));
 assert.ok(s.includes('if(quoteContinuation) AksaraButton("Words of Wisdom",{open("quote-library")}'));
 assert.ok(s.includes('chat-jump-latest'));
});

// Every explicit release Node regression suite must already run in the PR source gate.
test('release Node regression suites are covered before merge',()=>{
 const suites=workflow=>new Set([...workflow.matchAll(/^\s*(?:-\s*)?(?:run:\s*)?node --test ([^\r\n]+)/gm)].flatMap(m=>m[1].trim().split(/\s+/)).filter(p=>/^tests\/[\w.-]+\.test\.cjs$/.test(p)));
 const premerge=suites(read('.github/workflows/android-source-check.yml'));
 const release=suites(read('.github/workflows/aksara-cortex-preview.yml'));
 assert.ok(release.size>0,'release suites must be discovered');
 assert.ok(premerge.has('tests/workstation-maturity-v25.test.cjs'),'parity guard must execute before merge');
 assert.deepEqual([...release].filter(p=>!premerge.has(p)),[],'release-only regression suites');
});

test('a missing test tool stops CI by name instead of skipping its tests',()=>{
 const {HOST,check}=require('../scripts/check-test-tools.cjs');
 const absent=(command)=>(name,args,options)=>name===command?{status:null,error:{code:'ENOENT'}}:require('node:child_process').spawnSync(name,args,options);
 const clangd=check(HOST,absent('clangd')).find(row=>row.name==='clangd');
 assert.equal(clangd.ok,false);assert.equal(clangd.found,'not installed');assert.equal(clangd.install,'clangd');
 // An old version is as good as none.
 assert.equal(check([HOST[0]],()=>({status:0,stdout:'v18.20.4\n'}))[0].ok,false);
 for(const workflow of ['android-source-check','cortex-hermes-preflight']){
  const text=read(`.github/workflows/${workflow}.yml`);
  assert.ok(text.indexOf('node scripts/check-test-tools.cjs')<text.indexOf('tests/cortex-v101-v170-foundation.test.cjs')&&text.includes('check-test-tools'),workflow);
 }
});
