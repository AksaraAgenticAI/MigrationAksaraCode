const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/';
const chat=root+'main/java/my/aksara/nativeapp/feature/chat/';
const cortex=root+'cortex/java/my/aksara/nativeapp/core/linux/';
const read=p=>fs.readFileSync(p,'utf8');

test('Memory and reporting reuse existing actions with centered layouts and one selector',()=>{
 const settings=read(chat+'AksaraSettings.kt'),memory=read(chat+'AksaraMemoryContent.kt');
 assert.ok(settings.includes('AksaraButton(uiLabel("Privacy & Data","Privasi & Data"),{privacyPage=true}'));
 assert.ok(settings.includes('contentAlignment=Alignment.Center){SettingsLabel(uiLabel("Access lock"'));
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
 const c=read(cortex+'CortexPreviewScreen.kt'),modal=read(chat+'AksaraGlassModal.kt');
 assert.ok(c.includes('"Settings","System Monitor" -> androidx.compose.ui.unit.Dp.Unspecified'));
 assert.ok(c.includes('"System Monitor","Settings" -> Modifier.fillMaxWidth()'));
 assert.ok(modal.includes('if(!preferredHeight.isSpecified) Modifier.wrapContentHeight()'));
 assert.ok(c.includes('"Tutorial Library" -> Modifier.weight(1f).fillMaxWidth()'));
});
test('Cortex advanced catalog is offline and retains copy-only execution boundary',()=>{
 const rows=read(root+'cortex/assets/cortex-advanced-tutorials.tsv').trim().split('\n').map(x=>x.split('\t'));
 assert.equal(rows.length,150);
 assert.equal(new Set(rows.map(x=>x[0])).size,25);
 assert.equal(new Set(rows.map(x=>x.slice(0,2).join(':'))).size,150);
 assert.ok(rows.every(x=>x.length===7&&x.every(Boolean)));
 const c=read(cortex+'CortexPreviewScreen.kt'),lib=read(cortex+'CortexAdvancedTutorials.kt');
 assert.ok(c.includes('cortexTutorials+CortexAdvancedTutorials.load(context)'));
 assert.ok(c.includes('CortexClipboardHistory.copy(context,step.title,step.command,persist=true)'));
 assert.ok(lib.includes('context.assets.open(asset)'));
 assert.ok(!lib.includes('ProcessBuilder'));
});
test('Clipboard stores explicit tutorial copies; no auto-send, bounded history',()=>{
 const c=read(cortex+'CortexPreviewScreen.kt'),h=read(cortex+'CortexClipboardHistory.kt');
 assert.ok(h.includes('const val LIMIT=100'));
 assert.ok(h.includes('.filter(::eligible).distinct().take(LIMIT)'));
 assert.ok(h.includes('if(persist&&eligible(text))'));
 assert.ok(c.includes('CortexClipboardHistory.copy(getApplication<Application>(), "Aksara Cortex", text, persist=false)'));
 assert.ok(c.includes('setInput(item);closeDialog()'));
 assert.ok(c.includes('CortexClipboardHistory.clear()'));
});
test('Ambient opening freezes revealed content, never writes session or memory rows',()=>{
 const a=read(chat+'AmbientIntelligence.kt'),s=read(chat+'AksaraScreen.kt');
 assert.ok(a.includes('if(entry.started(activity is my.aksara.nativeapp.MainActivity))mutable.value++'));
 assert.ok(a.includes('if(!main||opened)return false'));
 assert.ok(a.includes('if(main&&finishing&&!changingConfigurations&&taskRoot)opened=false'));
 assert.ok(a.includes('override fun onActivityStopped(activity:Activity){}'));
 assert.ok(a.includes('if(epoch<=latestEpoch)return'));
 assert.ok(a.includes('fun freezeRevealed():AmbientOpening'));
 assert.ok(s.includes('vm.ambient.freezeVisible(ambientEpoch)'));
 assert.ok(s.includes('opening?.let{vm.ambient.consume(it.epoch)}'));
 assert.ok(!a.includes('SessionStore'));
});
