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
test('Cortex settings pages are open pages that scroll as Settings does',()=>{
 const c=require("./lib/ui-source.cjs").cortexWorkspace(),modal=read(chat+'AksaraGlassModal.kt');
 assert.match(c,/val open=runtimeEmpty\|\|title in setOf\("Settings",[^\n]*"System Monitor",[^\n]*"About Cortex","Licences"\)/);
 assert.ok(c.includes('open=open)'));
 assert.ok(c.includes('else -> Modifier.weight(1f,fill=false).fillMaxWidth().verticalScroll(rememberScrollState())'));
 assert.ok(modal.includes('if(!preferredHeight.isSpecified) Modifier.wrapContentHeight()'));
 assert.ok(c.includes('"Tutorial Library" -> Modifier.weight(1f).fillMaxWidth()'));
});
test('Cortex tutorials are offline and only copy a command',()=>{
 const library=read(cortex+'CortexTutorialLibrary.kt'),tutorials=read(cortex+'CortexTutorials.kt');
 assert.ok(library.includes('CortexClipboardHistory.copy(context,tutorial.title.text(english),step.command,persist=true)'));
 for(const source of [library,tutorials])assert.doesNotMatch(source,/ProcessBuilder|setInput|routeComposer|http[s]?:\/\/[a-z]+\.[a-z]+\/.*open/);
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
