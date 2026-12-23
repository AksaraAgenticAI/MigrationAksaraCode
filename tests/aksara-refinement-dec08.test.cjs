const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/';
const chat=root+'main/java/my/aksara/nativeapp/feature/chat/';
const cortex=root+'cortex/java/my/aksara/nativeapp/core/linux/';
const read=p=>fs.readFileSync(p,'utf8');

test('Memory and reporting reuse existing actions with centered layouts and one selector',()=>{
 const settings=read(chat+'AksaraSettings.kt'),memory=read(chat+'AksaraMemoryContent.kt');
 assert.ok(settings.includes('AksaraSettingsRow(uiLabel("Privacy","Privasi"),"privacy",{notice="";privacyPage=true},navigationInk=true)'));
 assert.ok(settings.includes('privacyPage->uiLabel("Privacy","Privasi")'));
 assert.ok(settings.includes('AksaraPrivacyDataControl(onErase=onErase,enabled=state.loaded&&!state.busy)'));
 assert.ok(read(chat+'AksaraPrivacyDataControl.kt').includes('AksaraCompactSelector(uiLabel("Access Lock","Kunci Akses")'));
 const artwork=read(root+'main/java/my/aksara/nativeapp/core/design/HumanisticArtwork.kt');
 assert.ok(artwork.includes('"track-lock" to "lock"'));
 assert.ok(artwork.includes('"lock" to R.drawable.humanistic_lock'));
 const header=read(chat+'AksaraGlassModal.kt');
 assert.match(settings,/AksaraDialogHeader\(/);
 assert.match(header,/fun AksaraDialogHeader\(/);
 assert.match(header,/contentAlignment\s*=\s*Alignment\.Center/);
 assert.ok(memory.includes('horizontalAlignment=Alignment.CenterHorizontally'));
 assert.ok(memory.includes('onMemory(state.memoryEnabled,draft)'));
 const report=read(chat+'AksaraReportIssue.kt'),provider=read(chat+'PersonalProviderContent.kt'),selector=read(chat+'AksaraModeSegments.kt');
 assert.ok(report.includes('AksaraModeSegments(categories.map'));
 assert.ok(provider.includes('AksaraModeSegments(modes,tab'));
 assert.ok(!report.includes('✓'));
 assert.ok(report.includes('publicDisclosureConfirmed'));
 assert.ok(selector.includes('selected=selected==label'));
});
test('Cortex Settings and System Monitor share content-fit modal without scroll',()=>{
 const c=require("./lib/ui-source.cjs").cortexWorkspace(),modal=read(chat+'AksaraGlassModal.kt');
 assert.ok(c.includes('"Settings","System Monitor","About Cortex" -> androidx.compose.ui.unit.Dp.Unspecified'));
 assert.ok(c.includes('"System Monitor","Settings","About Cortex" -> Modifier.fillMaxWidth()'));
 assert.ok(modal.includes('if(!preferredHeight.isSpecified) Modifier.wrapContentHeight()'));
 assert.ok(c.includes('"Tutorial Library" -> Modifier.weight(1f).fillMaxWidth()'));
});
test('Cortex advanced catalog is offline and retains copy-only execution boundary',()=>{
 const rows=read(root+'cortex/assets/cortex-advanced-tutorials.tsv').trim().split('\n').map(x=>x.split('\t'));
 assert.equal(rows.length,150);
 assert.equal(new Set(rows.map(x=>x[0])).size,25);
 assert.equal(new Set(rows.map(x=>x.slice(0,2).join(':'))).size,150);
 assert.ok(rows.every(x=>x.length===7&&x.every(Boolean)));
 const c=require("./lib/ui-source.cjs").cortexWorkspace(),lib=read(cortex+'CortexAdvancedTutorials.kt');
 assert.ok(c.includes('CortexAdvancedTutorials.load(context,english)'));
 assert.ok(c.includes('if(english)cortexTutorials.map{it.englishCopy()} else cortexTutorials.map{it.malayCopy()}'));
 const ms=read(root+'cortex/assets/cortex-advanced-tutorials-ms.tsv').trim().split('\n').map(x=>x.split('\t'));
 assert.equal(ms.length,rows.length);
 for(let i=0;i<rows.length;i++){assert.equal(ms[i].length,6);assert.deepEqual(ms[i].slice(0,2),rows[i].slice(0,2));assert.ok(ms[i].every(Boolean));}
 assert.ok(lib.includes('malayCopy(tutorial,translated)'));
 assert.ok(c.includes('CortexClipboardHistory.copy(context,step.title,step.command,persist=true)'));
 assert.ok(lib.includes('context.assets.open(asset)'));
 assert.ok(!lib.includes('ProcessBuilder'));
});
test('Clipboard stores explicit tutorial copies; no auto-send, bounded history',()=>{
 const c=require("./lib/ui-source.cjs").cortexWorkspace(),h=read(root+'main/java/my/aksara/nativeapp/core/linux/CortexClipboardHistory.kt');
 assert.ok(h.includes('const val LIMIT=100'));
 assert.ok(h.includes('.filter(::eligible).distinct().take(LIMIT)'));
 assert.ok(h.includes('if(persist&&eligible(text))'));
 assert.ok(c.includes('CortexClipboardHistory.copy(getApplication<Application>(), "Aksara Cortex", text, persist=false)'));
 assert.ok(c.includes('setInput(item);closeDialog()'));
 assert.ok(c.includes('CortexClipboardHistory.clear(context)'));
  assert.ok(h.includes('remove("clipboard_history")'));
});
test('Ambient greeting remains route-independent and never writes session or memory rows',()=>{
 const a=read(chat+'AmbientIntelligence.kt'),s=read(chat+'AksaraScreen.kt');
 assert.ok(a.includes('if(entry.started(activity is my.aksara.nativeapp.MainActivity))mutable.value++'));
 assert.ok(a.includes('if(!main||opened)return false'));
 assert.ok(a.includes('if(main&&finishing&&!changingConfigurations&&taskRoot)opened=false'));
 assert.ok(a.includes('override fun onActivityStopped(activity:Activity){}'));
 assert.ok(a.includes('if(epoch<=latestEpoch)return'));
 assert.ok(a.includes('if(islandMutable.value==expected&&expected.remaining(now)==0L)islandMutable.value=null'));
 assert.ok(s.includes('LaunchedEffect(ambientPresentation)'));
 assert.ok(s.includes('vm.ambient.expireIsland(event)'));
 assert.ok(s.includes('if(message!=null&&ambientEligible)vm.ambient.publishIsland(message,ambientEpoch)'));
 assert.ok(!s.includes('vm.ambient.freezeVisible(ambientEpoch)'));
 assert.ok(!s.includes('opening?.let{vm.ambient.consume(it.epoch)}'));
 assert.ok(!a.includes('SessionStore'));
});
