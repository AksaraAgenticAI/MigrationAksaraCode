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
