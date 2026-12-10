const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const root='android-native/app/src/main/';
const read=p=>fs.readFileSync(root+p,'utf8');
const chat='java/my/aksara/nativeapp/feature/chat/';
test('philosophy catalog has exactly 100 unique sourced renderings in approved categories',()=>{
 const rows=JSON.parse(read('assets/philosophy-journey.json'));
 assert.equal(rows.length,100);
 assert.equal(new Set(rows.map(q=>q.translation)).size,100);
 assert.deepEqual(Object.fromEntries([...new Set(rows.map(q=>q.category))].map(k=>[k,rows.filter(q=>q.category===k).length])),{'Stoicism':20,'Classical Philosophy':15,'Existentialism':20,'Absurdism':10,'Eastern Philosophy':20,'Modern Philosophy':15});
 for(const q of rows){assert.ok(q.author&&q.work&&q.translation);assert.match(q.url,/^https:\/\//);}
});
test('quote selection creates assistant-only local receipt and retains session boundary',()=>{
 const vm=read(chat+'ChatViewModel.kt');
 const branch=vm.slice(vm.indexOf('if(quoteOnly){'),vm.indexOf('val corrected = LocalReasoningEngine.correctionQuery'));
 assert.match(branch,/Message\(UUID\.randomUUID\(\)\.toString\(\),"assistant",quote\.answer/);
 assert.doesNotMatch(branch,/"user"|\.send\(/);
 assert.match(branch,/sessionStarts=if\(prior\.isEmpty\(\)\)/);
 assert.match(branch,/persistArchive\(\)/);
 assert.match(vm,/target\.model=="local-philosophy-quote"/);
});
test('existing Adaptive selector is shared with memory and voice',()=>{
 const selector=read(chat+'AksaraModeSegments.kt'),settings=read(chat+'AksaraSettings.kt');
 assert.match(selector,/AksaraGlobalSelector\(labels,selected,enabled/);
 assert.match(settings,/AksaraGlobalSelector\(listOf\("On","Off"\),if\(state\.memoryEnabled\)/);
 assert.match(settings,/AksaraGlobalSelector\(VoiceLanguageStyles,style,vertical=true\)/);
});

test('specialized selectors share selection styles and retain disabled options',()=>{
 const selector=read(chat+'AksaraModeSegments.kt');
 assert.match(selector,/optionEnabled\(label\)/);
 assert.match(selector,/aksaraGlobalSelectionRow/);
 assert.match(read('java/my/aksara/nativeapp/feature/studio/StudioWorkspace.kt'),/optionEnabled=\{model=="klein"\|\|it=="1:1"\}/);
 assert.match(read('java/my/aksara/nativeapp/feature/today/TutorialTools.kt'),/AksaraGlobalSelector\(options,selected/);
 assert.match(read('java/my/aksara/nativeapp/feature/tools/NativeToolsContent.kt'),/AksaraGlobalSelector\(tabs.map/);
 const cortex=fs.readFileSync('android-native/app/src/cortex/java/my/aksara/nativeapp/core/linux/CortexNativeAgentPanel.kt','utf8');
 assert.match(cortex,/AksaraGlobalSelector\(choices,selected,vertical=true\)/);
 assert.match(cortex,/controller.settings\(slot,workspace,mode,model,provider,session\)/);
});

test('smart composer shares one editor, conditionally expands, and preserves canonical mode IDs',()=>{
 const screen=read(chat+'AksaraScreen.kt'),layout=read(chat+'AdaptiveComposerLayout.kt'),thinking=read(chat+'NativeThinkingContent.kt');
 const composer=screen.slice(screen.indexOf('testTagCompat("composer-form")'),screen.indexOf('AksaraModalFocusLayer(scene,modalFocus'));
 assert.equal((composer.match(/BasicTextField\(/g)||[]).length,1);
 assert.match(screen,/composerExpanded=screenActive&&\(composerFocused\|\|imeOpen\|\|draft.isNotEmpty\(\)/);
 assert.match(composer,/forceExpanded=composerExpanded/);
 assert.match(composer,/if\(draft.isNotBlank\(\)\|\|hasAttachments\) ReactiveSendButton/);
 assert.doesNotMatch(composer,/ReactiveThinkingButton\(/);
 assert.match(layout,/currentExpansion.value \?:/);
 assert.match(thinking,/thinkingModeIds=listOf\("cahaya","adaptive","gelap"\)/);
 assert.match(thinking,/"cahaya"->"Quick Thinking";"gelap"->"Deep Reasoning";else->"Autonomous"/);
 assert.match(thinking,/PopupProperties\(focusable=false/);
 assert.match(thinking,/ThinkingModeSelector\(mode,enabled,onMode,textOnly=true\)/);
});
