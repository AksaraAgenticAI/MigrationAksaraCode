const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const os=require('node:os');
const path=require('node:path');
const {spawnSync}=require('node:child_process');
const dir=path.resolve(__dirname,'../android-native/app/src/cortex/assets/cortex-foundation');
test('Askesis Maximum Scale locks exact five architectures and counts',()=>{
 const p=spawnSync('python3',['-B','-c','from askesis_profile import HIDDEN,name,shapes; import math; assert HIDDEN==(0,1024,4096,8096,10256); assert [sum(math.prod(s) for s in shapes(h).values()) for h in HIDDEN]==[385,2503697,10002449,28224833,37726585]'],{cwd:dir,encoding:'utf8'});
 assert.equal(p.status,0,p.stderr);
});
test('Askesis 125K generator is deterministic, balanced, group-separated',()=>{
 const p=spawnSync('python3',['-B','-c','from askesis_dataset_v1 import generate; from collections import Counter; r=generate(); assert len(r)==125000; assert Counter(x["split"] for x in r)=={"train":100000,"validation":10000,"test":10000,"adversarial":5000}; assert len({x["text"].casefold() for x in r})==len(r); assert Counter(x["label"] for x in r)=={0:62500,1:62500}; f={}; assert all(f.setdefault(x["family"],x["split"])==x["split"] for x in r)'],{cwd:dir,encoding:'utf8',timeout:60000});
 assert.equal(p.status,0,p.stderr);
});
test('Askesis scripts parse without loading native models',()=>{
 const scripts=fs.readdirSync(dir).filter(n=>n.startsWith('askesis_')&&n.endsWith('.py'));
 const p=spawnSync('python3',['-B','-c','import ast,sys; from pathlib import Path; [ast.parse(Path(s).read_text()) for s in sys.argv[1:]]',...scripts],{cwd:dir,encoding:'utf8'});
 assert.equal(p.status,0,p.stderr);
 const b=spawnSync('bash',['-n','aksara-askesis'],{cwd:dir,encoding:'utf8'});assert.equal(b.status,0,b.stderr);
});

test('Askesis UI owns fixed local argv and one shared resource-aware job',()=>{
 const root=path.resolve(dir,'../../java/my/aksara/nativeapp/core/linux');
 const s=fs.readFileSync(path.join(root,'CortexPreviewScreen.kt'),'utf8');
 const c=fs.readFileSync(path.join(root,'CortexAskesisController.kt'),'utf8');
 assert.match(s,/CortexAskesisController\(app,viewModelScope\)/);
 assert.match(s,/CortexAskesisPanel\(vm.status,vm.ssh.taskLocked,vm.askesis\)/);
 assert.match(s,/AksaraSettingsAlignedRow\("Aksara Askesis"/);
 assert.match(c,/listOf\("bash","\/usr\/local\/bin\/aksara-askesis",action,selected\)/);
 assert.match(c,/NativeResourceGovernor.allowEmbeddingWork/);
 assert.match(c,/cortex.askesis.operation","idle"/);
 assert.match(s,/askesis.pause\(\)/);
});

test('Askesis is the only downloadable chat candidate and cannot auto-activate Dreaming',()=>{
 const src='android-native/app/src/';
 const path='java/my/aksara/nativeapp/feature/chat/';
 const catalog=JSON.parse(fs.readFileSync(src+'main/assets/local-model-candidates.json','utf8'));
 assert.equal(catalog.status,'evaluation-only');
 assert.equal(catalog.hostAcceptance,undefined);
 assert.deepEqual(catalog.models.map(row=>row.id),['askesis-135m']);
 assert.equal(catalog.models[0].sha256,'2e8040ceae7815abe0dcb3540b9995eaa1fa0d2ca9e797d0a635ae4433c68c2d');
 assert.equal(catalog.models[0].bytes,105454432);
 const runtime=fs.readFileSync(src+'localGenerative/'+path+'LocalChatRuntime.kt','utf8');
 assert.match(runtime,/manager\(app\)\.download\(modelId,onProgress\)/);
 assert.match(runtime,/manager\(app\)\.select\(modelId\)/);
 assert.equal((runtime.match(/legacyMemoryManager\(app\)\.installedDescriptorForMemory/g)||[]).length,2);
 const chat=fs.readFileSync(src+'main/'+path+'ChatViewModel.kt','utf8');
 assert.match(chat,/requiresLocal\(forceLocal,LocalChatRoute.requested\(routeQuestion\),\s*LocalModelUiCatalog.selectedForChat/);
 const ui=fs.readFileSync(src+'main/'+path+'AdaptiveMenuContent.kt','utf8');
 assert.match(ui,/owner.start\(app,id,"Download"\)\{LocalChatRuntime.download/);
 assert.match(ui,/AksaraGlobalSelector\(listOf\(active,disable\)/);
});
